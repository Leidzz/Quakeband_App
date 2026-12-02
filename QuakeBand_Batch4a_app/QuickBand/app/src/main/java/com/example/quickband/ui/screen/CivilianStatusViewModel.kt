package com.example.quickband.ui.screen

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.quickband.data.incident.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import java.text.SimpleDateFormat
import java.util.Locale
import javax.inject.Inject

internal data class CivilianStatusUiState(
    val status: CivilianStatus = CivilianStatus("", "Loading…", "", emptyList()),
    val resident: String = "",
    val watchId: String = "",
    // Batch 3: what the redesigned status screen shows
    val stage: String? = null,
    val summary: String = "",
    val assigned: Boolean = false,
    val submitted: String = "",
    val updated: String = "",
    val cached: Boolean = false,
    val message: String? = null,
)

internal sealed class CivilianStatusEvent {
    data object Home : CivilianStatusEvent()
    data object Reports : CivilianStatusEvent()
    data object Dial : CivilianStatusEvent()
    data class Message(val text: String) : CivilianStatusEvent()
}

@HiltViewModel
internal class CivilianStatusViewModel @Inject constructor(repository: ReportingRepository) : ViewModel() {
    private val receipt = MutableStateFlow<String?>(null)
    private val actions = Channel<CivilianStatusEvent>(Channel.BUFFERED)
    val events = actions.receiveAsFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState = receipt.filterNotNull().flatMapLatest { id ->
        if (id.isBlank() || '/' in id) flowOf(render(CivilianTracking(message = "No report selected.")))
        else repository.progress(id).map(::render).catch { emit(render(CivilianTracking(message = it.reportingMessage()))) }
    // Keeps the last status while the screen is briefly hidden (camera, dialer) instead of blanking it.
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CivilianStatusUiState())

    fun open(id: String?) { receipt.value = id.orEmpty() }
    fun home() { actions.trySend(CivilianStatusEvent.Home) }
    fun reports() { actions.trySend(CivilianStatusEvent.Reports) }
    fun call() { actions.trySend(CivilianStatusEvent.Dial) }
    fun profile() { message(uiState.value.resident.ifBlank { "Civilian profile details unavailable." }) }
    fun watch() { message(uiState.value.watchId.ifBlank { "No linked watch available." }) }
    private fun message(text: String) { actions.trySend(CivilianStatusEvent.Message(text)) }

    private fun render(data: CivilianTracking): CivilianStatusUiState {
        val report = data.progress
        if (report == null && data.message == null) return CivilianStatusUiState()
        val clock = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        val rows = buildList {
            if (report == null) {
                add(CivilianUpdate("Status unavailable", data.message.orEmpty(), "—", UpdatePhase.Pending))
            } else {
                add(CivilianUpdate("Submitted", "Your report was sent.", report.submitted?.let(clock::format) ?: "—", UpdatePhase.Complete))
                val title = when (report.stage) {
                    "DETECTED" -> "Received by BFP"
                    "LOCATED" -> "On the way / Located"
                    "ATTENDED" -> "Attended"
                    "RESCUED" -> "Resolved"
                    else -> "Status unavailable"
                }
                val detail = when {
                    report.cached -> "Last known status."
                    title == "Status unavailable" -> "No verified report update is available."
                    else -> "Latest incident status."
                }
                add(CivilianUpdate(title, detail, report.updated?.let(clock::format) ?: "—",
                    if (report.stage == "RESCUED") UpdatePhase.Complete else UpdatePhase.Current))
            }
        }
        val short = SimpleDateFormat("h:mm a", Locale.getDefault())
        return CivilianStatusUiState(CivilianStatus("", "Team details unavailable", "", rows), data.resident, data.watchId,
            stage = report?.stage, summary = report?.summary.orEmpty(), assigned = report?.assigned == true,
            submitted = report?.submitted?.let(short::format).orEmpty(), updated = report?.updated?.let(short::format).orEmpty(),
            cached = report?.cached == true, message = data.message)
    }
}
