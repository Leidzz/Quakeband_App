package com.example.quickband.data.incident

import com.example.quickband.data.local.UserPreferences
import com.example.quickband.data.model.DeviceDoc
import com.google.firebase.firestore.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import javax.inject.Inject

internal data class HomeIncident(val id: String, val type: String?, val status: String?, val pending: Boolean, val time: Long?,
    val place: String = "", val people: String = "")
internal data class HomeSnapshot(val name: String, val watch: DeviceDoc?, val incident: HomeIncident?, val cached: Boolean, val verified: Boolean = true,
    val reports: List<HomeIncident> = emptyList(), val contact: String = "")

internal class HomeRepository @Inject constructor(private val db: FirebaseFirestore,
    private val reporting: ReportingRepository, private val preferences: UserPreferences) {

    /** Watches the signed-in profile, linked watches and latest personal report, including cached and pending data. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun observe(uid: String): Flow<HomeSnapshot> = callbackFlow<DocumentSnapshot> {
        val listener = db.collection("users").document(uid).addSnapshotListener(MetadataChanges.INCLUDE) { doc, error ->
            if (error?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                close(IllegalStateException("Firestore denied access to your civilian profile. Contact your project administrator."))
            } else if (error != null) close(error) else if (doc != null) trySend(doc)
        }
        awaitClose { listener.remove() }
    }.flatMapLatest { profile ->
        if (!profile.exists()) {
            if (!profile.metadata.isFromCache) reporting.reporter()
            return@flatMapLatest flowOf(HomeSnapshot("", null, null, true, false))
        }
        check(profile.getString("role") == "civilian") { "Civilian access required." }
        combine(observeQuery(db.collection("devices").whereEqualTo("linkedUserId", uid)),
            observeQuery(db.collection("incidents").whereEqualTo("reporterUid", uid)), preferences.linkedDeviceId) { devices, reports, preferred ->
            val watch = devices.documents.firstOrNull { it.id == preferred } ?: devices.documents.firstOrNull()
            fun stamp(doc: DocumentSnapshot) = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
                ?: doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0L
            // My reports: every report by this civilian, newest first.
            val all = reports.documents.sortedByDescending(::stamp).map {
                HomeIncident(it.id, it.getString("incidentType"), it.getString("status"), it.metadata.hasPendingWrites(),
                    stamp(it).takeIf { t -> t > 0 },
                    listOf(it.getString("landmark"), it.getString("barangay")).mapNotNull { s -> s?.trim()?.takeIf(String::isNotEmpty) }.joinToString(", "),
                    it.getString("peopleCount").orEmpty())
            }
            HomeSnapshot(profile.getString("displayName").orEmpty(), watch?.toObject(DeviceDoc::class.java),
                all.firstOrNull(), devices.metadata.isFromCache, reports = all,
                contact = profile.getString("contact_number").orEmpty())
        }
    }.flowOn(Dispatchers.Default)   // sorting and reading every report stays off the main thread

    /** Emits Firestore query results on local edits, server acknowledgement and remote changes. */
    private fun observeQuery(query: Query): Flow<QuerySnapshot> = callbackFlow {
        val listener = query.addSnapshotListener(MetadataChanges.INCLUDE) { snap, error ->
            if (error != null) close(error) else if (snap != null) trySend(snap)
        }
        awaitClose { listener.remove() }
    }
}
