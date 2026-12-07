package com.example.quickband.ui.screen

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.quickband.data.device.DeviceRepository
import com.example.quickband.data.local.UserPreferences
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.firestore.FirebaseFirestoreException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class WatchLinkingViewModel @Inject constructor(
    private val devices: DeviceRepository,
    private val preferences: UserPreferences,
) : ViewModel() {
    sealed class WatchLinkingEvent {
        data class Message(val text: String) : WatchLinkingEvent()
        data class Linked(val id: String, val battery: Int) : WatchLinkingEvent()
        data class Failed(val text: String) : WatchLinkingEvent()
    }

    private val state = MutableStateFlow(LinkWatchScreenState())
    val uiState = state.asStateFlow()
    private val actions = Channel<WatchLinkingEvent>(Channel.BUFFERED)
    val events = actions.receiveAsFlow()

    fun onCodeChanged(code: String) {
        if (!state.value.busy) state.update { it.copy(watchCode = code) }
    }

    fun onLinkMyWatch() {
        if (state.value.busy) return
        val input = state.value.watchCode.trim()
        if (!Regex("[a-zA-Z0-9]{6}").matches(input)) {
            actions.trySend(WatchLinkingEvent.Message("Please enter a valid 6-character code."))
            return
        }
        state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                val watch = devices.claim(input.uppercase())
                preferences.recordLinkedWatch(watch.deviceId)
                actions.send(WatchLinkingEvent.Linked(watch.deviceId, watch.batteryPercent ?: -1))   // -1 = "Unknown"
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val code = (e as? FirebaseFirestoreException)?.code
                val reason = when {
                    code == FirebaseFirestoreException.Code.PERMISSION_DENIED -> "Permission denied. Check your civilian account."
                    e is FirebaseNetworkException || code in listOf(FirebaseFirestoreException.Code.UNAVAILABLE,
                        FirebaseFirestoreException.Code.DEADLINE_EXCEEDED) -> "Connect to the internet to link your watch, or skip for now."
                    e is IllegalStateException -> e.message ?: "Unable to link this watch."
                    else -> "Could not finish linking. Please try again."
                }
                if (e is com.example.quickband.data.device.PairingCodeException) {
                    actions.send(WatchLinkingEvent.Failed(reason))
                } else {
                    state.update { it.copy(busy = false) }
                    actions.send(WatchLinkingEvent.Message(reason))
                }
            }
        }
    }
}
