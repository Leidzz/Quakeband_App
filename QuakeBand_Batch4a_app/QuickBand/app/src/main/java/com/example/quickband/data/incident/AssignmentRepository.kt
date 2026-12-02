package com.example.quickband.data.incident

import com.example.quickband.data.auth.AuthRepository
import com.example.quickband.data.model.IncidentStatus
import com.google.firebase.firestore.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import javax.inject.Inject

internal data class Dispatch(val id: String, val title: String, val priority: String, val sector: String,
    val status: IncidentStatus, val started: Long?, val lead: Boolean, val cached: Boolean, val civilianReport: Boolean, val location: String, val completedAt: Long? = null,
    /** Batch 4: who is responding (uid, blank = nobody), beacon reading, people count. */
    val respondingUid: String = "", val trigger: String = "", val heartRate: Int? = null, val rssi: Int? = null,
    val people: String = "", val incidentType: String = "", val deviceId: String = "",
    /** Name (or responder code) of whoever pressed "I'm responding". */
    val respondingName: String = "",
    /** A change made on this phone that the server has not confirmed yet (offline update). */
    val pending: Boolean = false)
/** Every incident the head responder assigned to this squad (team), DATA_CONTRACT.md v4. */
internal data class SquadQueue(val squad: String, val responder: String,
    val rows: List<Dispatch>, val cached: Boolean,
    /** Every team incident as the server confirmed it (no local edits, not from cache), by id, any status. */
    val confirmed: Map<String, Dispatch> = emptyMap())

internal class AssignmentRepository @Inject constructor(private val db: FirebaseFirestore, private val auth: AuthRepository) {
    /** Observes the authenticated responder profile using verified Firestore role snapshots. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun profile(): Flow<DocumentSnapshot?> = auth.authStateFlow.map { it?.uid }.distinctUntilChanged().flatMapLatest { uid ->
        flow {
            emit(null)
            check(uid != null) { "Sign in as a responder to view assignments." }
            val responder = db.collection("responders").document(uid)
            val user = db.collection("users").document(uid)
            val userDoc = document(user).filterNot { it.metadata.hasPendingWrites() }
            emitAll(combine(userDoc, verifiedProfile(responder)) { u, r ->
                // The mobile app is for responders; head responders and admins use the dashboard.
                if (r.getBoolean("active") == false || (u.exists() && u.getString("role") != "responder") || r.getString("role") != "responder")
                    throw SecurityException("The mobile app is for responders. Head responders use the web dashboard.")
                r
            })
        }
    }.flowOn(Dispatchers.Default)   // snapshot callbacks arrive on the main thread; read fields off it

    /**
     * Watches every incident the head responder assigned to this squad (the team). The team decides
     * in the field who goes; a responder claims an incident ("I'm responding").
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun queue(completed: Boolean = false): Flow<SquadQueue?> = profile().flatMapLatest { r ->
        if (r == null) return@flatMapLatest flowOf(null)
        val squad = r.getString("squad_id").orEmpty()
        val code = r.getString("responder_code").orEmpty()
        val me = r.id
        if (squad.isBlank() || '/' in squad) return@flatMapLatest flowOf(SquadQueue("", code, emptyList(), false))
        combine(teamIncidents(squad), teamNames(squad), squadLabel(squad)) { list, names, label ->
                val all = list.documents.mapNotNull { incident ->
                    val status = incident.incidentStage() ?: return@mapNotNull null
                    val pending = incident.metadata.hasPendingWrites()
                    Dispatch(incident.id, incident.getString("title") ?: incident.getString("landmark")?.takeIf(String::isNotBlank)
                        ?: incident.getString("incidentType") ?: incident.getString("triggerReason") ?: incident.id,
                        if (incident.getString("sourceType") == "beacon") "Beacon SOS" else "Civilian report", "—",
                        status, (incident.getTimestamp("createdAt") ?: incident.getTimestamp("detectedAt"))?.toDate()?.time,
                        incident.getString("respondingUid") == me, incident.metadata.isFromCache, incident.isCivilianReport(), incident.incidentLocation(),
                        if (completed) (incident.getTimestamp("updatedAt") ?: incident.getTimestamp("status_updated_at"))?.toDate()?.time else null,
                        respondingUid = incident.getString("respondingUid").orEmpty(), trigger = incident.getString("triggerReason").orEmpty(),
                        heartRate = incident.getLong("heartRate")?.toInt(), rssi = incident.getLong("rssi")?.toInt(),
                        people = incident.getString("peopleCount").orEmpty(), incidentType = incident.getString("incidentType").orEmpty(),
                        deviceId = incident.getString("deviceId").orEmpty(),
                        respondingName = incident.getString("respondingUid")?.let { uid ->
                            if (uid == me) "You" else names[uid]?.let { n -> "$n · $label" } }.orEmpty(),
                        pending = pending)
                }
                // An offline RESCUED update stays in Team incidents (shown "Saved offline") until the server
                // confirms it; only then does it move to History. Before, it vanished from both lists.
                val rows = all.filter { (it.status.closed && !it.pending) == completed }
                    .sortedWith(compareByDescending<Dispatch> { it.lead }.thenByDescending { it.started ?: 0L })
                SquadQueue(squad, code, rows, list.metadata.isFromCache || rows.any(Dispatch::cached),
                    confirmed = all.filter { !it.pending && !it.cached }.associateBy(Dispatch::id))
        }
    }.flowOn(Dispatchers.Default)   // parsing and sorting every incident stays off the main thread

    /** Profile snapshots, including cached ones so the list still opens offline. Never local unsynced edits.
     *  The cache only holds what the server already sent to this account, and the rules check every write. */
    private fun verifiedProfile(ref: DocumentReference) = document(ref).dropWhile { it.metadata.isFromCache && !it.exists() }
        .filterNot { it.metadata.hasPendingWrites() }

