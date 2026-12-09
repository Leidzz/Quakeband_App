package com.example.quickband.data.incident

import com.example.quickband.data.auth.AuthRepository
import com.example.quickband.data.model.DeviceDoc
import com.example.quickband.data.model.IncidentStatus
import com.example.quickband.data.model.UserProfile
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import kotlinx.coroutines.channels.awaitClose
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.tasks.await
import javax.inject.Inject

internal data class Reporter(val uid: String, val profile: UserProfile, val phone: String,
    val barangay: String, val watch: DeviceDoc?)

internal data class ReportDetails(val incidentType: String, val peopleCount: String,
    val landmark: String, val barangay: String, val notes: String, val lat: Double?,
    val lng: Double?, val photos: List<ByteArray>,
    /** v8: phone time each photo was taken (camera/EXIF) or picked, epoch ms, same order as [photos]. */
    val photoTakenAt: List<Long> = emptyList(), val photoTimeSource: List<String> = emptyList())

internal enum class Delivery { Pending, Confirmed }

internal data class DeliveredReport(val time: java.util.Date, val incident: String, val location: String)
internal data class CivilianProgress(val stage: String?, val submitted: java.util.Date?, val updated: java.util.Date?, val cached: Boolean,
    val summary: String = "", val assigned: Boolean = false)

internal data class CivilianTracking(val resident: String = "", val watchId: String = "",
    val progress: CivilianProgress? = null, val message: String? = null)

