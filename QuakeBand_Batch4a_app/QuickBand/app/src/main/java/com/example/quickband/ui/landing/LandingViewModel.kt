package com.example.quickband.ui.landing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.quickband.data.auth.AuthRepository
import com.example.quickband.data.local.UserPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

// ── One-time navigation events ────────────────────────────────────────────────

/** Events emitted once and consumed by the NavGraph to drive navigation. */
sealed class LandingEvent {
    /** Choose between a civilian account and anonymous access. */
    data object NavigateToCivilianAccess : LandingEvent()
    /** Civilian tapped "Continue" — begin anonymous auth then go to Link Watch. */
    data object NavigateToLinkWatch : LandingEvent()
    /** Responder tapped "Responder Login" — go to Login screen in responder mode. */
    data object NavigateToResponderLogin : LandingEvent()
    /** Returning civilian already authenticated — skip Landing, go to Civilian Home. */
    data object NavigateToCivilianHome : LandingEvent()
    /** Returning responder already authenticated — skip Landing, go to Responder Home. */
    data object NavigateToResponderHome : LandingEvent()
}

// ── UI state ──────────────────────────────────────────────────────────────────

/**
 * Immutable snapshot of everything [LandingScreen] needs to render.
 *
 * [isCheckingAuth] is `true` only during the brief startup check so the UI
 * can show a splash/loading indicator rather than the landing buttons.
 */
data class LandingUiState(
    val isCheckingAuth: Boolean = true,
    val errorMessage: String = "",
)

// ── ViewModel ─────────────────────────────────────────────────────────────────

/**
 * ViewModel for the Landing (Welcome) screen.
 *
 * On creation it checks whether a returning user is already authenticated and,
 * if so, routes them directly to their home screen — bypassing Landing entirely.
 * Fresh users see the landing buttons and their taps are forwarded as [LandingEvent]s.
 */
@HiltViewModel
class LandingViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val userPreferences: UserPreferences,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LandingUiState())
    val uiState: StateFlow<LandingUiState> = _uiState.asStateFlow()

    // Channel used for one-shot navigation events; consumed exactly once in the NavGraph.
    private val _events = Channel<LandingEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    init {
        checkReturningUser()
    }

    /**
     * Checks if a user session already exists and emits the appropriate
     * [LandingEvent] to skip Landing. No-ops for fresh installs.
     */
    private fun checkReturningUser() {
        viewModelScope.launch {
            val currentUser = authRepository.currentUser
            if (currentUser != null) {
                val domain = currentUser.email?.substringAfterLast('@')
                val responderLogin = domain in setOf("quakeband.local", "responders.quakeband.invalid")
                val role = try {
                    authRepository.serverRole(currentUser.uid)
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: SecurityException) {
                    // The server answered and the account is not allowed (inactive): sign out.
                    authRepository.signOut(); userPreferences.saveUserRole("")
                    _uiState.update { it.copy(isCheckingAuth = false, errorMessage = e.message ?: "") }
                    return@launch
                }
                catch (_: Exception) {
                    // Offline: a responder who signed in on this phone before keeps their session.
                    // Firestore rules still check every write on the server when the phone reconnects.
                    if (responderLogin && userPreferences.userRole.first() == "responder") {
                        _events.send(LandingEvent.NavigateToResponderHome)
                        _uiState.update { it.copy(isCheckingAuth = false) }
                        return@launch
                    }
                    if (responderLogin) {
                        _events.send(LandingEvent.NavigateToResponderLogin)
                        _uiState.update { it.copy(isCheckingAuth = false) }
                        return@launch
                    }
                    null
                }
                when (role) {
                    "responder" -> { userPreferences.saveUserRole("responder"); _events.send(LandingEvent.NavigateToResponderHome) }
                    "head" -> {
                        authRepository.signOut(); userPreferences.saveUserRole("")
                        _uiState.update { it.copy(errorMessage = "Head responder and admin accounts use the web dashboard.") }
                    }
                    else -> if (responderLogin) {
                        _events.send(LandingEvent.NavigateToResponderLogin)
                    } else _events.send(if (userPreferences.needsWatchVerification(currentUser.uid))
                        LandingEvent.NavigateToLinkWatch else LandingEvent.NavigateToCivilianHome)
                }
            }
            // Regardless of outcome, hide the auth-check loading state
            _uiState.update { it.copy(isCheckingAuth = false) }
        }
    }

    /** Called when the user taps "Continue as Civilian". */
    fun onContinueAsCivilian() {
        viewModelScope.launch {
            _events.send(LandingEvent.NavigateToCivilianAccess)
        }
    }

    /** Called when the user taps "Responder Login". */
    fun onResponderLogin() {
        viewModelScope.launch {
            _events.send(LandingEvent.NavigateToResponderLogin)
        }
    }
}