    /** uid -> "First Last" (or responder code) for everyone in the team, so cards can say who is responding. */
    private fun teamNames(squad: String): Flow<Map<String, String>> = callbackFlow<Map<String, String>> {
        val listener = db.collection("responders").whereEqualTo("squad_id", squad)
            .addSnapshotListener { value, error ->
                if (error != null) trySend(emptyMap())
                else if (value != null) trySend(value.documents.associate { d ->
                    d.id to listOfNotNull(d.getString("first_name"), d.getString("last_name")).joinToString(" ").trim()
                        .ifBlank { d.getString("responder_code").orEmpty() }
                })
            }
        awaitClose { listener.remove() }
    }.onStart { emit(emptyMap()) }

    /** The team's display name (squads/{id}.squad_label), or its id. */
    private fun squadLabel(squad: String): Flow<String> = callbackFlow<String> {
        val listener = db.collection("squads").document(squad).addSnapshotListener { value, _ ->
            trySend(value?.getString("squad_label")?.takeIf(String::isNotBlank) ?: squad)
        }
        awaitClose { listener.remove() }
    }.onStart { emit(squad) }.distinctUntilChanged()

    /** Subscribes to one profile or incident, removing the listener when scope or identity changes. */
    private fun document(ref: DocumentReference): Flow<DocumentSnapshot> = callbackFlow {
        val listener = ref.addSnapshotListener(MetadataChanges.INCLUDE) { value, error ->
            if (error != null) close(error) else if (value != null) trySend(value)
        }
        awaitClose { listener.remove() }
    }

    /** Every incident assigned to this team (by the head responder, or automatically when the team detected the beacon). */
    private fun teamIncidents(squad: String): Flow<QuerySnapshot> = callbackFlow {
        val listener = db.collection("incidents").whereEqualTo("assignedSquad", squad)
            .addSnapshotListener(MetadataChanges.INCLUDE) { value, error ->
                if (error != null) close(error) else if (value != null) trySend(value)
            }
        awaitClose { listener.remove() }
    }
}