internal class ReportingRepository @Inject constructor(
    private val auth: AuthRepository,
    private val db: FirebaseFirestore,
) {
    /** Tracks the receipt owner's incident while their Firestore profile grants civilian access.
     * Cache and pending-write metadata keep offline updates distinct from confirmed progress. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun progress(id: String): Flow<CivilianTracking> = auth.authStateFlow.flatMapLatest { user ->
        if (user == null) return@flatMapLatest flowOf(CivilianTracking(message = "Sign in to view report updates."))
        db.collection("users").document(user.uid).snapshots().flatMapLatest { profile ->
            if (profile.getString("role") != "civilian") {
                val reason = if (!profile.exists() && profile.metadata.isFromCache)
                    "Connect to verify your reporting profile." else "Civilian access required."
                return@flatMapLatest flowOf(CivilianTracking(message = reason))
            }
            val name = profile.getString("displayName").orEmpty().ifBlank { user.email ?: "Civilian" }
            val watch = callbackFlow<String> {
                val listener = db.collection("devices").whereEqualTo("linkedUserId", user.uid).limit(1)
                    .addSnapshotListener { result, error ->
                        if (error != null) close(error) else trySend(result?.documents?.firstOrNull()?.id.orEmpty())
                    }
                awaitClose { listener.remove() }
            }
            // Right after an offline report syncs, the server may not have it yet and briefly denies the read.
            // Retry quietly for a short while instead of showing an access error.
            val incident = db.collection("incidents").document(id).snapshots()
                .retryWhen { cause, attempt ->
                    val denied = cause is com.google.firebase.firestore.FirebaseFirestoreException &&
                        cause.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED
                    if (denied && attempt < 6) { kotlinx.coroutines.delay(1500L * (attempt + 1)); true } else false
                }
            combine(incident, watch) { doc, watchId ->
                val message = when {
                    !doc.exists() && doc.metadata.isFromCache -> "No cached report. Connect to load updates."
                    !doc.exists() -> "No report found."
                    doc.getString("reporterUid") != user.uid -> "You do not have access to this report."
                    doc.metadata.hasPendingWrites() -> "Waiting to sync."
                    else -> null
                }
                val summary = listOf(doc.getString("incidentType"),
                    doc.getString("peopleCount")?.takeIf(String::isNotBlank)?.let { if (it == "1") "1 person" else "$it people" },
                    listOf(doc.getString("landmark"), doc.getString("barangay")).mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
                        .joinToString(", ").takeIf(String::isNotEmpty))
                    .filterNotNull().joinToString(" \u00b7 ")
                val progress = if (message == null) CivilianProgress(doc.getString("status"),
                    doc.getTimestamp("createdAt")?.toDate(), doc.getTimestamp("updatedAt")?.toDate(),
                    doc.metadata.isFromCache, summary, !doc.getString("assignedSquad").isNullOrBlank()) else null
                CivilianTracking(name, watchId, progress, message)
            }
        }.onStart { emit(CivilianTracking()) }
    }.flowOn(kotlinx.coroutines.Dispatchers.Default)

    /** Emits document contents and acknowledgement changes and detaches when tracking stops. */
    private fun DocumentReference.snapshots(): Flow<DocumentSnapshot> = callbackFlow {
        val listener = addSnapshotListener(MetadataChanges.INCLUDE) { doc, error ->
            if (error != null) close(error) else if (doc != null) trySend(doc)
        }
        awaitClose { listener.remove() }
    }
    /** Loads the signed-in civilian and their linked watch, using Firestore's offline cache.
     * First-time callers need connectivity to establish their anonymous identity/profile. */
    suspend fun reporter(): Reporter {
        val user = auth.currentUser ?: auth.signInAnonymously().getOrThrow()
        val ref = db.collection("users").document(user.uid)
        var doc = ref.get().await()
        if (!doc.exists()) {
            check(!doc.metadata.isFromCache) { "Connect to verify your reporting profile." }
            db.runTransaction { tx ->
                if (!tx.get(ref).exists()) tx.set(ref, mapOf("role" to "civilian",
                    "displayName" to user.displayName.orEmpty(), "email" to user.email.orEmpty(),
                    "createdAt" to FieldValue.serverTimestamp()))
            }.await()
            doc = ref.get().await()
        }
        check(doc.getString("role") == "civilian") { "Only civilians can submit this report." }
        val watches = db.collection("devices").whereEqualTo("linkedUserId", user.uid).limit(1).get().await()
        return Reporter(user.uid, requireNotNull(doc.toObject(UserProfile::class.java)),
            doc.getString("contact_number")?.takeIf { it.isNotBlank() } ?: doc.getString("contactNumber") ?: user.phoneNumber.orEmpty(), doc.getString("barangay").orEmpty(),
            watches.documents.firstOrNull()?.toObject(DeviceDoc::class.java))
    }

    /** Queues one complete DETECTED incident, including bounded JPEGs. Emits Pending only
     * after a local snapshot and Confirmed only after server acknowledgement. */
    fun submit(id: String, reporter: Reporter, report: ReportDetails): Flow<Delivery> = callbackFlow {
        check(auth.currentUser?.uid == reporter.uid) { "Your account changed. Reopen Reports." }
        val ref = db.collection("incidents").document(id)
        val stamp = FieldValue.serverTimestamp()
        val write = ref.set(mapOf(
            "reporterUid" to reporter.uid, "deviceId" to reporter.watch?.deviceId.orEmpty(),
            "createdAt" to stamp, "updatedAt" to stamp, "status" to IncidentStatus.DETECTED.name,
            "incidentType" to report.incidentType, "peopleCount" to report.peopleCount,
            "landmark" to report.landmark, "barangay" to report.barangay, "notes" to report.notes,
            "lat" to report.lat, "lng" to report.lng, "photos" to report.photos.map(Blob::fromBytes),
            "photoTakenAt" to report.photoTakenAt.map { com.google.firebase.Timestamp(java.util.Date(it)) },
            "photoTimeSource" to report.photoTimeSource,
        ))
        val listener = ref.addSnapshotListener(MetadataChanges.INCLUDE) { snap, _ ->
            if (snap?.metadata?.hasPendingWrites() == true) trySend(Delivery.Pending)
        }
        write.addOnSuccessListener { trySend(Delivery.Confirmed); close() }
        write.addOnFailureListener { close(it) }
        awaitClose { listener.remove() }
    }

    /** Resumes a queued submission and returns its receipt only after a server-confirmed snapshot. */
    fun receipt(id: String): Flow<DeliveredReport> = callbackFlow {
        val registration = db.collection("incidents").document(id).addSnapshotListener(MetadataChanges.INCLUDE) { doc, error ->
            if (error != null) close(error)
            else if (doc != null && !doc.metadata.hasPendingWrites() && !doc.metadata.isFromCache) {
                val created = doc.getTimestamp("createdAt")
                if (created == null) close(IllegalStateException("The queued report was not accepted. Please submit again."))
                else {
                    val coordinates = doc.getDouble("lat")?.let { lat -> "$lat°, ${doc.getDouble("lng")}°" }
                    val place = listOfNotNull(doc.getString("landmark"), coordinates, doc.getString("barangay"))
                        .filter(String::isNotBlank).joinToString(", ")
                    trySend(DeliveredReport(created.toDate(), doc.getString("incidentType").orEmpty(), place))
                    close()
                }
            }
        }
        awaitClose { registration.remove() }
    }
}

/** Translates Firebase failures into reporting actions the civilian can take. */
internal fun Throwable.reportingMessage(): String = when {
    this is FirebaseFirestoreException && code == FirebaseFirestoreException.Code.PERMISSION_DENIED ->
        "Firestore denied this request. Check account access with your project administrator."
    this is FirebaseNetworkException || (this is FirebaseFirestoreException &&
        code == FirebaseFirestoreException.Code.UNAVAILABLE) -> "Offline. Connect and try again."
    this is IllegalStateException -> message ?: "Reporting is unavailable."
    else -> "Could not complete this request. Please try again."
}
