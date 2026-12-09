package com.example.quickband.navigation

import com.example.quickband.ui.screen.CivilianStatusEvent
import com.example.quickband.ui.screen.CivilianStatusViewModel
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.*
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.quickband.ui.landing.LandingEvent
import com.example.quickband.ui.landing.LandingViewModel
import com.example.quickband.ui.login.ResponderLoginEvent
import com.example.quickband.ui.login.ResponderLoginViewModel
import com.example.quickband.ui.login.LoginViewModel
import com.example.quickband.ui.screen.WatchLinkingViewModel
import com.example.quickband.ui.screen.AssignedIncidentsViewModel
import com.example.quickband.ui.screen.AssignmentEvent
import com.example.quickband.ui.screen.SyncReceiptEvent
import com.example.quickband.ui.screen.HomeEvent
import com.example.quickband.ui.screen.CivilianHomeScreen
import com.example.quickband.ui.screen.CivilianAccessScreen
import com.example.quickband.ui.screen.ReportingRoute
import com.example.quickband.ui.screen.SubmittedScreen
import com.example.quickband.ui.screen.SubmittedReport
import com.example.quickband.ui.screen.ReporterDetailsScreen
import com.example.quickband.ui.screen.LinkWatchScreen
import com.example.quickband.ui.screen.LoginScreen
import com.example.quickband.ui.screen.LoginScreenState
import com.example.quickband.ui.screen.TryAgainScreen
import com.example.quickband.ui.screen.TryAgainScreenState
import com.example.quickband.ui.screen.WatchLinkedScreen
import com.example.quickband.ui.screen.WatchLinkedScreenState
import com.example.quickband.ui.screen.WelcomeScreen
import com.example.quickband.ui.screen.WelcomeScreenState

/**
 * Root navigation graph for QuakeBand.
 *
 * Each composable destination is responsible for obtaining its own ViewModel
 * via [hiltViewModel] — this keeps the graph thin and the NavGraph itself
 * stateless. Phase-by-phase the stubs below will be replaced with real
 * ViewModel wiring.
 */
