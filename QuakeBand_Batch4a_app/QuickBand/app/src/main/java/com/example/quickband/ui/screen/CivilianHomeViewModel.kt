package com.example.quickband.ui.screen

import android.content.Context
import android.net.*
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.quickband.data.auth.AuthRepository
import com.example.quickband.data.ble.BleRepository
import com.example.quickband.data.device.DeviceRepository
import com.example.quickband.data.incident.*
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject

internal sealed class HomeEvent {
    data object Report : HomeEvent()
    data object Link : HomeEvent()
    data object Dial : HomeEvent()
    data class Message(val text: String) : HomeEvent()
}

@HiltViewModel
internal class CivilianHomeViewModel @Inject constructor(
    private val auth: AuthRepository, private val repo: HomeRepository,
    private val saved: SavedStateHandle, @ApplicationContext context: Context,
    private val ble: BleRepository, private val devices: DeviceRepository,
) : ViewModel() {
    private val blank = CivilianHomeState(hasWatch = false, greeting = "Welcome!", monitoringStatus = "Loading…", watchId = "—",
        connection = "—", lastUpdate = "—", batteryPercent = null, watchStatus = "Loading…", reportNotice = null, showNoSignal = false)
    private val state = MutableStateFlow(blank)
    val uiState = state.asStateFlow()
    private val actions = Channel<HomeEvent>(Channel.BUFFERED)
    val events = actions.receiveAsFlow()
    private var data: HomeSnapshot? = null
    private var uid: String? = null
    private var reader: Job? = null
    private var offline = false

    // Live battery: while Home is on screen, this phone listens for its own watch's beacon.
    // The watch advertises every second in standby (firmware 2.2.1), with its battery in the packet.
    private var wantLive = false
    private var live: Job? = null
    private var liveError: String? = null
    private var liveBattery: Int? = null
    private var liveAt = 0L
    // v9: SpO2 from the same beacon, shown only while live (not saved anywhere).
    private var liveSpo2: Int? = null
    private var liveSpo2At = 0L
    private var liveHeart: Int? = null
    private var liveHeartAt = 0L
    private var savedBattery: Int? = null
    private var savedAt = 0L

    init {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        viewModelScope.launch {
            callbackFlow {
                fun publish() { trySend(manager.getNetworkCapabilities(manager.activeNetwork)
                    ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) != true) }
                val callback = object : ConnectivityManager.NetworkCallback() {
                    override fun onLost(network: Network) = publish()
                    override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = publish()
                }
                manager.registerDefaultNetworkCallback(callback)
                publish()
                awaitClose { manager.unregisterNetworkCallback(callback) }
            }.distinctUntilChanged().collect { offline = it; render(); if (!it && reader?.isCompleted == true) refresh() }
        }
        refresh()
    }

    private fun refresh() {
        if (reader?.isActive == true) return
        reader = viewModelScope.launch {
            try {
                if (auth.currentUser == null) auth.signInAnonymously().getOrThrow()
                auth.authStateFlow.map { it?.uid }.distinctUntilChanged().collectLatest { account ->
                    uid = account
                    data = null
                    state.value = blank
                    render()
                    checkNotNull(account) { "Sign in to load your civilian home." }
                    repo.observe(account).collect { data = it; render() }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                data = null
                val reason = e.reportingMessage()
                state.value = blank.copy(monitoringStatus = reason, watchStatus = "Details unavailable")
                render()
                message(reason)
            }
        }
    }

    /** Home is visible and Bluetooth is ready (route checks permissions, Bluetooth and Location). */
    fun startLive() {
        wantLive = true
        liveError = null
        launchLive()
    }

    /** Home left the screen: stop scanning to save the phone's battery. */
    fun stopLive() {
        wantLive = false
        live?.cancel()
        live = null
        render()
    }

    private fun launchLive() {
        if (!wantLive || liveError != null || live?.isActive == true || data?.watch == null) return
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val tick = launch { while (isActive) { delay(10_000); render() } }   // "live" becomes "as of" when the watch goes quiet
            try {
                ble.scanForBeacons().collect { r ->
                    val mine = data?.watch?.deviceId ?: return@collect
                    if (r.deviceId != mine) return@collect
                    r.batteryPercent?.let { liveBattery = it }
                    liveAt = r.timestamp
                    r.spo2?.let { liveSpo2 = it; liveSpo2At = r.timestamp }
                    r.heartRate?.let { liveHeart = it; liveHeartAt = r.timestamp }
                    // Save on a change, and at most every 5 minutes otherwise.
                    if (r.batteryPercent != savedBattery || r.timestamp - savedAt > 5 * 60_000L) {
                        savedBattery = r.batteryPercent
                        savedAt = r.timestamp
                        devices.reportBattery(mine, r.batteryPercent, r.timestamp)
                    }
                    render()
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { liveError = e.message ?: "Bluetooth scan stopped." }
            finally { tick.cancel() }
            render()
        }
        live = job
        job.start()
    }

    private fun render() {
        val s = data
        val watch = s?.watch
        if (watch != null) launchLive()
        val now = System.currentTimeMillis()
        val storedAt = watch?.lastSeen?.toDate()?.time ?: 0L
        val mineLive = liveBattery != null && liveAt >= storedAt
        val battery = if (mineLive) liveBattery else watch?.batteryPercent?.takeIf { it in 0..100 }
        val batteryAt = if (mineLive) liveAt else storedAt
        val isLive = mineLive && live?.isActive == true && now - liveAt < 30_000
        val spo2 = liveSpo2.takeIf { live?.isActive == true && now - liveSpo2At < 30_000 }
        val heart = liveHeart.takeIf { live?.isActive == true && now - liveHeartAt < 30_000 }
        val batteryNote = when {
            battery == null -> ""
            isLive -> "live"
            batteryAt > 0 -> "as of " + android.text.format.DateUtils.getRelativeTimeSpanString(batteryAt, now,
                android.text.format.DateUtils.MINUTE_IN_MILLIS).toString().replaceFirstChar { it.lowercase() }
            else -> ""
        }
        val liveHint = when {
            watch == null || isLive -> null
            live?.isActive == true -> "Looking for your watch. Keep it near this phone."
            else -> "Tap to see live battery (turns on Bluetooth)."
        }
        val tip = blank.safetyNotice.takeUnless { saved.get<Boolean>("tip:$uid") == true }
        if (s == null) { state.update { it.copy(safetyNotice = tip, showNoSignal = false) }; return }
        val period = when (java.time.LocalTime.now().hour) { in 0..11 -> "morning"; in 12..17 -> "afternoon"; else -> "evening" }
        val active = watch?.status.equals("active", true)
        val report = s.incident
        val reportKey = report?.let { "${it.id}:${it.status}:${it.pending}" }
        val notice = report?.takeUnless { saved.get<String>("report:$uid") == reportKey }?.let {
            HomeNotice(if (it.type == "Trapped") "Person trapped under debris" else it.type ?: "Incident report",
                listOfNotNull(if (it.pending) "Waiting to sync" else when (it.status) {
                    "DETECTED" -> "Received by BFP"
                    else -> it.status ?: "Status unavailable"
                }, it.time?.let { time -> DateFormat.getDateTimeInstance().format(Date(time)) }).joinToString(" · "))
        }
        val rows = s.reports.map(::reportRow)
        state.value = blank.copy(name = s.name.trim(), contact = s.contact, reports = rows, latest = rows.firstOrNull(),
            hasWatch = watch != null, greeting = "Good $period" + s.name.trim().substringBefore(' ').let { if (it.isBlank()) "!" else ", $it!" },
            monitoringStatus = when { !s.verified -> "Connect to verify your reporting profile."
                watch == null -> "Send an incident report from this phone."
                offline || s.cached -> "Showing last known watch status."
                active -> "Your watch is monitoring for impact."
                else -> "Watch status unavailable." },
            showNoSignal = offline, watchId = watch?.deviceId ?: "—",
            connection = if (s.cached && watch != null) "Last known" else watch?.status?.replaceFirstChar { it.uppercase() } ?: "—",
            lastUpdate = watch?.lastSeen?.toDate()?.let { DateFormat.getDateTimeInstance().format(it) } ?: "—",
            batteryPercent = battery, batteryNote = batteryNote, spo2Percent = spo2, heartRate = heart, liveHint = liveHint,
            watchStatus = if (active && !s.cached && !offline) "Watch is working" else watch?.status ?: "Watch unavailable",
            reportNotice = notice, safetyNotice = tip)
    }

    private fun reportRow(r: HomeIncident) = CivilianReportRow(
        id = r.id,
        title = listOf(when (r.type) { "Trapped" -> "Person trapped"; "Collapse" -> "Structural collapse"
            "Missing" -> "Missing person"; null, "" -> "Incident report"; else -> r.type },
            when (r.people) { "" -> null; "1" -> "1 person"; else -> "${r.people} people" }).filterNotNull().joinToString(" · "),
        place = r.place.ifBlank { "Location from phone GPS" },
        time = r.time?.let {
            val now = System.currentTimeMillis()
            if (now - it < android.text.format.DateUtils.MINUTE_IN_MILLIS) "Just now"
            else android.text.format.DateUtils.getRelativeTimeSpanString(it, now, android.text.format.DateUtils.MINUTE_IN_MILLIS).toString()
        } ?: "Waiting to sync",
        status = if (r.pending) "PENDING" else r.status ?: "DETECTED",
    )

    private fun message(text: String) { actions.trySend(HomeEvent.Message(text)) }
    fun profile() = message(data?.name?.takeIf { it.isNotBlank() } ?: auth.currentUser?.email ?: "Civilian profile details unavailable.")
    fun report() { if (data?.verified == true) actions.trySend(HomeEvent.Report) else unavailable() }
    fun watch() {
        val current = data
        if (current?.verified != true) unavailable()
        else if (current.watch != null) message("${current.watch.deviceId} · ${uiState.value.watchStatus}")
        else message("No watch is assigned to this account. You can still send incident reports.")
    }
    private fun unavailable() { message(state.value.monitoringStatus); refresh() }
    fun home() { if (data == null) refresh() }
    fun call() { actions.trySend(HomeEvent.Dial) }
    fun dismissTip() { saved["tip:$uid"] = true; render() }
    fun dismissReport() { data?.incident?.let { saved["report:$uid"] = "${it.id}:${it.status}:${it.pending}" }; render() }
}
