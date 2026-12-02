package com.example.quickband.ui.screen

import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.quickband.data.ble.*
import com.example.quickband.data.incident.*
import com.google.firebase.firestore.FirebaseFirestoreException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import java.util.Locale
import javax.inject.Inject

internal data class ProximityState(val paused: Boolean = true, val criticalOnly: Boolean = false,
    val identity: String = "—", val detail: String = "Connect to verify responder access.",
    val elapsed: String = "00:00", val count: Int = 0, val cards: List<Beacon> = emptyList(),
    val empty: String = "", val radar: BeaconReading? = null, val rings: Set<ProximityLabel> = emptySet())

internal sealed class ProximityEvent {
    data object Permissions : ProximityEvent()
    data object Actions : ProximityEvent()
    data object Incidents : ProximityEvent()
    data class Select(val detail: ResponseDetail) : ProximityEvent()
    data class Message(val text: String) : ProximityEvent()
}

@HiltViewModel
internal class ProximityViewModel @Inject constructor(private val ble: BleRepository,
    private val assignments: AssignmentRepository, private val incidents: BeaconIncidentRepository,
    private val saved: SavedStateHandle) : ViewModel() {
    private val state = MutableStateFlow(ProximityState())
    val uiState = state.asStateFlow()
    private val actions = Channel<ProximityEvent>(Channel.BUFFERED)
    val events = actions.receiveAsFlow()
    private var squad: SquadQueue? = null
    private var gate: Job? = null
    private var scanner: Job? = null
    private var foreground = false
    private var permitted = false
    private var requested = false
    private var issue: String? = null
    private var started = 0L
    private var elapsedMs = 0L
    private val readings = mutableMapOf<String, BeaconReading>()
    private val owners = mutableMapOf<String, String>()
    private val matches = mutableMapOf<String, BeaconIncident?>()
    /** Latest RESCUED beacon incident per watch (when none is open). */
    private val rescued = mutableMapOf<String, BeaconIncident>()
    /** Watches seen in standby after their rescue: their next SOS is a new emergency. */
    private val reset = mutableSetOf<String>()
    /** Last time each watch was heard (scan clock), kept after its dot disappears. */
    private val lastHeard = mutableMapOf<String, Long>()
    /** Wall-clock start of the current stretch of hearing each watch without a 2-minute silence. */
    private val heardSince = mutableMapOf<String, Long>()
    /** Incident IDs per watch. A key is present only after Firestore answered for that watch. */
    private val known = mutableMapOf<String, Set<String>>()
    /** When (elapsed ms) the last reading of each watch was written to Firestore. */
    private val saves = mutableMapOf<String, Long>()
    private val listeners = mutableMapOf<String, Job>()

    init {
        verify()
        viewModelScope.launch {
            while (isActive) {
                delay(1000)
                if (scanner != null || readings.isNotEmpty()) {
                    val now = SystemClock.elapsedRealtime()
                    readings.values.filterNot { it.isFreshAt(now) }.forEach {
                        readings.remove(it.deviceId)
                        owners.remove(it.deviceId)
                        matches.remove(it.deviceId)
                        rescued.remove(it.deviceId)
                        known.remove(it.deviceId)
                        saves.remove(it.deviceId)
                        listeners.remove(it.deviceId)?.cancel()
                    }
                    render()
                }
            }
        }
    }

    private fun verify() {
        if (gate?.isActive == true) return
        gate = viewModelScope.launch {
            try {
                assignments.queue().collect {
                    squad = it
                    if (it == null) clearSession()
                    reconcile()
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                squad = null
                clearSession()
                issue = failure(e)
                android.util.Log.e("QB_BLE", "responder access error", e)
                render()
            }
        }
    }
    private fun failure(e: Exception) = when {
        e is SecurityException || (e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) ->
            "Permission denied. Check responder access and Bluetooth permissions."
        e is IllegalStateException -> e.message ?: "Scanner unavailable."
        else -> "Connection unavailable. Resume to retry."
    }
    private fun clearSession() {
        stop()
        listeners.values.forEach { it.cancel() }
        listeners.clear()
        readings.clear()
        matches.clear()
        rescued.clear()
        reset.clear()
        lastHeard.clear()
        heardSince.clear()
        known.clear()
        saves.clear()
        owners.clear()
        elapsedMs = 0L
    }
    fun visible(active: Boolean, granted: Boolean) {
        foreground = active
        permitted = granted
        reconcile()
    }
    fun permission(granted: Boolean) {
        permitted = granted
        issue = if (granted) null else "Permission denied. Allow Bluetooth and location permissions, then resume scanning."
        if (!granted) android.util.Log.e("QB_BLE", "permission denied")
        reconcile()
    }
    private fun reconcile() {
        if (!foreground || squad == null || saved.get<Boolean>("paused") == true || issue != null || !permitted) {
            stop()
            if (foreground && squad != null && !permitted && !requested && issue == null && saved.get<Boolean>("paused") != true) {
                requested = true
                actions.trySend(ProximityEvent.Permissions)
            }
        } else if (scanner == null) {
            started = SystemClock.elapsedRealtime()
            scanner = viewModelScope.launch(start = CoroutineStart.LAZY) {
                try {
                    ble.scanForBeacons().collect { reading ->
                        if (reading.capturedElapsedMs < (readings[reading.deviceId]?.capturedElapsedMs ?: 0L)) return@collect
                        readings[reading.deviceId] = reading
                        val prev = lastHeard[reading.deviceId]
                        if (prev == null || reading.capturedElapsedMs - prev >= QUIET_MS) heardSince[reading.deviceId] = System.currentTimeMillis()
                        lastHeard[reading.deviceId] = maxOf(prev ?: 0L, reading.capturedElapsedMs)
                        if (!reading.sos && reading.deviceId in rescued) reset += reading.deviceId
                        if (reading.deviceId !in listeners) observe(reading.deviceId)
                        save(reading)
                        render()
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { issue = failure(e); stop(); render() }
            }
            scanner?.start()
        }
        render()
    }
    private fun observe(id: String) {
        listeners[id] = viewModelScope.launch {
            launch { incidents.observeOwner(id).collect { owners[id] = it; render() } }
            try {
                incidents.observe(id).collect {
                    matches[id] = it.active
                    if (it.rescued != null) rescued[id] = it.rescued else rescued.remove(id)
                    if (it.active != null) reset.remove(id)
                    known[id] = it.ids
                    readings[id]?.let(::save)
                    render()
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { android.util.Log.e("QB_BLE", "incident lookup error", e)
                matches.remove(id)
                rescued.remove(id)
                known.remove(id)
                render() }
        }
    }
    /** Writes an SOS reading at most once every 30 s per watch, after Firestore answered for that watch. */
    private fun save(reading: BeaconReading) {
        if (!reading.sos || squad == null) return
        val ids = known[reading.deviceId] ?: return
        val last = saves[reading.deviceId]
        if (last != null && reading.capturedElapsedMs - last in 0L until 30_000L) return
        saves[reading.deviceId] = reading.capturedElapsedMs
        incidents.record(reading, matches[reading.deviceId], ids, squad?.squad.orEmpty(),
            createNew = rescuedNow(reading.deviceId) == null)
    }

    /**
     * The watch's rescued beacon incident while its SOS is the same emergency: the dot shows green for the
     * whole team and no new incident is made. It becomes a new emergency (a new incident, red dot) when:
     * the watch was seen in standby after the rescue; or this phone did not hear it for 2 minutes after the
     * rescue (the SOS was turned off, or the rescuer left); or 6 hours have passed since the rescue.
     */
    private fun rescuedNow(device: String): BeaconIncident? {
        if (matches[device] != null || device in reset) return null
        val r = rescued[device] ?: return null
        // A different trigger (e.g. the rescued SOS was MANUAL and now it says QUAKE) is a new emergency.
        val nowTrigger = readings[device]?.triggerReason
        if (r.trigger.isNotBlank() && nowTrigger != null && nowTrigger != r.trigger) return null
        val at = r.updated ?: return r
        if (System.currentTimeMillis() - at > 6 * 60 * 60 * 1000L) return null
        val since = heardSince[device]
        if (since != null && since - at >= QUIET_MS) return null
        return r
    }

    private companion object {
        /** Not heard this long after a rescue: the next SOS from that watch is a new emergency. */
        const val QUIET_MS = 2 * 60 * 1000L
        /** A dot stays on the radar this long after the watch's last packet. */
        const val VISIBLE_MS = 10_000L
    }
    private fun stop() {
        scanner?.let { elapsedMs += SystemClock.elapsedRealtime() - started; it.cancel() }
        scanner = null
    }
    fun toggle() {
        if (scanner != null) saved["paused"] = true else {
            saved["paused"] = false
            requested = false
            issue = null
            listeners.filterValues { it.isCompleted }.keys.toList().forEach { listeners.remove(it) }
            verify()
        }
        reconcile()
    }
    fun filter(critical: Boolean) { saved["critical"] = critical; render() }
    fun focus(id: String?, device: String?) {
        saved["focusedIncident"] = id
        saved["focusedDevice"] = device
        render()
    }
    private fun render() {
        val q = squad
        val now = SystemClock.elapsedRealtime()
        val critical = saved.get<Boolean>("critical") == true
        val device = saved.get<String>("focusedDevice")
        // A dot disappears 10 s after its last packet (the watch stops broadcasting when its SOS is turned
        // off). Its data is kept 60 s, so a short dropout does not reload the owner and incident.
        val scoped = readings.values.filter { (device == null || it.deviceId == device) && now - it.capturedElapsedMs < VISIBLE_MS }
        val cards = scoped.sortedByDescending { it.rssi }.map { r ->
            val done = rescuedNow(r.deviceId)
            val incident = matches[r.deviceId] ?: done
            val incidentId = saved.get<String>("focusedIncident") ?: incident?.id
            val assigned = q?.rows?.find { it.id == incidentId }
            val urgent = assigned?.priority?.lowercase(Locale.ROOT) in setOf("critical", "critical urgency", "critical sos", "sos high priority")
            val tier = if (done != null) 2 else if (urgent || r.sos) 0 else if (incident != null) 1 else 2
            val strength = when (ProximityLabel.fromRssi(r.rssi)) {
                ProximityLabel.IMMEDIATE -> "Strong"
                ProximityLabel.NEAR -> "Moderate"
                ProximityLabel.FAR -> "Faint"
            }
            val age = ((now - r.capturedElapsedMs) / 1000).coerceAtLeast(0)
            Beacon(incidentId ?: "Unavailable", r.deviceId, assigned?.priority?.takeUnless { it.isBlank() || it == "—" }
                    ?: triggerLabel(r.triggerReason) ?: "Unavailable",
                "${r.rssi} dBm", strength, if (age < 5) "Just now" else "${age}s ago", java.text.DateFormat.getTimeInstance().format(java.util.Date(r.timestamp)),
                if (assigned != null) "Assigned" else "Unavailable", if (assigned != null) q.squad else "Unavailable", tier, owners[r.deviceId] ?: "Checking registration…",
                beaconSummary(r.triggerReason, r.heartRate, r.batteryPercent),
                rescued = done != null && !done.falseAlarm, falseAlarm = done?.falseAlarm == true)
        }
        val visible = cards.filter { !critical || it.level == 0 }
            .sortedByDescending { it.incident == saved.get<String>("focusedIncident") }
        val seconds = (elapsedMs + if (scanner != null) SystemClock.elapsedRealtime() - started else 0L) / 1000
        state.value = ProximityState(scanner == null, critical, q?.let { "${it.squad.ifBlank { "—" }} • ${it.responder.ifBlank { "—" }}" } ?: "—",
            issue ?: when {
                q == null -> "Connect to verify responder access."
                !permitted -> "Bluetooth permission required."
                scanner == null -> "Beacon sweep paused"
                else -> "Listening for Distress Beacons..."
            }, String.format(Locale.US,"%02d:%02d",seconds/60,seconds%60), cards.size, visible,
            if (visible.isNotEmpty() || scanner == null) "" else if (critical) "No critical SOS beacons detected." else "No beacons found.",
            scoped.maxByOrNull { it.rssi }, scoped.map { ProximityLabel.fromRssi(it.rssi) }.toSet())
    }
    fun select(device: String) {
        val incident = saved.get<String>("focusedIncident") ?: matches[device]?.id ?: rescuedNow(device)?.id
        val queue = squad
        val reading = state.value.cards.firstOrNull { it.id == device }
        if (queue == null || incident == null || reading == null) {
            message("No active incident is available for this beacon.")
            return
        }
        val dispatch = queue.rows.firstOrNull { it.id == incident }
        actions.trySend(ProximityEvent.Select(ResponseDetail(incident, device, dispatch?.title ?: incident,
            queue.squad, state.value.identity, "", reading.tier,
            reading.signal, reading.strength, dispatch?.status, reading.detected)))
    }
    fun actions() { actions.trySend(ProximityEvent.Actions) }
    fun incidents() { actions.trySend(ProximityEvent.Incidents) }
    fun profile() = message(state.value.identity.takeUnless { it == "—" } ?: state.value.detail)
    fun status() = message("${state.value.detail} · ${state.value.elapsed} · ${state.value.count} detected")
    private fun message(text: String) { actions.trySend(ProximityEvent.Message(text)) }
}
