package com.example.quickband.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.quickband.data.incident.AssignmentRepository
import com.example.quickband.data.incident.SquadQueue
import com.example.quickband.ui.theme.*
import com.google.firebase.firestore.FirebaseFirestoreException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject

internal data class HistoryState(val queue: SquadQueue? = null,
    val message: String = "Connect to verify responder access and load history.", val failed: Boolean = false)

@HiltViewModel
internal class IncidentHistoryViewModel @Inject constructor(repository: AssignmentRepository) : ViewModel() {
    private val attempt = MutableStateFlow(0)
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<HistoryState> = attempt.flatMapLatest {
        repository.queue(completed = true).map { queue ->
            if (queue == null) HistoryState() else {
                val records = queue.rows.sortedByDescending { it.completedAt }
                HistoryState(queue.copy(rows = records), when {
                    queue.squad.isBlank() -> "No squad assigned."
                    records.isEmpty() && queue.cached -> "No completed incidents in the local cache."
                    records.isEmpty() -> "Your squad has no completed incidents yet."
                    queue.cached -> "Showing cached history."
                    else -> ""
                })
            }
        }.onStart { emit(HistoryState()) }.dropReload { it.queue == null && !it.failed }.catch { error ->
            val denied = error is SecurityException || (error is FirebaseFirestoreException &&
                error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED)
            emit(HistoryState(message = if (denied) "Access denied. Check your responder account."
                else "Couldn’t load incident history. Check your connection and retry.", failed = true))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryState())
    fun retry() { attempt.update { it + 1 } }

    /** Back on this tab the listener restarts and first emits its loading state. Keep the loaded list instead
     *  of flashing "Connect to verify…" for a frame; the next snapshot (cache first) replaces it. */
    private fun Flow<HistoryState>.dropReload(loading: (HistoryState) -> Boolean) =
        filterNot { loading(it) && state.value.queue != null }
}

/** Batch 4: Incident history (mockup "Incident history"): rescued incidents of the team, grouped by day. */
@Composable
internal fun IncidentHistoryScreen(onIncidents: () -> Unit, onProximity: () -> Unit,
    profile: () -> Unit, onSelect: (ResponseDetail) -> Unit, vm: IncidentHistoryViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val queue = state.queue
    // Cards and dates are built once per snapshot, not on every recomposition.
    val days = androidx.compose.runtime.remember(queue) {
        val date = DateFormat.getDateInstance(DateFormat.MEDIUM)
        val time = DateFormat.getTimeInstance(DateFormat.SHORT)
        queue?.rows.orEmpty().map { row ->
            val base = teamRow(row, ago = null)
            val rescued = row.completedAt?.let {
                (if (row.status == com.example.quickband.data.model.IncidentStatus.FALSE_ALARM) "false alarm " else "rescued ") + time.format(Date(it))
            }
            row to base.copy(meta = listOfNotNull(base.meta.ifBlank { null }, rescued).joinToString(" \u00b7 "))
        }.groupBy { (row, _) -> row.completedAt?.let { date.format(Date(it)) } ?: "Date unavailable" }
    }
    QbLazyPage(top = { QbLogoBar() }, bottomNav = { ResponderNav(2, onIncidents, onProximity, {}, profile) }, gap = 12.dp) {
        item(key = "heading") { QbHeading("Incident history") }
        if (state.message.isNotBlank()) item(key = "message") {
            QbCard {
                Text(state.message, color = QbMuted, fontSize = 15.sp)
                if (state.failed) QbButton("Retry", vm::retry, kind = QbButtonKind.Ghost)
            }
        }
        days.forEach { (day, records) ->
            item(key = "day:$day") { QbSection(day) }
            items(records, key = { it.first.id }) { (row, card) ->
                IncidentCard(card) {
                    onSelect(ResponseDetail(row.id, row.deviceId, row.location.ifBlank { "Location unavailable" },
                        queue?.squad.orEmpty(), queue?.responder.orEmpty(), "", row.priority, "Unavailable", "Unavailable", row.status, "",
                        civilianReport = row.civilianReport))
                }
            }
        }
    }
}
