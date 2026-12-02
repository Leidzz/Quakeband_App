package com.example.quickband.ui.screen

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.quickband.data.incident.AssignmentRepository
import com.example.quickband.data.incident.SquadQueue
import com.example.quickband.data.local.UserPreferences
import com.example.quickband.data.model.IncidentStatus
import com.example.quickband.data.model.reached
import com.google.firebase.firestore.FirebaseFirestoreException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import javax.inject.Inject

internal data class AssignmentState(val rows: List<Assignment> = emptyList(), val counts: List<Int> = listOf(0,0,0),
    val selected: Int = 0, val squad: String = "—", val responder: String = "—",
    val banner: String = "Loading…", val message: String = "Connect to verify responder access and load assignments.",
    val sync: String = "Waiting for assignments", val cached: Boolean = false,
    val notices: List<SyncNotice> = emptyList())

/** An offline status change that reached the server ([sent]) or was not saved (the incident is still [current]). */
internal data class SyncNotice(val id: String, val sent: Boolean, val title: String, val stage: String, val current: String)
internal sealed class AssignmentEvent {
    data object Back : AssignmentEvent()
    data class Select(val detail: ResponseDetail) : AssignmentEvent()
    data class Message(val text: String) : AssignmentEvent()
}

@HiltViewModel
internal class AssignedIncidentsViewModel @Inject constructor(private val repository: AssignmentRepository,
    private val saved: SavedStateHandle, private val preferences: UserPreferences) : ViewModel() {
    private val state = MutableStateFlow(AssignmentState())
    val uiState = state.asStateFlow()
    private val actions = Channel<AssignmentEvent>(Channel.BUFFERED)
    val events = actions.receiveAsFlow()
    private var queue: SquadQueue? = null
    private var reader: Job? = null
    /** Offline status changes made on this phone that were not announced yet (incident id -> stage). */
    private var pendingStages: Map<String, String> = emptyMap()
    init {
        load()
        viewModelScope.launch { preferences.pendingStatuses.collect { pendingStages = it; render() } }
        viewModelScope.launch { while (isActive) { delay(60000); render() } }
    }

    private fun load() {
        if (reader?.isActive == true) return
        reader = viewModelScope.launch {
            try {
                repository.queue().collect {
                    queue = it
                    if (it == null) state.value = AssignmentState() else render()
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                queue = null
                val reason = when {
                    e is SecurityException || (e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) ->
                        "Permission denied. Check responder and squad access."
                    e is IllegalStateException -> e.message ?: "Assignments unavailable."
                    else -> "Could not load assignments. Check your connection and tap Incidents to retry."
                }
                state.value = AssignmentState(banner = "Unavailable", message = reason)
            }
        }
    }

    private fun render() {
        val q = queue ?: return
        val selected = saved.get<Int>("filter") ?: 0
        val rows = q.rows.map { teamRow(it) }
        val visible = rows.filter { selected == 0 || it.beacon == (selected == 1) }
        state.value = AssignmentState(visible, listOf(rows.size, rows.count { it.beacon }, rows.count { !it.beacon }),
            selected, if (q.squad.isBlank()) "No team" else "BFP Special Rescue Force", q.responder.ifBlank { "—" },
            if (q.cached) "Cached Queue" else "Active Queue", when {
                q.squad.isBlank() -> "No squad assigned."
                visible.isEmpty() -> if (q.cached) "No cached assignments for this filter." else "No assignments for this filter."
                else -> ""
            }, if (q.cached) "Showing cached assignments" else "Assignment queue synced", q.cached, notices(q))
    }

    /** Offline changes the server now has (or rejected). Shown until the responder opens or dismisses them. */
    private fun notices(q: SquadQueue): List<SyncNotice> = pendingStages.mapNotNull { (id, name) ->
        val stage = IncidentStatus.entries.firstOrNull { it.name == name } ?: return@mapNotNull null
        val d = q.confirmed[id] ?: return@mapNotNull null
        SyncNotice(id, d.status.reached(stage), teamRow(d).title, stage.displayName(d.civilianReport),
            d.status.displayName(d.civilianReport))
    }

    /** View: opens the incident, which shows the "Offline update sent" card (or says it was not saved). */
    fun viewSync(id: String) {
        val q = queue ?: return
        val d = q.confirmed[id] ?: return
        actions.trySend(AssignmentEvent.Select(ResponseDetail(id, d.deviceId, d.location.ifBlank { "Location unavailable" },
            q.squad, q.responder, "", d.priority, "Unavailable", "Unavailable", d.status, "",
            civilianReport = d.civilianReport)))
    }
    fun dismissSync(id: String) { viewModelScope.launch { preferences.setPendingStatus(id, null) } }
    fun filter(index: Int) { if (index in 0..2) { saved["filter"] = index; render() } }
    fun incidents() { filter(0); load() }
    fun back() { actions.trySend(AssignmentEvent.Back) }
    fun select(id: String) {
        val q = queue ?: return
        val row = q.rows.find { it.id == id } ?: return
        actions.trySend(AssignmentEvent.Select(ResponseDetail(id, "", row.location.ifBlank { "Location unavailable" },
            q.squad, q.responder, "", row.priority, "Unavailable", "Unavailable", row.status, "",
            civilianReport = row.civilianReport)))
    }
    fun profile() = message(queue?.let { "${it.responder} • ${it.squad}" } ?: state.value.message)
    fun proximity() = message("Proximity scanning is unavailable.")
    fun status() = message(state.value.message.ifBlank { state.value.sync })
    private fun message(text: String) { actions.trySend(AssignmentEvent.Message(text)) }
}

/** Builds one Team incidents / History card from a team incident (Batch 4). */
internal fun teamRow(d: com.example.quickband.data.incident.Dispatch, ago: Long? = d.started): Assignment {
    val beacon = !d.civilianReport
    val trigger = when (d.trigger) { "FALL" -> "Fall detected"; "QUAKE" -> "Strong quake, no motion"; "MANUAL" -> "Manual SOS"; else -> "Beacon SOS" }
    val type = when (d.incidentType) { "Trapped" -> "Person trapped"; "Collapse" -> "Structural collapse"; "Missing" -> "Missing person"
        "Injured" -> "Injured"; "" -> d.title; else -> d.incidentType }
    val people = when (d.people) { "" -> null; "1" -> "1 person"; else -> "${d.people} people" }
    val time = ago?.let { android.text.format.DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(),
        android.text.format.DateUtils.MINUTE_IN_MILLIS).toString() }
    val title = if (beacon) listOfNotNull(trigger, d.deviceId.takeLast(6).takeIf { it.isNotBlank() }?.let { "Watch \u2026$it" }).joinToString(" \u00b7 ")
        else listOfNotNull(type, people).joinToString(" \u00b7 ")
    val meta = if (beacon) listOfNotNull(d.heartRate?.let { "Pulse $it bpm" }, d.rssi?.let { "Signal $it dBm" }, time).joinToString(" \u00b7 ")
        else listOfNotNull(d.location.takeIf { it.isNotBlank() }, time).joinToString(" \u00b7 ")
    val claim = when { d.respondingUid.isBlank() -> ClaimState.Nobody; d.lead -> ClaimState.You; else -> ClaimState.Other }
    return Assignment(d.id, beacon, title, meta, d.status.name, claim, urgent = beacon && claim == ClaimState.Nobody && d.status == IncidentStatus.DETECTED,
        responder = d.respondingName, pending = d.pending)
}