@Composable
fun NavGraph(
    navController: NavHostController = rememberNavController(),
) {
    // Bottom-nav tabs keep their screen and ViewModel alive while hidden (saveState/restoreState),
    // so switching back is instant and does not reload Firestore. A deeper stack (an open incident)
    // is not kept, so a tab never comes back showing an old incident.
    val tabs = setOf(AppDestinations.PROXIMITY, AppDestinations.RESPONDER_HISTORY, AppDestinations.RESPONDER_PROFILE)
    fun responderTab(route: String) {
        val keep = navController.currentDestination?.route in tabs &&
            navController.previousBackStackEntry?.destination?.route == AppDestinations.RESPONDER_HOME
        navController.navigate(route) {
            popUpTo(AppDestinations.RESPONDER_HOME) { saveState = keep }
            launchSingleTop = true
            restoreState = true
        }
    }
    // Home is never restored: with saveState, Navigation also files Home under the saved tab,
    // so restoreState here would push the tab we just left back on top (the button looked dead).
    fun responderHome() {
        if (navController.currentDestination?.route == AppDestinations.RESPONDER_HOME) return
        val keep = navController.currentDestination?.route in tabs &&
            navController.previousBackStackEntry?.destination?.route == AppDestinations.RESPONDER_HOME
        navController.navigate(AppDestinations.RESPONDER_HOME) {
            popUpTo(AppDestinations.RESPONDER_HOME) { saveState = keep }
            launchSingleTop = true
        }
    }
    NavHost(
        navController = navController,
        startDestination = AppDestinations.LANDING,
        // Navigation's default is a 700 ms cross-fade that keeps both screens drawing; this felt like lag.
        enterTransition = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(120)) },
        exitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(90)) },
        popEnterTransition = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(120)) },
        popExitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(90)) },
    ) {

        // ── Landing ───────────────────────────────────────────────────────────
        composable(AppDestinations.LANDING) {
            val viewModel: LandingViewModel = hiltViewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            // Collect one-shot events and drive navigation
            LaunchedEffect(viewModel) {
                viewModel.events.collect { event ->
                    when (event) {
                        LandingEvent.NavigateToLinkWatch ->
                            navController.navigate(AppDestinations.LINK_WATCH)

                        LandingEvent.NavigateToResponderLogin ->
                            navController.navigate(AppDestinations.login("responder"))

                        LandingEvent.NavigateToCivilianHome ->
                            navController.navigate(AppDestinations.CIVILIAN_HOME) {
                                popUpTo(AppDestinations.LANDING) { inclusive = true }
                            }

                        LandingEvent.NavigateToResponderHome ->
                            navController.navigate(AppDestinations.RESPONDER_HOME) {
                                popUpTo(AppDestinations.LANDING) { inclusive = true }
                            }

                        LandingEvent.NavigateToCivilianAccess ->
                            navController.navigate(AppDestinations.CIVILIAN_ACCESS) { launchSingleTop = true }
                    }
                }
            }

            val context = androidx.compose.ui.platform.LocalContext.current
            WelcomeScreen(
                state = WelcomeScreenState(),
                onContinueAsCivilian = viewModel::onContinueAsCivilian,
                onResponderLogin = viewModel::onResponderLogin,
                onCall911 = { dial911(context) },
            )
        }

        composable(AppDestinations.CIVILIAN_ACCESS) {
            CivilianAccessScreen(
                onWatchOwner = { navController.navigate(AppDestinations.login("civilian")) { launchSingleTop = true } },
                onNoWatch = { navController.navigate(AppDestinations.REPORTER_DETAILS) { launchSingleTop = true } },
                onBack = { navController.popBackStack() },
            )
        }

        // ── Before you report (no watch, no account) ──────────────────────────
        composable(AppDestinations.REPORTER_DETAILS) {
            val viewModel: LoginViewModel = hiltViewModel()
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            androidx.activity.compose.BackHandler(enabled = state.isLoading) {}
            LaunchedEffect(viewModel) {
                viewModel.events.collect { event ->
                    if (event == LoginViewModel.LoginEvent.SignInSuccess) {
                        navController.navigate(AppDestinations.CIVILIAN_HOME) {
                            popUpTo(AppDestinations.LANDING) { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                }
            }
            ReporterDetailsScreen(
                onContinue = viewModel::continueWithoutWatch,
                onBack = { navController.popBackStack() },
                loading = state.isLoading,
                errorMessage = state.errorMessage,
            )
        }

        // ── Link Watch ────────────────────────────────────────────────────────
        composable(AppDestinations.LINK_WATCH) {
            val viewModel: WatchLinkingViewModel = hiltViewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            val context = androidx.compose.ui.platform.LocalContext.current
            androidx.activity.compose.BackHandler(enabled = uiState.busy) {}
            LaunchedEffect(viewModel) {
                viewModel.events.collect { event ->
                    when (event) {
                        is WatchLinkingViewModel.WatchLinkingEvent.Message ->
                            android.widget.Toast.makeText(context, event.text, android.widget.Toast.LENGTH_LONG).show()
                        is WatchLinkingViewModel.WatchLinkingEvent.Linked -> {
                            navController.navigate(AppDestinations.watchLinked(android.net.Uri.encode(event.id), event.battery)) {
                                popUpTo(AppDestinations.LINK_WATCH) { inclusive = true }
                            }
                        }
                        is WatchLinkingViewModel.WatchLinkingEvent.Failed -> {
                            android.widget.Toast.makeText(context, event.text, android.widget.Toast.LENGTH_LONG).show()
                            navController.navigate(AppDestinations.TRY_AGAIN) {
                                popUpTo(AppDestinations.LINK_WATCH) { inclusive = true }
                            }
                        }

                    }
                }
            }

            LinkWatchScreen(
                state = uiState,
                onWatchCodeChange = { code ->
                    viewModel.onCodeChanged(code)
                },
                onLinkMyWatch = { viewModel.onLinkMyWatch() },
            )
        }

        // ── Try Again ─────────────────────────────────────────────────────────
        composable(AppDestinations.TRY_AGAIN) {
            TryAgainScreen(
                state = TryAgainScreenState(),
                onTryAgain = {
                    navController.navigate(AppDestinations.LINK_WATCH) {
                        popUpTo(AppDestinations.TRY_AGAIN) { inclusive = true }
                    }
                },

            )
        }

        // ── Watch Linked ──────────────────────────────────────────────────────
        // Phase 3 will pass real deviceId + batteryPercent as nav args
        composable(
            route = AppDestinations.WATCH_LINKED,
            arguments = listOf(
                navArgument("deviceId") { type = NavType.StringType },
                navArgument("batteryPercent") { type = NavType.IntType },
            ),
        ) { backStack ->
            val deviceId = backStack.arguments?.getString("deviceId") ?: "QB-0000"
            val battery = backStack.arguments?.getInt("batteryPercent") ?: 0
            val remaining = androidx.compose.runtime.remember(backStack) { androidx.compose.runtime.mutableIntStateOf(2) }
            LaunchedEffect(backStack) {
                while (remaining.intValue > 0) {
                    kotlinx.coroutines.delay(1000)
                    remaining.intValue--
                }
                navController.navigate(AppDestinations.CIVILIAN_HOME) {
                    popUpTo(AppDestinations.LANDING) { inclusive = true }
                }
            }
            WatchLinkedScreen(
                state = WatchLinkedScreenState(
                    deviceId = deviceId,
                    batteryPercent = battery,
                    countdownSeconds = remaining.intValue,
                    progressFraction = (2 - remaining.intValue) / 2f,
                ),
            )
        }

        // ── Login / Sign-up ───────────────────────────────────────────────────
        composable(
            route = AppDestinations.LOGIN,
            arguments = listOf(
                navArgument("mode") { type = NavType.StringType },
            ),
        ) { backStack ->
            if (backStack.arguments?.getString("mode") == "responder") {
                val vm: ResponderLoginViewModel = hiltViewModel()
                val form by vm.uiState.collectAsStateWithLifecycle()
                val context = androidx.compose.ui.platform.LocalContext.current
                androidx.activity.compose.BackHandler(enabled = form.loading) {}
                LaunchedEffect(vm) {
                    vm.events.collect { event ->
                        when (event) {
                            ResponderLoginEvent.Back -> navController.popBackStack()
                            ResponderLoginEvent.Connected -> navController.navigate(AppDestinations.RESPONDER_HOME) {
                                popUpTo(AppDestinations.LANDING) { inclusive = true }
                                launchSingleTop = true
                            }
                            is ResponderLoginEvent.Message -> android.widget.Toast.makeText(context, event.text, android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                }
                com.example.quickband.ui.screen.ResponderLoginScreen(form.id, form.pin, form.visible,
                    vm::id, vm::pin, vm::toggle, vm::authenticate, vm::back, form.loading, form.error)
                return@composable
            }
            val viewModel: LoginViewModel = hiltViewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            // Handle navigation events from the ViewModel
            LaunchedEffect(viewModel) {
                viewModel.events.collect { event ->
                    when (event) {
                        LoginViewModel.LoginEvent.TogglePasswordVisibility -> {
                            // Handled via UI state below
                        }
                        LoginViewModel.LoginEvent.CreateAccountClicked -> {
                            // TODO: handle create account navigation
                        }
                        LoginViewModel.LoginEvent.SignInWithEmailClicked -> {
                            // TODO: handle sign in with email navigation
                        }
                        LoginViewModel.LoginEvent.ForgotPasswordClicked -> {
                            // TODO: handle forgot password
                        }
                        LoginViewModel.LoginEvent.SignOut -> {
                            navController.navigate(AppDestinations.LANDING) {
                                popUpTo(AppDestinations.LANDING) { inclusive = true }
                            }
                        }
                        LoginViewModel.LoginEvent.SignInSuccess -> {
                            navController.navigate(AppDestinations.CIVILIAN_HOME) {
                                popUpTo(AppDestinations.LANDING) { inclusive = true }
                            }
                        }
                        LoginViewModel.LoginEvent.NavigateToLinkWatch -> {
                            navController.navigate(AppDestinations.LINK_WATCH)
                        }
                    }
                }
            }

            // Navigate based on uiState changes
            LaunchedEffect(uiState) {
                when {
                    uiState.isLoading -> {
                        // Keep current screen, show loading in UI
                    }
                    uiState.errorMessage.isNotEmpty() -> {
                        // TODO: Show error snackbar
                    }
                }
            }

            val systemBack = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            val watchOwner = backStack.arguments?.getString("mode") != "reporter"
            LoginScreen(
                onBack = { systemBack?.onBackPressed() },
                state = LoginScreenState(
                    identifier = uiState.identifier,
                    password = uiState.password,
                    isPasswordVisible = uiState.isPasswordVisible,
                    isLoading = uiState.isLoading,
                    errorMessage = uiState.errorMessage,
                    infoMessage = uiState.infoMessage,
                ),
                onIdentifierChange = viewModel::onIdentifierChanged,
                onPasswordChange = viewModel::onPasswordChanged,
                onTogglePasswordVisibility = viewModel::onTogglePasswordVisibility,
                watchOwner = watchOwner,
                onSignIn = { viewModel.signInWithEmailAndPassword(uiState.identifier, uiState.password, watchOwner) },
                onForgotPassword = { viewModel.sendPasswordResetEmail(uiState.identifier) },
                onAllowPermission = { permissionIndex -> /* Phase 4 */ },
                onCall = { /* Phase 6 */ },
            )
        }

        // ── Civilian Home ─────────────────────────────────────────────────────
        composable(AppDestinations.CIVILIAN_HOME) { homeEntry ->
            val vm: com.example.quickband.ui.screen.CivilianHomeViewModel = hiltViewModel()
            val state by vm.uiState.collectAsStateWithLifecycle()
            val context = androidx.compose.ui.platform.LocalContext.current
            // Live watch battery: scan only while Home is on screen, and only if Bluetooth is already allowed and on.
            val radios = com.example.quickband.ui.screen.rememberWatchRadios(onReady = vm::startLive)
            val homeOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
            androidx.compose.runtime.DisposableEffect(homeOwner, vm) {
                val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                    if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME && radios.ready()) vm.startLive()
                    if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) vm.stopLive()
                }
                homeOwner.lifecycle.addObserver(observer)
                onDispose { homeOwner.lifecycle.removeObserver(observer); vm.stopLive() }
            }
            LaunchedEffect(vm) {
                vm.events.collect { event ->
                    when (event) {
                        HomeEvent.Report -> navController.navigate(AppDestinations.REPORTING) { launchSingleTop = true }
                        HomeEvent.Link -> navController.navigate(AppDestinations.LINK_WATCH) { launchSingleTop = true }
                        is HomeEvent.Message -> android.widget.Toast.makeText(context, event.text, android.widget.Toast.LENGTH_LONG).show()
                        HomeEvent.Dial -> try {
                            context.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:911")))
                        } catch (_: android.content.ActivityNotFoundException) {
                            android.widget.Toast.makeText(context, "No phone app is available.", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            CivilianHomeScreen(state = state, onProfile = { navController.navigate(AppDestinations.CIVILIAN_PROFILE) { launchSingleTop = true } },
                onReportIncident = vm::report,
                onDismissReport = vm::dismissReport, onDismissSafetyTip = vm::dismissTip, onCall911 = vm::call,
                onHome = vm::home, onReports = { navController.navigate(AppDestinations.REPORT_HISTORY) { launchSingleTop = true } },
                onMyWatch = { if (state.hasWatch && state.liveHint != null) radios.ensure() else vm.watch() },
                onOpenReport = { id -> openReport(navController, homeEntry, id) })
        }

        // ── My reports (Batch 3) ──────────────────────────────────────────────
        composable(AppDestinations.REPORT_HISTORY) { entry ->
            val home = androidx.compose.runtime.remember(entry) { navController.getBackStackEntry(AppDestinations.CIVILIAN_HOME) }
            val vm: com.example.quickband.ui.screen.CivilianHomeViewModel = hiltViewModel(home)
            val state by vm.uiState.collectAsStateWithLifecycle()
            com.example.quickband.ui.screen.ReportHistoryScreen(state,
                onOpenReport = { id -> openReport(navController, home, id) },
                onHome = { navController.popBackStack(AppDestinations.CIVILIAN_HOME, false) },
                onProfile = { navController.navigate(AppDestinations.CIVILIAN_PROFILE) {
                    popUpTo(AppDestinations.CIVILIAN_HOME); launchSingleTop = true } })
        }

        // ── Civilian profile with Log out (Batch 3) ───────────────────────────
        composable(AppDestinations.CIVILIAN_PROFILE) { entry ->
            val home = androidx.compose.runtime.remember(entry) { navController.getBackStackEntry(AppDestinations.CIVILIAN_HOME) }
            val vm: com.example.quickband.ui.screen.CivilianHomeViewModel = hiltViewModel(home)
            val state by vm.uiState.collectAsStateWithLifecycle()
            val login: LoginViewModel = hiltViewModel()
            LaunchedEffect(login) {
                login.events.collect { event ->
                    if (event == LoginViewModel.LoginEvent.SignOut) navController.navigate(AppDestinations.LANDING) {
                        popUpTo(navController.graph.id) { inclusive = true }
                    }
                }
            }
            com.example.quickband.ui.screen.CivilianProfileScreen(state, onLogout = login::signOut,
                onHome = { navController.popBackStack(AppDestinations.CIVILIAN_HOME, false) },
                onReports = { navController.navigate(AppDestinations.REPORT_HISTORY) {
                    popUpTo(AppDestinations.CIVILIAN_HOME); launchSingleTop = true } })
        }

        composable(AppDestinations.REPORTING) { entry ->
            val home = androidx.compose.runtime.remember(entry) {
                navController.getBackStackEntry(AppDestinations.CIVILIAN_HOME)
            }
            ReportingRoute(
                viewModel = hiltViewModel(home),
                onHome = { navController.popBackStack(AppDestinations.CIVILIAN_HOME, false) },
                onSubmitted = { report ->
                    home.savedStateHandle["receipt"] = androidx.core.os.bundleOf(
                        "id" to report.referenceNumber, "time" to report.sentAt, "date" to report.timestamp,
                        "incident" to report.incident, "location" to report.location,
                    )
                    navController.navigate(AppDestinations.SUBMITTED) { launchSingleTop = true }
                },
                onReports = { navController.navigate(AppDestinations.REPORT_HISTORY) {
                    popUpTo(AppDestinations.CIVILIAN_HOME); launchSingleTop = true } },
            )
        }

        composable(AppDestinations.SUBMITTED) { entry ->
            val home = androidx.compose.runtime.remember(entry) {
                navController.getBackStackEntry(AppDestinations.CIVILIAN_HOME)
            }
            val receipt = home.savedStateHandle.get<android.os.Bundle>("receipt")
            if (receipt == null) {
                LaunchedEffect(entry) { navController.popBackStack(AppDestinations.CIVILIAN_HOME, false) }
                return@composable
            }
            val vm: com.example.quickband.ui.screen.ReportingViewModel = hiltViewModel(home)
            val state by vm.uiState.collectAsStateWithLifecycle()
            val context = androidx.compose.ui.platform.LocalContext.current
            fun message(text: String) = android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()
            SubmittedScreen(
                report = SubmittedReport(receipt.getString("id").orEmpty(), receipt.getString("time").orEmpty(),
                    receipt.getString("date").orEmpty(), receipt.getString("incident").orEmpty(), receipt.getString("location").orEmpty()),
                onHome = { navController.popBackStack(AppDestinations.CIVILIAN_HOME, false) },
                onReports = { navController.popBackStack(AppDestinations.REPORTING, false) },
                onProfile = { message(state.resident) },
                hasWatch = state.watchId.isNotBlank(),
                onMyWatch = { message(state.watchId.ifBlank { "No linked watch available." }) },
                onTrackReport = { navController.navigate(AppDestinations.CIVILIAN_STATUS) { launchSingleTop = true } },
            )
        }
        composable(AppDestinations.CIVILIAN_STATUS) { entry ->
            val home = androidx.compose.runtime.remember(entry) { navController.getBackStackEntry(AppDestinations.CIVILIAN_HOME) }
            val id = home.savedStateHandle.get<android.os.Bundle>("receipt")?.getString("id")
            val vm: CivilianStatusViewModel = hiltViewModel()
            val state by vm.uiState.collectAsStateWithLifecycle()
            val context = androidx.compose.ui.platform.LocalContext.current
            LaunchedEffect(vm, id) { vm.open(id) }
            LaunchedEffect(vm) {
                fun message(text: String) = android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show()
                vm.events.collect { event ->
                    when (event) {
                        CivilianStatusEvent.Home -> navController.popBackStack(AppDestinations.CIVILIAN_HOME, false)
                        CivilianStatusEvent.Reports -> navController.popBackStack(AppDestinations.REPORTING, false)
                        CivilianStatusEvent.Dial -> try {
                            context.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:911")))
                        } catch (_: android.content.ActivityNotFoundException) { message("No phone app is available.") }
                        is CivilianStatusEvent.Message -> message(event.text)
                    }
                }
            }
            com.example.quickband.ui.screen.CivilianStatusScreen(state, onBack = { navController.popBackStack() }, onCall = vm::call)
        }

        // ── Responder Home ────────────────────────────────────────────────────
        // ── Team incidents: the responder's landing tab (Batch 4 replaces the old Responder home) ──
        composable(AppDestinations.RESPONDER_HOME) { entry ->
            val vm: AssignedIncidentsViewModel = hiltViewModel()
            val state by vm.uiState.collectAsStateWithLifecycle()
            val context = androidx.compose.ui.platform.LocalContext.current
            // v8: ask once (Android 13+) so team assignment notifications can show.
            val notifyPermission = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
            LaunchedEffect(Unit) {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
                    context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    notifyPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
            LaunchedEffect(vm) {
                vm.events.collect { event ->
                    when (event) {
                        AssignmentEvent.Back -> navController.popBackStack()
                        is AssignmentEvent.Message -> android.widget.Toast.makeText(context, event.text, android.widget.Toast.LENGTH_LONG).show()
                        is AssignmentEvent.Select -> {
                            entry.savedStateHandle["responseDetail"] = event.detail
                            navController.navigate(AppDestinations.INCIDENT_RESPONSE) { launchSingleTop = true }
                        }
                    }
                }
            }
            com.example.quickband.ui.screen.AssignedIncidentsScreen(state, vm::filter, vm::incidents, vm::back,
                vm::select, { responderTab(AppDestinations.PROXIMITY) }, { responderTab(AppDestinations.RESPONDER_HISTORY) },
                { responderTab(AppDestinations.RESPONDER_PROFILE) }, onViewSync = vm::viewSync, onDismissSync = vm::dismissSync)
        }
        composable(AppDestinations.RESPONDER_PROFILE) {
            com.example.quickband.ui.screen.ResponderProfileScreen(
                onLoggedOut = {
                    navController.navigate(AppDestinations.LANDING) {
                        popUpTo(navController.graph.id) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onIncidents = { responderHome() },
                onProximity = { responderTab(AppDestinations.PROXIMITY) },
                onHistory = { responderTab(AppDestinations.RESPONDER_HISTORY) })
        }
        composable(AppDestinations.RESPONDER_HISTORY) { entry ->
            com.example.quickband.ui.screen.IncidentHistoryScreen(
                profile = { responderTab(AppDestinations.RESPONDER_PROFILE) },
                onIncidents = { responderHome() },
                onProximity = { responderTab(AppDestinations.PROXIMITY) },
                onSelect = { detail ->
                    entry.savedStateHandle["responseDetail"] = detail
                    navController.navigate(AppDestinations.INCIDENT_RESPONSE) { launchSingleTop = true }
                })
        }
        composable(AppDestinations.PROXIMITY) { entry ->
            val parent = androidx.compose.runtime.remember(entry) { navController.previousBackStackEntry }
            val tracking = parent?.takeIf { it.destination.route == AppDestinations.INCIDENT_RESPONSE }
            val target = tracking?.savedStateHandle?.get<com.example.quickband.ui.screen.ResponseDetail>("radarTarget")
            com.example.quickband.ui.screen.ProximityRoute(
                onProfile = { responderTab(AppDestinations.RESPONDER_PROFILE) },
                onHistory = { responderTab(AppDestinations.RESPONDER_HISTORY) },
                selectedIncident = target?.incidentId, device = target?.beacon,
                onSelect = { detail ->
                    if (tracking != null) {
                        if (detail.incidentId == target?.incidentId && detail.beacon == target.beacon) {
                            tracking.savedStateHandle["selection"] = target.copy(signal = detail.signal, strength = detail.strength)
                            navController.popBackStack()
                        }
                    } else {
                        entry.savedStateHandle["responseDetail"] = detail
                        navController.navigate(AppDestinations.INCIDENT_RESPONSE) { launchSingleTop = true }
                    }
                },
                onActions = { if (tracking != null) navController.popBackStack() else responderHome() },
                onIncidents = { if (tracking != null) navController.popBackStack(AppDestinations.RESPONDER_HOME, false) else responderHome() },
            )
        }
        composable(AppDestinations.INCIDENT_RESPONSE) { entry ->
            val initial = androidx.compose.runtime.remember(entry) {
                navController.previousBackStackEntry?.savedStateHandle?.get<com.example.quickband.ui.screen.ResponseDetail>("responseDetail")
            }
            val detail by entry.savedStateHandle.getStateFlow("selection", initial).collectAsStateWithLifecycle()
            val vm: com.example.quickband.ui.screen.IncidentResponseViewModel = hiltViewModel()
            val state by vm.uiState.collectAsStateWithLifecycle()
            val context = androidx.compose.ui.platform.LocalContext.current
            LaunchedEffect(detail) { vm.open(detail) }
            LaunchedEffect(vm) {
                vm.events.collect { event ->
                    when (event) {
                        is com.example.quickband.ui.screen.ResponseEvent.Updated -> {
                            entry.savedStateHandle["statusReceipt"] = event.receipt
                            navController.navigate(AppDestinations.STATUS_SUBMITTED) { launchSingleTop = true }
                        }
                        com.example.quickband.ui.screen.ResponseEvent.Back -> navController.popBackStack()
                        is com.example.quickband.ui.screen.ResponseEvent.Message ->
                            android.widget.Toast.makeText(context, event.text, android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            }
            val pending = state.target
            val offline = state.offlineReceipt
            if (offline != null) {
                androidx.activity.compose.BackHandler(onBack = vm::closeReview)
                com.example.quickband.ui.screen.SavedOfflineScreen(offline, vm::closeReview,
                    onAssignments = {
                        navController.popBackStack(AppDestinations.RESPONDER_HOME, false)
                    }, onProfile = vm::profile)
            } else if (pending != null) {
                androidx.activity.compose.BackHandler(onBack = vm::closeReview)
                com.example.quickband.ui.screen.ManualStatusScreen(state.detail, pending,
                    state.canConfirm,
                    onUpdate = vm::confirm, onBack = vm::closeReview, onProfile = vm::profile,
                    message = state.manualMessage, submitting = state.submitting,
                    photo = state.photo, preparingPhoto = state.preparingPhoto, onPhoto = { vm.attach(it, null) }, onRemovePhoto = vm::removePhoto)
            } else {
                com.example.quickband.ui.screen.IncidentResponseScreen(state.detail, vm::back, vm::profile,
                    if (state.canAdvance) vm::review else null, onFind = {
                        entry.savedStateHandle["radarTarget"] = state.detail
                        navController.navigate(AppDestinations.PROXIMITY) { launchSingleTop = true }
                    }, onClaim = vm::claim, claiming = state.claiming, photos = state.reporterPhotos, photoTimes = state.reporterPhotoTimes,
                    onFalseAlarm = vm::falseAlarm, closing = state.closing)
            }
        }
        composable(AppDestinations.STATUS_SUBMITTED) { entry ->
            val source = androidx.compose.runtime.remember(entry) { navController.getBackStackEntry(AppDestinations.INCIDENT_RESPONSE) }
            val receipt = source.savedStateHandle.get<com.example.quickband.ui.screen.StatusReceipt>("statusReceipt")
            val vm: com.example.quickband.ui.screen.StatusSyncedViewModel = hiltViewModel()
            val state by vm.uiState.collectAsStateWithLifecycle()
            val context = androidx.compose.ui.platform.LocalContext.current
            LaunchedEffect(receipt) { vm.open(receipt) }
            LaunchedEffect(vm) {
                vm.events.collect { event ->
                    when (event) {
                        SyncReceiptEvent.Incident -> navController.popBackStack(AppDestinations.INCIDENT_RESPONSE, false)
                        SyncReceiptEvent.Assignments -> navController.popBackStack(AppDestinations.RESPONDER_HOME, false)
                        is SyncReceiptEvent.Message -> android.widget.Toast.makeText(context, event.text, android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            }
            androidx.activity.compose.BackHandler(enabled = state.receipt != null && !state.details, onBack = vm::incident)
            androidx.activity.compose.BackHandler(enabled = state.details) { vm.details(false) }
            val verified = state.receipt
            if (verified == null) {
                androidx.compose.material3.Text(state.message)
            } else if (state.details) {
                com.example.quickband.ui.screen.StatusSyncedScreen(verified, vm::incident, vm::assignments, vm::profile)
            } else {
                com.example.quickband.ui.screen.StatusSubmittedScreen(verified, vm::incident, vm::assignments, vm::profile,
                    onSyncDetails = { vm.details(true) })
            }
        }
    }
}

/** Opens the phone dialer with 911 filled in (the user still presses Call). */
private fun dial911(context: android.content.Context) {
    try {
        context.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:911")))
    } catch (_: android.content.ActivityNotFoundException) {
        android.widget.Toast.makeText(context, "No phone app is available.", android.widget.Toast.LENGTH_SHORT).show()
    }
}

/** Opens Report status for one report. The status route reads the id from Home's saved state. */
private fun openReport(navController: NavHostController, home: androidx.navigation.NavBackStackEntry, id: String) {
    home.savedStateHandle["receipt"] = androidx.core.os.bundleOf("id" to id)
    navController.navigate(AppDestinations.CIVILIAN_STATUS) { launchSingleTop = true }
}
