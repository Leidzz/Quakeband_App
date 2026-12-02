package com.example.quickband.ui.screen

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.quickband.data.incident.BeaconIncidentRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

internal data class SyncReceiptState(
    val receipt: StatusReceipt? = null,
    val details: Boolean = false,
    val identity: String = "",
    val message: String = "Loading receipt. Connect if responder details are unavailable offline.",
)

internal sealed class SyncReceiptEvent {
    data object Incident : SyncReceiptEvent()
    data object Assignments : SyncReceiptEvent()
    data class Message(val text: String) : SyncReceiptEvent()
}

@HiltViewModel
internal class StatusSyncedViewModel @Inject constructor(
    private val repository: BeaconIncidentRepository,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val state = MutableStateFlow(SyncReceiptState())
    val uiState = state.asStateFlow()
    private val actions = Channel<SyncReceiptEvent>(Channel.BUFFERED)
    val events = actions.receiveAsFlow()
    private var observation: Job? = null

    fun open(receipt: StatusReceipt?) {
        observation?.cancel()
        state.value = SyncReceiptState()
        if (receipt == null || receipt.incident.isBlank() || receipt.ownerUid.isNullOrBlank()) {
            unavailable("No verified status receipt is available.")
            return
        }
        observation = viewModelScope.launch {
            try {
                repository.response(receipt.incident).collect { record ->
                    if (record == null) {
                        state.value = SyncReceiptState()
                    } else {
                        if (record.uid != receipt.ownerUid) throw SecurityException()
                        // The receipt describes the acknowledged transition, even after later incident changes.
                        state.value = SyncReceiptState(receipt, saved["syncDetails"] ?: false, record.identity, "")
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                unavailable(when {
                    e is SecurityException || (e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) ->
                        "Permission denied. Open the receipt with its responder account."
                    e is IllegalStateException -> e.message ?: "Incident unavailable."
                    else -> "Receipt unavailable. Check your connection and reopen the incident."
                })
            }
        }
    }
    private fun unavailable(text: String) {
        state.value = SyncReceiptState(message = text)
        actions.trySend(SyncReceiptEvent.Message(text))
        actions.trySend(SyncReceiptEvent.Incident)
    }
    fun details(show: Boolean) {
        if (state.value.receipt == null) return
        saved["syncDetails"] = show
        state.update { it.copy(details = show) }
    }
    fun incident() {
        if (state.value.receipt?.stage == com.example.quickband.data.model.IncidentStatus.RESCUED) assignments()
        else actions.trySend(SyncReceiptEvent.Incident)
    }
    fun assignments() { if (state.value.receipt != null) actions.trySend(SyncReceiptEvent.Assignments) }
    fun profile() {
        val current = state.value
        actions.trySend(SyncReceiptEvent.Message(current.identity.ifBlank { current.message }))
    }
}
