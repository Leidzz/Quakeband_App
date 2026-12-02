package com.example.quickband.ui.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.quickband.data.auth.AuthRepository
import com.example.quickband.data.local.UserPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val devices: com.example.quickband.data.device.DeviceRepository,
    private val userPreferences: UserPreferences,
    private val reporterProfile: com.example.quickband.data.user.ReporterProfileRepository,
) : ViewModel() {

    sealed class LoginEvent {
        data object SignInWithEmailClicked : LoginEvent()
        data object CreateAccountClicked : LoginEvent()
        data object ForgotPasswordClicked : LoginEvent()
        data object TogglePasswordVisibility : LoginEvent()
        data object SignOut : LoginEvent()
        data object SignInSuccess : LoginEvent()
        data object NavigateToLinkWatch : LoginEvent()
    }

    data class LoginUiState(
        val identifier: String = "",
        val password: String = "",
        val isPasswordVisible: Boolean = false,
        val isLoading: Boolean = false,
        val errorMessage: String = "",
        val infoMessage: String = "",
    )

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    // SharedFlow so the single NavGraph collector always receives events.
    private val _events = MutableSharedFlow<LoginEvent>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events: SharedFlow<LoginEvent> = _events.asSharedFlow()

    fun onIdentifierChanged(value: String) {
        _uiState.update { it.copy(identifier = value, errorMessage = "") }
    }

    fun onPasswordChanged(value: String) {
        _uiState.update { it.copy(password = value, errorMessage = "") }
    }

    fun onTogglePasswordVisibility() {
        _uiState.update { it.copy(isPasswordVisible = !it.isPasswordVisible) }
    }

    /** Batch 2: civilian without a watch. Anonymous sign-in plus the optional name and number. */
    fun continueWithoutWatch(name: String, contact: String) {
        if (_uiState.value.isLoading) return
        _uiState.update { it.copy(isLoading = true, errorMessage = "", infoMessage = "") }
        viewModelScope.launch {
            reporterProfile.start(name, contact)
                .onSuccess {
                    userPreferences.saveUserRole("civilian")
                    userPreferences.saveLinkedDeviceId("")
                    userPreferences.setHasLinkedWatch(false)
                    _uiState.update { it.copy(isLoading = false) }
                    _events.tryEmit(LoginEvent.SignInSuccess)
                }
                .onFailure { e ->
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    val offline = e is com.google.firebase.FirebaseNetworkException ||
                        (e as? com.google.firebase.firestore.FirebaseFirestoreException)?.code ==
                        com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = if (offline)
                            "You need internet the first time. Connect, then try again. For immediate danger, call 911."
                        else e.message ?: "Could not continue. Try again.")
                    }
                }
        }
    }

    fun signInAnonymously() {
        if (_uiState.value.isLoading) return
        _uiState.update { it.copy(isLoading = true, errorMessage = "", infoMessage = "") }
        viewModelScope.launch {
            authRepository.signInAnonymously()
                .onSuccess {
                    userPreferences.saveUserRole("civilian")
                    userPreferences.saveLinkedDeviceId("")
                    _uiState.update { state -> state.copy(isLoading = false) }
                    _events.tryEmit(LoginEvent.SignInSuccess)
                }
                .onFailure { e ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = "Authentication failed: ${e.message ?: "Unknown error"}",
                        )
                    }
                }
        }
    }

    fun signInWithEmailAndPassword(email: String, password: String, watchOwner: Boolean) {
        val form = _uiState.value
        if (form.isLoading) return
        val error = when {
            !android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches() || password.isEmpty() -> "Enter your email address and password."
            else -> ""
        }
        _uiState.update { it.copy(isLoading = error.isEmpty(), errorMessage = error, infoMessage = "") }
        if (error.isNotEmpty()) return
        viewModelScope.launch {
            var signedInUid: String? = null
            try {
                val user = authRepository.signInWithEmail(email.trim(), password).getOrThrow()
                signedInUid = user.uid
                check(authRepository.serverRole(user.uid) != "responder") { "Use responder sign-in for this account." }
                if (watchOwner) {
                    check(devices.assignedDevices().isNotEmpty()) { "No watch is assigned to this account. Contact your administrator." }
                    userPreferences.beginWatchVerification(user.uid)
                } else {
                    check(devices.assignedDevices().isEmpty()) { "This account has a watch. Use watch owner sign-in." }
                    userPreferences.saveLinkedDeviceId("")
                    userPreferences.setHasLinkedWatch(false)
                }
                userPreferences.saveUserRole("civilian")
                _events.emit(if (watchOwner) LoginEvent.NavigateToLinkWatch else LoginEvent.SignInSuccess)
            } catch (e: Exception) {
                if (signedInUid != null && authRepository.currentUser?.uid == signedInUid) authRepository.signOut()
                if (e is kotlinx.coroutines.CancellationException) throw e
                _uiState.update { it.copy(errorMessage = e.message ?: "Sign-in failed. Check your connection and try again.") }
            } finally { _uiState.update { it.copy(isLoading = false) } }
        }
    }

    fun sendPasswordResetEmail(email: String) {
        viewModelScope.launch {
            val trimmedEmail = email.trim()
            if (trimmedEmail.isBlank()) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "Enter your email to reset your password.",
                    )
                }
                return@launch
            }
            _uiState.update { it.copy(isLoading = true, errorMessage = "", infoMessage = "") }
            authRepository.sendPasswordResetEmail(trimmedEmail)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            infoMessage = "Password reset email sent. Check your inbox.",
                        )
                    }
                }
                .onFailure { e ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = "Failed to send reset email: ${e.message ?: "Unknown error"}",
                        )
                    }
                }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            authRepository.signOut()
            userPreferences.clear()
            _events.tryEmit(LoginEvent.SignOut)
        }
    }
}
