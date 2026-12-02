package com.example.quickband.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.quickband.R
import com.example.quickband.data.auth.AuthRepository
import com.example.quickband.data.incident.AssignmentRepository
import com.example.quickband.data.local.UserPreferences
import com.example.quickband.ui.theme.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

internal data class ResponderProfile(val name: String, val code: String, val role: String, val squad: String)
internal data class ProfileState(val profile: ResponderProfile? = null, val message: String = "Connect to verify your responder profile.", val failed: Boolean = false)

internal enum class LogoutState { Idle, Busy, Done, Failed }

@HiltViewModel
internal class ResponderProfileViewModel @Inject constructor(repository: AssignmentRepository,
    private val auth: AuthRepository, private val preferences: UserPreferences) : ViewModel() {
    private val logout = MutableStateFlow(LogoutState.Idle)
    val logoutState = logout.asStateFlow()

    fun logOut() {
        if (logout.value == LogoutState.Busy || logout.value == LogoutState.Done) return
        logout.value = LogoutState.Busy
        viewModelScope.launch {
            try {
                preferences.clearSessionRole()
                auth.signOut()
                logout.value = LogoutState.Done
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { logout.value = LogoutState.Failed }
        }
    }

    private val attempt = MutableStateFlow(0)
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<ProfileState> = attempt.flatMapLatest {
        repository.profile().map { doc ->
            if (doc == null) ProfileState() else {
                val name = listOfNotNull(doc.getString("first_name"), doc.getString("last_name"))
                    .map(String::trim).filter(String::isNotEmpty).joinToString(" ")
                ProfileState(ResponderProfile(name, doc.getString("responder_code").orEmpty(),
                    if (doc.getString("role") == "head_responder") "Head responder" else "Responder",
                    doc.getString("squad_id").orEmpty()))
            }
        }.onStart { emit(ProfileState()) }
            // Back on this tab: keep the loaded profile instead of flashing "Checking…" until the cached snapshot arrives.
            .filterNot { it.profile == null && !it.failed && state.value.profile != null }.catch {
            emit(ProfileState(message = "Couldn’t verify this responder profile. Check your connection and account access.", failed = true))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProfileState())
    fun retry() { attempt.update { it + 1 } }
}


/** Batch 4: responder Profile with Log out (mockup "Responder profile"). */
@Composable
internal fun ResponderProfileScreen(onIncidents: () -> Unit, onProximity: () -> Unit, onHistory: () -> Unit,
    onLoggedOut: () -> Unit, vm: ResponderProfileViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val logout by vm.logoutState.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(logout) { if (logout == LogoutState.Done) onLoggedOut() }
    val p = state.profile
    QbPage(top = { QbLogoBar() }, bottomNav = { ResponderNav(3, onIncidents, onProximity, onHistory, {}) }) {
        val name = p?.name?.ifBlank { null } ?: p?.code ?: "Responder"
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(60.dp).background(QbRedBg, CircleShape), contentAlignment = Alignment.Center) {
                Text(name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() },
                    color = QbRedText, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            }
            Column {
                Text(name, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(p?.role ?: "Checking\u2026", color = QbMuted, fontSize = 14.sp)
            }
        }
        if (p == null) QbCard {
            Text(state.message, color = QbMuted, fontSize = 15.sp)
            if (state.failed) QbButton("Retry", vm::retry, kind = QbButtonKind.Ghost)
        } else QbCard(padding = 14.dp, gap = 0.dp) {
            QbRow("Responder ID", p.code.ifBlank { "\u2014" }, painterResource(R.drawable.ic_responder_shield))
            QbRow("Team", if (p.squad.isBlank()) "No team" else "BFP Special Rescue Force", rememberVectorPainter(Icons.Filled.Person))
            QbRow("Squad ID", p.squad.ifBlank { "\u2014" }, painterResource(R.drawable.ic_responder_group), last = true)
        }
        QbPara("Your head responder manages your account and PIN.")
        Spacer(Modifier.height(8.dp))
        val busy = logout == LogoutState.Busy || logout == LogoutState.Done
        if (!confirm) QbButton("Log out", { confirm = true }, kind = QbButtonKind.Line,
            icon = rememberVectorPainter(Icons.AutoMirrored.Filled.ExitToApp))
        else {
            QbNote("Log out of this phone? You will stop seeing team incidents until you sign in again.")
            QbButton(if (busy) "Logging out\u2026" else "Yes, log out", vm::logOut, loading = busy)
            QbButton("Cancel", { confirm = false }, kind = QbButtonKind.Ghost, enabled = !busy)
        }
        if (logout == LogoutState.Failed) Text("Couldn\u2019t log out. Try again.", color = QbRedText, fontSize = 14.sp)
    }
}
