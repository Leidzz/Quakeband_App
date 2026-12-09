package com.example.quickband.data.incident

import android.util.Log
import com.example.quickband.data.ble.BeaconReading
import com.google.firebase.Timestamp
import com.google.firebase.firestore.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import com.example.quickband.data.auth.AuthRepository
import com.example.quickband.data.model.requiresEvidence
import com.example.quickband.data.model.IncidentStatus
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.tasks.await
import javax.inject.Inject

/** The active incident for a watch. [beacon] is true when the Rescuer App created it from a detection. */
internal data class BeaconIncident(val id: String, val cached: Boolean, val beacon: Boolean = false,
    /** When it was last changed (for a rescued incident: about when it was marked RESCUED). */
    val updated: Long? = null,
    /** Closed as FALSE_ALARM instead of RESCUED (v6). */
    val falseAlarm: Boolean = false,
    /** MANUAL, FALL or QUAKE. A new SOS with a different trigger is a new emergency. */
    val trigger: String = "")

/** Everything known about one watch: its open beacon incident [active] (if any), its latest RESCUED beacon
 *  incident [rescued] when nothing is open, and the [ids] of all its incidents (for the BCN id suffix). */
internal data class DeviceIncidents(val active: BeaconIncident?, val ids: Set<String>, val rescued: BeaconIncident? = null)

