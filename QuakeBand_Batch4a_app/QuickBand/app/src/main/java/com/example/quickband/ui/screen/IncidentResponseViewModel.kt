package com.example.quickband.ui.screen

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.quickband.data.incident.BeaconIncidentRepository
import com.example.quickband.data.incident.ResponseRecord
import com.example.quickband.data.model.requiresEvidence
import com.example.quickband.data.model.IncidentStatus
import com.example.quickband.data.model.reached
import com.google.firebase.firestore.FirebaseFirestoreException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.tasks.await
import javax.inject.Inject

internal data class IncidentResponseState(val detail: ResponseDetail, val canAdvance: Boolean,
    val target: IncidentStatus? = null, val manualMessage: String? = null, val canConfirm: Boolean = false,
    val submitting: Boolean = false, val offlineReceipt: StatusReceipt? = null, val photo: Bitmap? = null, val preparingPhoto: Boolean = false,
    val claiming: Boolean = false, val reporterPhotos: List<Bitmap> = emptyList(), val closing: Boolean = false,
    /** v8: "Taken ..." label per reporter photo (blank when the report has no photo time). */
    val reporterPhotoTimes: List<String> = emptyList())
internal sealed class ResponseEvent {
    data class Updated(val receipt: StatusReceipt) : ResponseEvent()
    data object Back : ResponseEvent()
    data class Message(val text: String) : ResponseEvent()
}

