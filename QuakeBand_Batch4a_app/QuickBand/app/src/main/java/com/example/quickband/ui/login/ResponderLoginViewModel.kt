package com.example.quickband.ui.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.quickband.data.auth.AuthRepository
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.firestore.FirebaseFirestoreException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

internal data class ResponderLoginState(val id: String = "", val pin: String = "",
    val visible: Boolean = false, val loading: Boolean = false, val error: String? = null)

internal sealed class ResponderLoginEvent {
    data object Connected : ResponderLoginEvent()
    data object Back : ResponderLoginEvent()
    data class Message(val text: String) : ResponderLoginEvent()
}

@HiltViewModel
internal class ResponderLoginViewModel @Inject constructor(private val auth: AuthRepository,
    private val preferences: com.example.quickband.data.local.UserPreferences) : ViewModel() {
    private val state = MutableStateFlow(ResponderLoginState())
    val uiState = state.asStateFlow()
    private val actions = Channel<ResponderLoginEvent>(Channel.BUFFERED)
    val events = actions.receiveAsFlow()

    /** The screen shows a fixed "BFP-"; only up to 4 digits are typed (BFP-0003 = 8 characters). */
    fun id(value: String) {
        if (state.value.loading) return
        val digits = value.uppercase(java.util.Locale.ROOT).removePrefix("BFP-").filter { it in '0'..'9' }.take(4)
        state.update { it.copy(id = digits, error = null) }
    }
    fun pin(value: String) {
        if (!state.value.loading && value.length <= 6 && value.all { it in '0'..'9' })
            state.update { it.copy(pin = value, error = null) }
    }
    fun toggle() { if (!state.value.loading) state.update { it.copy(visible = !it.visible) } }
    fun back() { if (!state.value.loading) actions.trySend(ResponderLoginEvent.Back) }

    fun authenticate() {
        val form = state.value
        if (form.loading) return
        val entered = form.id.trim().uppercase(java.util.Locale.ROOT)
        val digits = entered.removePrefix("BFP-")
        val id = if (digits.matches(Regex("[0-9]{1,4}"))) "BFP-${digits.padStart(4, '0')}" else entered
        if (!Regex("BFP-[a-zA-Z0-9]{4}", RegexOption.IGNORE_CASE).matches(id) || form.pin.length !in 4..6) {
            state.update { it.copy(error = "Enter your responder code and PIN. New admin accounts use a six-digit PIN.") }
            return
        }
        state.update { it.copy(id = id, loading = true, visible = false, error = null) }
        viewModelScope.launch {
            try {
                auth.authenticateResponder(id, form.pin)
                preferences.saveUserRole("responder")
                state.update { it.copy(pin = "") }
                actions.send(ResponderLoginEvent.Connected)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val reason = when {
                    e is FirebaseNetworkException || (e is FirebaseFirestoreException &&
                        e.code in listOf(FirebaseFirestoreException.Code.UNAVAILABLE, FirebaseFirestoreException.Code.DEADLINE_EXCEEDED)) ->
                        "Connect to the internet to verify your responder account."
                    e is FirebaseTooManyRequestsException -> "Too many attempts. Try again later."
                    e is SecurityException -> e.message ?: "Responder access could not be verified."
                    e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                        "Your PIN was accepted. Firestore denied access to your responder profile."
                    e is FirebaseAuthException && e.errorCode == "ERROR_USER_DISABLED" ->
                        "Your login is disabled. Contact your administrator."
                    e is FirebaseAuthException && e.errorCode in setOf("ERROR_INVALID_CREDENTIAL",
                        "ERROR_INVALID_LOGIN_CREDENTIALS", "ERROR_USER_NOT_FOUND", "ERROR_WRONG_PASSWORD") ->
                        "Login declined. Ask the admin to verify the Authentication account for $id and its issued PIN."
                    e is FirebaseAuthException -> "Firebase sign-in failed (${e.errorCode}). Share this code with your administrator."
                    else -> "Could not verify your account. Please try again."
                }
                state.update { it.copy(loading = false, error = reason) }
            }
        }
    }
}