internal class BeaconIncidentRepository @Inject constructor(private val db: FirebaseFirestore, private val auth: AuthRepository) {
    /**
     * Observes this watch's beacon incidents, including cached and offline (pending) changes.
     * Only `sourceType == "beacon"` counts: a civilian report also stores the reporter's own watch in
     * `deviceId`, but it is not this watch's SOS, so it is never matched to a detected beacon.
     */
    fun observe(deviceId: String) = callbackFlow<DeviceIncidents> {
        val registration = db.collection("incidents").whereEqualTo("deviceId", deviceId)
            .addSnapshotListener(MetadataChanges.INCLUDE) { result, error ->
                if (error != null) close(error)
                else if (result != null) {
                    fun time(d: DocumentSnapshot, field: String) =
                        d.getTimestamp(field, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
                    val beacons = result.documents.filter { it.getString("sourceType") == "beacon" }
                    val latest = beacons.filter { it.getString("status") in setOf("DETECTED", "LOCATED", "ATTENDED") }
                        .maxByOrNull { time(it, "createdAt") ?: 0L }
                    val rescued = if (latest != null) null else beacons.filter { it.getString("status") in setOf("RESCUED", "FALSE_ALARM") }
                        .maxByOrNull { time(it, "updatedAt") ?: time(it, "createdAt") ?: 0L }
                    trySend(DeviceIncidents(latest?.let { BeaconIncident(it.id, result.metadata.isFromCache, true) },
                        result.documents.map { it.id }.toSet(),
                        rescued?.let { BeaconIncident(it.id, result.metadata.isFromCache, true,
                            time(it, "updatedAt") ?: time(it, "status_updated_at"), it.getString("status") == "FALSE_ALARM",
                            it.getString("triggerReason").orEmpty()) }))
                }
            }
        awaitClose { registration.remove() }
    }

    /**
     * Saves one SOS reading (DATA_CONTRACT.md, beacon incident).
     * No [active] incident: creates `BCN-<watch hex>-<yyyyMMdd>`. Two responders who detect the
     * same watch build the same ID, so Firestore keeps one incident.
     * [active] beacon incident: refreshes signal, pulse, battery and last-detected time.
     * Writes are queued by Firestore when offline, so this never waits for the network.
     * [squad] is the detecting responder's team: a team that finds a beacon is assigned to it
     * right away. The head responder sets the barangay (area) in the dashboard.
     */
    fun record(reading: BeaconReading, active: BeaconIncident?, ids: Set<String>, squad: String = "",
        /** False while the team already marked this same SOS rescued: no new incident, only the watch's last seen. */
        createNew: Boolean = true) {
        val uid = auth.currentUser?.uid ?: return
        val trigger = reading.triggerReason ?: return
        if (!watchId.matches(reading.deviceId)) return
        val seen = Timestamp(java.util.Date(reading.timestamp))
        val live: Map<String, Any?> = mapOf("rssi" to reading.rssi, "heartRate" to reading.heartRate,
            "batteryPercent" to reading.batteryPercent, "lastDetectedAt" to seen, "lastDetectedBy" to uid)
        val incidents = db.collection("incidents")
        if (active == null && createNew) {
            val day = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
                .apply { timeZone = java.util.TimeZone.getTimeZone("Asia/Manila") }.format(seen.toDate())
            val base = "BCN-${reading.deviceId.removePrefix("QB-")}-$day"
            val id = (listOf(base) + (2..9).map { "$base-$it" }).firstOrNull { it !in ids } ?: return
            val stamp = FieldValue.serverTimestamp()
            incidents.document(id).set(live + mapOf("sourceType" to "beacon", "deviceId" to reading.deviceId,
                "status" to IncidentStatus.DETECTED.name, "createdAt" to stamp, "updatedAt" to stamp,
                "triggerReason" to trigger, "detectedBy" to uid, "detectedAt" to seen) +
                (if (squad.isNotBlank()) mapOf("assignedSquad" to squad, "assignedAt" to stamp, "assignedBy" to uid) else emptyMap()))
                .addOnFailureListener { Log.e("QB_BLE", "beacon incident $id was not saved", it) }
        } else if (active != null && active.beacon) {
            incidents.document(active.id).update(live)
                .addOnFailureListener { Log.e("QB_BLE", "beacon reading for ${active.id} was not saved", it) }
        }
        // Keeps the owner's app and the dashboard current. Fails quietly for an unregistered watch.
        val device = mutableMapOf<String, Any>("lastSeen" to seen)
        reading.batteryPercent?.let { device["batteryPercent"] = it }
        db.collection("devices").document(reading.deviceId).update(device)
            .addOnFailureListener { Log.d("QB_BLE", "device ${reading.deviceId} not updated: ${it.message}") }
    }

    private val watchId = Regex("QB-[A-F0-9]{16}")

    /** Resolves the advertised hardware ID through the assigned civilian profile and labels cached ownership. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun observeOwner(id: String): Flow<String> = document("devices", id).flatMapLatest { device ->
        val uid = device.getString("linkedUserId")
        // This app only writes lastSeen/battery to the device, so a pending write does not change who owns it.
        val local = device.metadata.isFromCache || device.metadata.hasPendingWrites()
        when {
            uid.isNullOrBlank() -> flowOf(if (local) "Owner unknown offline" else "Unassigned watch")
            else -> document("users", uid).map { profile ->
                val name = profile.getString("displayName").orEmpty().ifBlank {
                    listOfNotNull(profile.getString("first_name"), profile.getString("last_name")).joinToString(" ").trim()
                }
                when {
                    name.isBlank() || profile.metadata.hasPendingWrites() -> "Owner unavailable"
                    local || profile.metadata.isFromCache -> "Last known owner: $name"
                    else -> "Registered to $name"
                }
            }.onStart { emit("Checking registration…") }
        }
    }.catch { emit("Owner unavailable") }.distinctUntilChanged().flowOn(Dispatchers.Default)

    /** Watches the selected incident only while the authenticated account has a responder profile.
     * Uses acknowledged profile snapshots, including cached snapshots while offline.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun response(id: String): Flow<ResponseRecord?> = auth.authStateFlow.map { it?.uid }.distinctUntilChanged().flatMapLatest { uid ->
        flow {
            emit(null)
            check(!uid.isNullOrBlank()) { "Sign in as a responder." }
            val roles = setOf("responder", "head_responder")
            val responderProfile = document("responders", uid).dropWhile { it.metadata.isFromCache && !it.exists() }
            emitAll(combine(document("users", uid), responderProfile) { user, responder ->
                if (responder.getBoolean("active") == false || user.metadata.hasPendingWrites() || responder.metadata.hasPendingWrites() ||
                    (user.exists() && user.getString("role") !in roles) || responder.getString("role") !in roles) {
                    throw SecurityException("Responder access could not be verified. Connect and retry.")
                }
                listOfNotNull(responder.getString("squad_id"), responder.getString("responder_code"))
                    .filter(String::isNotBlank).joinToString(" • ").ifBlank { "Responder" }
            }.distinctUntilChanged().flatMapLatest { identity ->
                document("incidents", id).map { doc ->
                    if (!doc.exists() && doc.metadata.isFromCache) return@map null
                    check(doc.exists()) { "Incident no longer exists." }
                    ResponseRecord(uid, identity, (doc.getString("deviceId") ?: doc.getString("device_id")).orEmpty(), doc.incidentLocation(),
                        doc.incidentStage(),
                        doc.metadata.hasPendingWrites(), doc.metadata.isFromCache, (doc.getTimestamp("createdAt") ?: doc.getTimestamp("date_reported"))?.toDate()?.time,
                        (doc.getTimestamp("updatedAt") ?: doc.getTimestamp("status_updated_at"))?.toDate()?.time, doc.isCivilianReport(),
                        doc.getString("incidentType") ?: doc.getString("description").orEmpty(), doc.getString("notes").orEmpty(),
                        doc.getString("status")?.firstOrNull()?.isLowerCase() == true, doc.getDouble("lat"), doc.getDouble("lng"),
                        trigger = doc.getString("triggerReason").orEmpty(), heartRate = doc.getLong("heartRate")?.toInt(),
                        battery = doc.getLong("batteryPercent")?.toInt(), signal = doc.getLong("rssi")?.toInt(),
                        lastDetected = doc.getTimestamp("lastDetectedAt")?.toDate()?.time,
                        respondingUid = doc.getString("respondingUid").orEmpty(), people = doc.getString("peopleCount").orEmpty(),
                        reporterUid = doc.getString("reporterUid").orEmpty(),
                        landmark = doc.getString("landmark").orEmpty(), barangay = doc.getString("barangay").orEmpty(),
                        photos = (doc.get("photos") as? List<*>).orEmpty().mapNotNull { (it as? com.google.firebase.firestore.Blob)?.toBytes() }.take(3),
                        photoTakenAt = (doc.get("photoTakenAt") as? List<*>).orEmpty().map { (it as? Timestamp)?.toDate()?.time }.take(3),
                        photoTimeSource = (doc.get("photoTimeSource") as? List<*>).orEmpty().map { it as? String }.take(3),
                        falseAlarmReason = doc.getString("falseAlarmReason").orEmpty())
                }.flatMapLatest { record ->
                    if (record == null || record.device.isBlank()) flowOf(record)
                    else observeOwner(record.device).onStart { emit("Checking registration…") }.map { record.copy(owner = it) }
                }.flatMapLatest { record ->
                    // Civilian report: the optional name and number the reporter gave (users/{uid}, responders may read it).
                    if (record == null || record.reporterUid.isBlank() || '/' in record.reporterUid) flowOf(record)
                    else document("users", record.reporterUid)
                        .map { u -> record.copy(reporterName = u.getString("displayName").orEmpty(),
                            reporterContact = u.getString("contact_number").orEmpty()) }
                        .catch { emit(record) }
                        .onStart { emit(record) }
                }.flatMapLatest { record ->
                    // Who pressed "I'm responding": name from responders/{uid}, or "You".
                    val who = record?.respondingUid.orEmpty()
                    when {
                        record == null || who.isBlank() || '/' in who -> flowOf(record)
                        who == uid -> flowOf(record.copy(respondingName = "You"))
                        else -> document("responders", who)
                            .flatMapLatest { r ->
                                val name = listOfNotNull(r.getString("first_name"), r.getString("last_name"))
                                    .joinToString(" ").trim().ifBlank { r.getString("responder_code").orEmpty() }
                                val squad = r.getString("squad_id").orEmpty()
                                // Name plus team, e.g. "Juan Cruz · Special Rescue Force".
                                if (squad.isBlank() || '/' in squad) flowOf(record.copy(respondingName = name))
                                else document("squads", squad).map { s ->
                                    record.copy(respondingName = "$name · " + (s.getString("squad_label")?.takeIf(String::isNotBlank) ?: squad))
                                }.catch { emit(record.copy(respondingName = "$name · $squad")) }
                            }
                            .catch { emit(record) }
                            .onStart { emit(record) }
                    }
                }
            })
        }
    }.flowOn(Dispatchers.Default)   // copies the photo Blobs and reads every field off the main thread

    /** Queues the reviewed [target] from [current] with a server timestamp and awaits acknowledgement. Firestore rules reject stale transitions at commit.
     * Every change records who made it and when, and adds one `statusHistory` entry for the dashboard's activity feed. */
    /**
     * v6: closes an open beacon incident as FALSE_ALARM (no photo) with an optional [reason], plus one
     * statusHistory entry. Returns the write without waiting: offline it is queued and syncs later.
     */
    fun falseAlarm(id: String, uid: String, reason: String): com.google.android.gms.tasks.Task<Void> {
        check(auth.currentUser?.uid == uid) { "Your account changed. Reopen the incident." }
        val stamp = FieldValue.serverTimestamp()
        val acted = Timestamp.now()
        val why = reason.trim().take(300)
        val incident = db.collection("incidents").document(id)
        val fields = mutableMapOf<String, Any>("status" to IncidentStatus.FALSE_ALARM.name, "status_updated_by" to uid,
            "status_updated_at" to stamp, "status_event_time" to acted, "updatedAt" to stamp)
        val entry = mutableMapOf<String, Any>("status" to IncidentStatus.FALSE_ALARM.name, "changed_by" to uid,
            "event_time" to acted, "synced_at" to stamp)
        if (why.isNotEmpty()) { fields["falseAlarmReason"] = why; entry["reason"] = why }
        return db.runBatch { batch ->
            batch.update(incident, fields)
            batch.set(incident.collection("statusHistory").document(), entry)
        }
    }

    /** "I'm responding": the first responder to claim becomes the assigned responder. Rules reject a second claim.
     *  Returns the write without waiting: offline it is queued and syncs later (like [falseAlarm]). */
    fun claim(id: String, uid: String): com.google.android.gms.tasks.Task<Void> {
        check(auth.currentUser?.uid == uid) { "Your account changed. Reopen the incident." }
        return db.collection("incidents").document(id)
            .update(mapOf("respondingUid" to uid, "respondingAt" to FieldValue.serverTimestamp()))
    }

    suspend fun advance(id: String, uid: String, current: IncidentStatus, target: IncidentStatus, legacy: Boolean, evidence: ByteArray?,
        claim: Boolean = false, evidenceTakenAt: Long? = null, evidenceSource: String? = null) {
        check(auth.currentUser?.uid == uid) { "Your account changed. Reopen the incident." }
        check(current.isValidTransitionTo(target)) { "Review the current status before updating." }
        val stamp = FieldValue.serverTimestamp()
        val acted = Timestamp.now()   // phone time of the action; differs from the server time after an offline sync
        val stage = if (legacy) target.name.lowercase() else target.name
        val audit = mapOf("status" to stage, "status_updated_by" to uid,
            "status_updated_at" to stamp, "status_event_time" to acted)
        // Marking LOCATED with nobody responding also claims the incident (same write, allowed by the rules).
        val claimed = if (claim && !legacy) mapOf("respondingUid" to uid, "respondingAt" to stamp) else emptyMap()
        val fields = (if (legacy) audit else audit + ("updatedAt" to stamp)) + claimed
        val incident = db.collection("incidents").document(id)
        val history = incident.collection("statusHistory").document()
        val entry = mapOf("status" to stage, "changed_by" to uid, "event_time" to acted, "synced_at" to stamp)
        if (!target.requiresEvidence) {
            db.runBatch { batch ->
                batch.update(incident, fields)
                batch.set(history, entry)
            }.await()
            return
        }
        require(evidence != null && evidence.size in 1..200000) { "Attach a photo before confirming." }
        val proof = incident.collection("statusProofs").document()
        db.runBatch { batch ->
            batch.set(proof, mapOf("photo" to Blob.fromBytes(evidence), "stage" to target.name,
                "responderUid" to uid, "createdAt" to stamp) +
                // v8: when the photo was taken (camera/EXIF) or picked, phone time.
                (if (evidenceTakenAt != null) mapOf("takenAt" to Timestamp(java.util.Date(evidenceTakenAt)),
                    "takenAtSource" to (evidenceSource ?: "picked")) else emptyMap()))
            batch.update(incident, fields + ("statusProofId" to proof.id))
            batch.set(history, entry)
        }.await()
    }

    /** Removes the document listener when the selection, account, or screen changes. */
    private fun document(collection: String, id: String): Flow<DocumentSnapshot> = callbackFlow {
        val registration = db.collection(collection).document(id).addSnapshotListener(MetadataChanges.INCLUDE) { doc, error ->
            if (error != null) close(error) else if (doc != null) trySend(doc)
        }
        awaitClose { registration.remove() }
    }
}

internal data class ResponseRecord(val uid: String, val identity: String, val device: String, val location: String,
    val status: IncidentStatus?, val pending: Boolean, val cached: Boolean, val created: Long?, val updated: Long? = null, val civilianReport: Boolean = false, val type: String = "", val notes: String = "", val legacy: Boolean = false, val latitude: Double? = null, val longitude: Double? = null, val owner: String = "",
    val trigger: String = "", val heartRate: Int? = null, val battery: Int? = null, val signal: Int? = null, val lastDetected: Long? = null,
    /** Batch 4: who pressed "I'm responding", the people count, and the civilian reporter's optional name and number. */
    val respondingUid: String = "", val people: String = "", val reporterUid: String = "",
    val reporterName: String = "", val reporterContact: String = "",
    /** What the civilian typed, their photos (JPEG bytes), and the name of whoever is responding. */
    val landmark: String = "", val barangay: String = "", val photos: List<ByteArray> = emptyList(),
    val respondingName: String = "",
    /** v6: why it was closed as a false alarm (optional). */
    val falseAlarmReason: String = "",
    /** v8: when each reporter photo was taken or picked (epoch ms, may be null), and how that time was found. */
    val photoTakenAt: List<Long?> = emptyList(), val photoTimeSource: List<String?> = emptyList())
