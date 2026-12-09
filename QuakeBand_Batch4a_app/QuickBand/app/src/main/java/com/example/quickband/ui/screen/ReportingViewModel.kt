package com.example.quickband.ui.screen

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.location.LocationManager
import android.net.Uri
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.quickband.data.incident.*
import com.example.quickband.data.local.UserPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import kotlin.coroutines.resume

internal sealed class ReportingEvent {
    data class Message(val text: String) : ReportingEvent()
    data class Submitted(val report: SubmittedReport) : ReportingEvent()
    data object ChoosePhoto : ReportingEvent()
    data object LocationPermission : ReportingEvent()
}

/** Validates the required choices and accepts either a written landmark or a complete location fix. */
internal fun ReportingState.validateFields() = copy(
    incidentError = if (incident == null) "Select what happened." else "",
    peopleError = if (people == null) "Select how many people need help." else "",
    landmarkError = when {
        landmark.isBlank() && (lat == null || lng == null) -> "Enter a landmark or use your current location."
        landmark.length > 500 -> "Use 500 characters or fewer."
        else -> ""
    },
    barangayError = if (barangay.length > 200) "Use 200 characters or fewer." else "",
)

@HiltViewModel
internal class ReportingViewModel @Inject constructor(
    private val repository: ReportingRepository,
    private val preferences: UserPreferences,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    private val state = MutableStateFlow(ReportingState(loadingIdentity = true))
    val uiState = state.asStateFlow()
    private val actions = Channel<ReportingEvent>(Channel.BUFFERED)
    val events = actions.receiveAsFlow()
    private var reporter: Reporter? = null
    private var loading: Job? = null
    private var location: Job? = null
    private val images = mutableMapOf<String, PreparedPhoto>()
    private val sources = mutableMapOf<String, Pair<Uri?, Bitmap?>>()
    private var reportId = UUID.randomUUID().toString()

    init { loadReporter() }

    fun message(text: String) { actions.trySend(ReportingEvent.Message(text)) }

    private fun loadReporter() {
        if (loading?.isActive == true) return
        loading = viewModelScope.launch {
            try {
                val who = repository.reporter()
                val pending = preferences.pendingReport(who.uid)
                reporter = who
                state.update { s -> s.copy(watchId = who.watch?.deviceId.orEmpty(),
                    loadingIdentity = false, submitting = pending != null,
                    resident = who.profile.displayName.ifBlank { who.profile.email.ifBlank { "Civilian" } },
                    contact = who.phone.ifBlank { "—" }, registeredBarangay = who.barangay.ifBlank { "—" },
                    barangays = (s.barangays + listOf(who.barangay)).filter { it.isNotBlank() && it.length <= 200 }.distinct()) }
                if (pending != null) {
                    message("You have a saved report. It sends when the phone has a signal.")
                    try {
                        val receipt = repository.receipt(pending).first()
                        preferences.setPendingReport(who.uid, null)
                        if (onScreen) message("Your saved report was sent. Responders can now see it.")
                        showReceipt(pending, receipt.time, receipt.incident, receipt.location)
                    } catch (e: com.google.firebase.firestore.FirebaseFirestoreException) {
                        if (e.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED)
                            preferences.setPendingReport(who.uid, null)
                        throw e
                    } catch (e: IllegalStateException) {
                        preferences.setPendingReport(who.uid, null)
                        throw e
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (reporter != null) reporter = null
                state.update { it.copy(loadingIdentity = false, submitting = false) }
                message(e.reportingMessage())
            }
        }
    }

    fun profile() = message(listOf(state.value.resident, state.value.contact, state.value.registeredBarangay)
        .filter { it != "—" }.joinToString("\n").ifBlank { "Profile details unavailable." })
    fun watch() = message(reporter?.watch?.let { "Watch ${it.deviceId} · ${it.batteryPercent?.let { b -> "$b%" } ?: "battery unknown"} · ${it.status}" }
        ?: "No linked watch available.")

    private fun edit(change: ReportingState.() -> ReportingState) {
        if (!state.value.submitting) state.update(change)
    }
    fun incident(value: IncidentChoice) = edit { copy(incident = value, incidentError = "") }
    fun people(value: PeopleChoice) = edit { copy(people = value, peopleError = "") }
    // v5: a landmark and the phone location can both be sent; typing one does not clear the other.
    fun landmark(value: String) = edit { copy(landmark = value, landmarkError = "") }
    fun expand(value: Boolean) = edit { copy(barangayExpanded = value) }
    fun barangay(value: String) = edit { copy(barangay = value, barangayError = "", barangayExpanded = false) }
    fun notes(value: String) = edit { copy(notes = value) }

    fun requestLocation() {
        if (!state.value.submitting && location?.isActive != true) actions.trySend(ReportingEvent.LocationPermission)
    }

    /** One provider's current fix, or null; the request is cancelled with the coroutine. */
    @SuppressLint("MissingPermission")
    private suspend fun currentFix(manager: LocationManager, provider: String): android.location.Location? =
        suspendCancellableCoroutine { continuation ->
            val cancel = android.os.CancellationSignal()
            continuation.invokeOnCancellation { cancel.cancel() }
            try {
                LocationManagerCompat.getCurrentLocation(manager, provider, cancel, context.mainExecutor) { result ->
                    if (continuation.isActive) continuation.resume(result)
                }
            } catch (e: Exception) {
                if (continuation.isActive) continuation.resume(null)
            }
        }

    @SuppressLint("MissingPermission")
    fun locate(granted: Boolean) {
        if (!granted) { message("Location permission denied. Enter a landmark or street."); return }
        if (location?.isActive == true || state.value.submitting) return
        location = viewModelScope.launch {
            val previous = state.value.coordinates
            state.update { it.copy(coordinates = "Getting location…") }
            try {
                val manager = context.getSystemService(LocationManager::class.java)
                val fine = context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                // GPS is accurate but slow or silent indoors; network (Wi-Fi / cell) is fast indoors. Use both.
                val providers = listOfNotNull(LocationManager.GPS_PROVIDER.takeIf { fine }, LocationManager.NETWORK_PROVIDER)
                    .filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
                if (providers.isEmpty() || !LocationManagerCompat.isLocationEnabled(manager))
                    error("Turn on Location in your phone settings, or enter a landmark.")
                fun known(maxAgeMs: Long) = providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
                    .filter { System.currentTimeMillis() - it.time in 0..maxAgeMs }
                // 1. A fix the phone got in the last 2 minutes is instant.
                val fix = known(120_000).minByOrNull { it.accuracy }
                    // 2. Otherwise ask GPS and network at the same time and take the first answer (up to 30 s).
                    ?: withTimeoutOrNull(30_000) {
                        channelFlow {
                            providers.forEach { provider -> launch { currentFix(manager, provider)?.let { send(it) } } }
                        }.firstOrNull()
                    }
                    // 3. Last resort: anything the phone knew in the last 10 minutes.
                    ?: known(600_000).maxByOrNull { it.time }
                if (fix == null) error("Could not get your location. Move near a window or outside, or enter a landmark.")
                state.update { it.copy(lat = fix.latitude, lng = fix.longitude, currentLocationSelected = true,
                    landmarkError = "", coordinates = String.format(Locale.US, "%.5f°, %.5f°", fix.latitude, fix.longitude)) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                state.update { it.copy(coordinates = previous) }
                message(e.message ?: "Location unavailable. Enter a landmark.")
            }
        }
    }

    fun choosePhoto() {
        if (state.value.submitting) return
        if (state.value.photos.size >= 3) message("Up to 3 photos")
        else actions.trySend(ReportingEvent.ChoosePhoto)
    }
    fun photo(uri: Uri?, camera: Bitmap?) {
        if (state.value.submitting || state.value.photos.size >= 3 || (uri == null && camera == null)) return
        val id = UUID.randomUUID().toString()
        sources[id] = uri to camera
        state.update { it.copy(photos = it.photos + ReportPhoto(id, 0, "Report photo", PhotoStatus.Uploading)) }
        prepare(id)
    }
    fun retryPhoto(id: String) {
        if (state.value.photos.any { it.id == id && it.status == PhotoStatus.Failed }) prepare(id)
    }
    private fun prepare(id: String) {
        val source = sources[id] ?: return
        fun update(change: ReportPhoto.() -> ReportPhoto) = state.update { s ->
            s.copy(photos = s.photos.map { if (it.id == id) it.change() else it })
        }
        update { copy(status = PhotoStatus.Uploading, percent = 0) }
        viewModelScope.launch {
            try {
                val prepared = withContext(Dispatchers.IO) {
                    prepareEvidencePhoto(context, source.first, source.second) { update { copy(percent = 65) } }
                }
                images[id] = prepared
                update { copy(bitmap = prepared.bitmap, status = PhotoStatus.Ready, percent = 100,
                    takenLabel = photoTimeLabel(prepared.takenAt, prepared.source.stored)) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { update { copy(status = PhotoStatus.Failed) }; message("Could not read photo. Retry or remove it.") }
        }
    }
    fun removePhoto(id: String) {
        if (state.value.submitting) return
        sources.remove(id)
        images.remove(id)
        edit { copy(photos = photos.filterNot { it.id == id }) }
    }

    fun submit() {
        val s = state.value
        if (s.submitting) { message("Report pending confirmation. It will sync when online."); return }
        val validated = s.validateFields()
        state.value = validated
        if (listOf(validated.incidentError, validated.peopleError, validated.landmarkError, validated.barangayError)
                .any(String::isNotEmpty)) return
        if (location?.isActive == true) { message("Waiting for your current location."); return }
        if (s.notes.length > 4000) { message("Keep notes to 4,000 characters or fewer."); return }
        if (s.photos.any { it.status != PhotoStatus.Ready }) { message("Wait for photos, or retry or remove failed photos."); return }
        val who = reporter ?: run { message("Checking your reporting profile. Try Submit Report again."); loadReporter(); return }
        val details = ReportDetails(requireNotNull(s.incident).name, requireNotNull(s.people).stored,
            s.landmark.trim(), s.barangay, s.notes.trim(), s.lat, s.lng, s.photos.map { images.getValue(it.id).bytes },
            s.photos.map { images.getValue(it.id).takenAt }, s.photos.map { images.getValue(it.id).source.stored })
        state.update { it.copy(submitting = true) }
        viewModelScope.launch {
            try {
                repository.submit(reportId, who, details).collect { delivery ->
                    when (delivery) {
                        Delivery.Pending -> {
                            preferences.setPendingReport(who.uid, reportId)
                            // The screen now explains that the user can leave or close the app.
                            state.update { it.copy(savedLocally = true) }
                        }
                        Delivery.Confirmed -> {
                            preferences.setPendingReport(who.uid, null)
                            showReceipt(reportId, java.util.Date(), details.incidentType,
                                listOf(s.landmark.trim(), s.coordinates, s.barangay).filter(String::isNotBlank).joinToString(", "))
                        }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                preferences.setPendingReport(who.uid, null)
                message(e.reportingMessage())
                reporter = null
                state.update { it.copy(submitting = false, loadingIdentity = true) }
                loadReporter()
            }
        }
    }

    /** True while the Report screen is open. If the user left while a report was waiting for signal,
     *  its receipt is kept and shown, with a short notice, the next time Report is opened. */
    private var onScreen = true
    private var awayReceipt: SubmittedReport? = null
    fun enter() {
        onScreen = true
        awayReceipt?.let {
            awayReceipt = null
            message("Your saved report was sent. Responders can now see it.")
            actions.trySend(ReportingEvent.Submitted(it))
        }
    }
    fun leave() { onScreen = false }

    private fun showReceipt(id: String, time: java.util.Date, incident: String, location: String) {
        val receipt = SubmittedReport(id, java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(time),
            java.text.DateFormat.getDateTimeInstance().format(time), incident, location)
        images.clear()
        sources.clear()
        reportId = UUID.randomUUID().toString()
        state.update { ReportingState(watchId = it.watchId, resident = it.resident,
            registeredBarangay = it.registeredBarangay, contact = it.contact, barangays = it.barangays) }
        if (onScreen) actions.trySend(ReportingEvent.Submitted(receipt)) else awayReceipt = receipt
    }
}