@HiltViewModel
internal class IncidentResponseViewModel @Inject constructor(private val repo: BeaconIncidentRepository,
    @ApplicationContext private val context: Context, private val saved: SavedStateHandle,
    private val preferences: com.example.quickband.data.local.UserPreferences) : ViewModel() {
    private val blank = ResponseDetail("", "Unavailable", "Unavailable", "Unavailable", "Responder", "Unavailable",
        "Unavailable", "Unavailable", "Unavailable", null, "Loading…", stageNote = "Loading incident…")
    private val state = MutableStateFlow(IncidentResponseState(blank, false))
    val uiState = state.asStateFlow()
    private val actions = Channel<ResponseEvent>(Channel.BUFFERED)
    val events = actions.receiveAsFlow()
    private var last: ResponseRecord? = null
    private var selected: ResponseDetail? = null
    private var observing: Job? = null
    private var photo: PreparedPhoto? = null
    private var preparingPhoto = false
    private var photoJob: Job? = null

    fun removePhoto() {
        if (busy || preparingPhoto) return
        photo = null
        render()
    }

    fun attach(uri: Uri?, bitmap: Bitmap?) {
        if (busy || target?.requiresEvidence != true || (uri == null && bitmap == null)) return
        photoJob?.cancel()
        photo = null
        preparingPhoto = true
        rejection = null
        render()
        photoJob = viewModelScope.launch {
            try {
                photo = withContext(Dispatchers.IO) { prepareEvidencePhoto(context, uri, bitmap) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { rejection = "Could not read the photo. Choose another or take a new one." }
            finally {
                if (uri?.authority == "${context.packageName}.proofphotos") {
                    withContext(NonCancellable + Dispatchers.IO) {
                        runCatching { context.contentResolver.delete(uri, null, null) }
                    }
                }
            }
            preparingPhoto = false
            render()
        }
    }

    private var busy = false
    private var target: IncidentStatus?
        get() = saved["manualTarget"]
        set(value) { saved["manualTarget"] = value }
    private var rejection: String? = null
    private var owner: String? = null

    fun open(selection: ResponseDetail?) {
        if (observing?.isActive == true && selection?.incidentId == selected?.incidentId) {
            selected = selection
            render()
            return
        }
        observing?.cancel()
        selected = selection
        if (selection == null || selection.incidentId.isBlank()) { unavailable("No incident selected."); return }
        observing = viewModelScope.launch {
            try {
                repo.response(selection.incidentId).collect { record ->
                    last = record
                    if (record == null) unavailable("Loading incident and verifying access. Connect if no cached data is available.")
                    else {
                        if (owner != null && owner != record.uid) throw SecurityException()
                        owner = record.uid
                        if (!busy && !record.pending && !record.cached) announceOfflineUpdate(selection.incidentId, record)
                        if (!busy && saved.get<Boolean>("manualSubmitted") == true && !record.pending && !record.cached) {
                            saved["manualSubmitted"] = false
                            // A snapshot can confirm the stage after restart, but cannot identify
                            // which responder's write committed. Only a write acknowledgement earns a receipt.
                            if (record.status != null && target == record.status) {
                                closeReview()
                                actions.send(ResponseEvent.Message("Current status confirmed: ${record.status.name}."))
                            } else rejection = "Review the current status before submitting again."
                        }
                        render()
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { unavailable(reason(e)) }
        }
    }

    private suspend fun announceOfflineUpdate(id: String, record: ResponseRecord) {
        val stage = preferences.pendingStatus(id)?.let { s -> IncidentStatus.entries.firstOrNull { it.name == s } } ?: return
        val now = record.status ?: return
        preferences.setPendingStatus(id, null)
        if (now.reached(stage)) {
            // Same "Status updated" card as an online update, marked as sent after reconnecting.
            val time = java.text.SimpleDateFormat("HH:mm:ss z", java.util.Locale.getDefault())
                .format(java.util.Date(record.updated ?: System.currentTimeMillis()))
            val parts = record.identity.split(" \u2022 ")
            val detail = selected
            actions.send(ResponseEvent.Updated(StatusReceipt(id, record.location.ifBlank { detail?.location.orEmpty() },
                stage, time, parts.last(), if (parts.size > 1) parts.first() else detail?.squad.orEmpty(),
                OFFLINE_SENT, "Server timestamp", ownerUid = record.uid)))
        } else actions.send(ResponseEvent.Message(
            "Your offline update (${stage.displayName(record.civilianReport)}) was not saved. Check the status and try again."))
    }

    private fun unavailable(text: String) {
        last = null
        state.value = IncidentResponseState(blank.copy(activity = "Unavailable", stageNote = text), false, target, text)
    }

    private fun render() {
        val r = last ?: return
        val detail = selected ?: return
        val sameDevice = detail.beacon == r.device && r.device.isNotBlank()
        val stage = r.status
        val note = when {
            r.pending -> "${stage?.displayName(r.civilianReport) ?: "Status"} · Waiting to sync"
            busy -> "Saving status…"
            stage == null -> "Unknown incident status"
            r.cached -> "${stage.displayName(r.civilianReport)} · Cached"
            else -> null
        }
        val requested = target
        val submitting = busy || r.pending || saved.get<Boolean>("manualSubmitted") == true
        val canAdvance = stage != null && !stage.closed && !submitting && !closing
        val valid = stage != null && requested != null && stage.isValidTransitionTo(requested)
        val manualMessage = when {
            rejection != null -> rejection
            r.pending -> "Status update saved on this phone. Waiting for server confirmation."
            submitting -> "Waiting for server confirmation."
            stage == null -> "Current incident status unavailable."
            requested != null && !valid -> "The incident status changed. Return to the incident to review it."
            r.cached -> "Showing cached status. An update will sync when online."
            else -> null
        }
        val localTime = saved.get<Long>("manualSubmittedAt")
        val offlineReceipt = if (requested != null && stage == requested && r.pending && r.cached &&
            saved.get<Boolean>("manualSubmitted") == true && saved.get<String>("manualSubmitter") == r.uid && localTime != null) {
            val time = java.text.SimpleDateFormat("HH:mm:ss z", java.util.Locale.getDefault()).format(java.util.Date(localTime))
            StatusReceipt(detail.incidentId, r.location.ifBlank { detail.location }, requested, time,
                r.identity.substringAfterLast(" • "), r.identity.substringBeforeLast(" • ", detail.squad),
                "Queued for auto relay", if (System.currentTimeMillis() - localTime < 60000) "Just now" else "Local time", r.uid)
        } else null
        state.value = IncidentResponseState(detail.copy(person = r.owner, identity = r.identity, stage = stage, stageNote = note, civilianReport = r.civilianReport, latitude = r.latitude, longitude = r.longitude, reportType = r.type, notes = r.notes, hasDevice = r.device.isNotBlank(),
            vitals = com.example.quickband.data.ble.beaconSummary(r.trigger.ifBlank { null }, r.heartRate, r.battery),
            vitalsNote = listOfNotNull(r.signal?.let { "Signal $it dBm" }, r.lastDetected?.let {
                "Last detected " + java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(it)) })
                .joinToString(" · "),
            respondingUid = r.respondingUid, respondingMe = r.respondingUid.isNotBlank() && r.respondingUid == r.uid,
            people = r.people, reporterName = r.reporterName, reporterContact = r.reporterContact,
            landmark = r.landmark, barangay = r.barangay, respondingName = r.respondingName, falseAlarmReason = r.falseAlarmReason,
            trigger = r.trigger, pulse = r.heartRate, battery = r.battery, rssi = r.signal, lastDetected = r.lastDetected,
            beacon = r.device.ifBlank { "Unavailable" }, band = r.device.ifBlank { "Unavailable" },
            location = r.location.ifBlank { detail.location }, signal = if (sameDevice) detail.signal else "Unavailable",
            strength = if (sameDevice) detail.strength else "Unavailable",
            activity = when {
                r.pending -> "Pending sync"
                stage == IncidentStatus.RESCUED -> "Rescued"
                stage == IncidentStatus.FALSE_ALARM -> "False alarm"
                r.created != null -> java.text.DateFormat.getDateTimeInstance().format(java.util.Date(r.created))
                else -> "Unavailable"
            }), canAdvance, requested, manualMessage, canAdvance && valid && (requested?.requiresEvidence != true || photo != null), submitting, offlineReceipt, photo?.bitmap, preparingPhoto, claiming, reporterPhotos(r.photos), closing,
            r.photos.indices.map { i -> r.photoTakenAt.getOrNull(i)?.let { photoTimeLabel(it, r.photoTimeSource.getOrNull(i)) }.orEmpty() })
    }

    private var claiming = false

    // The reporter's photos, decoded once per change (small previews, not full size).
    private var photoSource: List<ByteArray>? = null
    private var photoBitmaps: List<Bitmap> = emptyList()
    private fun reporterPhotos(bytes: List<ByteArray>): List<Bitmap> {
        val old = photoSource
        if (old != null && old.size == bytes.size && old.indices.all { old[it].contentEquals(bytes[it]) }) return photoBitmaps
        photoSource = bytes
        if (bytes.isEmpty()) { photoBitmaps = emptyList(); return photoBitmaps }
        viewModelScope.launch {
            val decoded = withContext(Dispatchers.Default) { decodePhotos(bytes) }
            if (photoSource === bytes) { photoBitmaps = decoded; render() }
        }
        return photoBitmaps
    }

    private fun decodePhotos(bytes: List<ByteArray>): List<Bitmap> =
        bytes.mapNotNull { b ->
            try {
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, bounds)
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 800) sample *= 2
                android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
            } catch (_: Exception) { null }
        }

    /** "I'm responding" (Batch 4). The first responder to claim becomes the assigned responder. */
    fun claim() {
        val record = last ?: return
        val id = selected?.incidentId ?: return
        if (claiming || record.respondingUid.isNotBlank() || record.legacy || record.status?.closed != false) return
        claiming = true
        render()
        viewModelScope.launch {
            try {
                // Online it waits a moment for the server; offline it does not hang: the claim is queued
                // and the incident already shows "You" from the local copy.
                val write = repo.claim(id, record.uid)
                val confirmed = withTimeoutOrNull(4_000) { write.await(); true } == true
                actions.send(ResponseEvent.Message(if (confirmed) "You are now responding to this incident."
                    else "Saved offline. You are responding; it syncs when you reconnect."))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                actions.send(ResponseEvent.Message(if (e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED)
                    "Another responder already took this incident." else reason(e)))
            } finally { claiming = false; render() }
        }
    }

    fun review() {
        if (!state.value.canAdvance) return
        rejection = null
        target = state.value.detail.nextStage
        render()
    }

    fun closeReview() {
        photoJob?.cancel()
        photo = null
        preparingPhoto = false
        target = null
        rejection = null
        state.value = state.value.copy(target = null, canConfirm = false, manualMessage = null, offlineReceipt = null)
    }

    fun confirm() {
        val target = target ?: return
        val record = last ?: return
        val stage = record.status ?: return
        val id = selected?.incidentId ?: return
        if (!state.value.canConfirm || !stage.isValidTransitionTo(target)) return
        rejection = null
        val evidence = photo
        busy = true
        saved["manualSubmittedAt"] = System.currentTimeMillis()
        saved["manualSubmitter"] = record.uid
        saved["manualSubmitted"] = true
        render()
        viewModelScope.launch {
            // Remember the change on the phone; if it only reaches the server later (even after the app
            // was closed), the next time this incident is opened the responder is told it was sent.
            preferences.setPendingStatus(id, target.name)
            try {
                repo.advance(id, record.uid, stage, target, record.legacy, evidence?.bytes,
                    claim = target == IncidentStatus.LOCATED && record.respondingUid.isBlank(),
                    evidenceTakenAt = evidence?.takenAt, evidenceSource = evidence?.source?.stored)
                preferences.setPendingStatus(id, null)
                selected?.let { confirmed(it, record, target) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                preferences.setPendingStatus(id, null)
                rejection = reason(e); actions.send(ResponseEvent.Message(reason(e)))
            }
            finally { saved["manualSubmitted"] = false; busy = false; render() }
        }
    }
    private suspend fun confirmed(detail: ResponseDetail, record: ResponseRecord, target: IncidentStatus) {
        val acknowledged = last?.takeIf { it.uid == record.uid && it.status == target && !it.pending && !it.cached }
        val time = java.text.SimpleDateFormat("HH:mm:ss z", java.util.Locale.getDefault())
            .format(java.util.Date(acknowledged?.updated ?: System.currentTimeMillis()))
        val parts = record.identity.split(" • ")
        closeReview()
        actions.send(ResponseEvent.Updated(StatusReceipt(detail.incidentId, record.location.ifBlank { detail.location },
            target, time, parts.last(), if (parts.size > 1) parts.first() else detail.squad,
            "Status update confirmed by server", if (acknowledged?.updated != null) "Server timestamp" else "Acknowledged locally", ownerUid = record.uid)))
    }

    private fun reason(e: Exception): String = when {
        e is SecurityException -> "Responder access could not be verified. Reopen when online."
        e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ->
            "Update or access denied. Check the responder role and current incident status."
        e is IllegalStateException -> e.message ?: "Incident unavailable."
        else -> "Incident unavailable. Check your connection and reopen."
    }
    private var closing = false

    /**
     * v6: closes this beacon incident as a false alarm. Online, it waits a moment for the server; offline it
     * does not hang: it is queued, the list shows "Saved offline", and "Offline update sent" once it syncs.
     */
    fun falseAlarm(why: String) {
        val record = last ?: return
        val id = selected?.incidentId ?: return
        val stage = record.status ?: return
        if (closing || busy || record.civilianReport || record.legacy || stage.closed) return
        closing = true
        render()
        viewModelScope.launch {
            preferences.setPendingStatus(id, IncidentStatus.FALSE_ALARM.name)
            try {
                val write = repo.falseAlarm(id, record.uid, why)
                val confirmed = withTimeoutOrNull(4_000) { write.await(); true } == true
                if (confirmed) {
                    preferences.setPendingStatus(id, null)
                    actions.send(ResponseEvent.Message("Marked as a false alarm."))
                } else actions.send(ResponseEvent.Message("Saved offline. It syncs when you reconnect."))
                actions.send(ResponseEvent.Back)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                preferences.setPendingStatus(id, null)
                actions.send(ResponseEvent.Message(reason(e)))
            } finally { closing = false; render() }
        }
    }

    fun back() { actions.trySend(ResponseEvent.Back) }
    fun profile() { actions.trySend(ResponseEvent.Message(last?.identity ?: state.value.detail.stageNote.orEmpty())) }
}
