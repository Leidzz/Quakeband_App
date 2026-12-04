package com.example.quickband.ui.screen

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
internal fun ProximityRoute(selectedIncident: String?, device: String? = null, onProfile: () -> Unit, onHistory: () -> Unit, onActions: () -> Unit, onIncidents: () -> Unit, onSelect: (ResponseDetail) -> Unit,
    vm: ProximityViewModel = hiltViewModel()) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(selectedIncident, device) { vm.focus(selectedIncident, device) }
    val permissions = remember {
        if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }
    fun granted() = permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.permission(granted()) }

    // Before a scan starts: if Bluetooth or Location is off, show Android's own "turn on" popups
    // (one tap each) instead of sending the responder to Settings.
    fun bluetoothOn() = context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true
    fun locationOn() = context.getSystemService(LocationManager::class.java)?.let { LocationManagerCompat.isLocationEnabled(it) } == true
    var ensureRadios: () -> Unit = {}
    val bluetoothPopup = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (bluetoothOn()) ensureRadios()
        else Toast.makeText(context, "Bluetooth is needed to find QuakeBand watches.", Toast.LENGTH_LONG).show()
    }
    val locationPopup = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (locationOn()) ensureRadios()
        else Toast.makeText(context, "Location is needed for Bluetooth scanning on Android.", Toast.LENGTH_LONG).show()
    }
    ensureRadios = {
        when {
            !granted() -> request.launch(permissions)            // permissions first (existing flow)
            !bluetoothOn() -> bluetoothPopup.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            !locationOn() -> {
                val settings = LocationSettingsRequest.Builder()
                    .addLocationRequest(LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 10_000L).build())
                    .setAlwaysShow(true).build()
                LocationServices.getSettingsClient(context).checkLocationSettings(settings)
                    .addOnSuccessListener { if (state.paused) vm.toggle() }
                    .addOnFailureListener { e ->
                        if (e is ResolvableApiException) locationPopup.launch(IntentSenderRequest.Builder(e.resolution).build())
                        else context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))   // no Play services popup: open Settings
                    }
            }
            state.paused -> vm.toggle()                          // both on: start the scan
        }
    }
    val toggleScan: () -> Unit = { if (state.paused) ensureRadios() else vm.toggle() }
    DisposableEffect(vm, owner) {
        val observer = LifecycleEventObserver { _, _ ->
            vm.visible(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED), granted())
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); vm.visible(false, granted()) }
    }
    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                ProximityEvent.Permissions -> request.launch(permissions)
                ProximityEvent.Actions -> onActions()
                ProximityEvent.Incidents -> onIncidents()
                is ProximityEvent.Select -> onSelect(event.detail)
                is ProximityEvent.Message -> Toast.makeText(context, event.text, Toast.LENGTH_LONG).show()
            }
        }
    }
    ProximityScreen(state, toggleScan, vm::filter, vm::actions, vm::incidents, vm::select, onHistory, onProfile,
        focused = selectedIncident != null, focusedDevice = device?.takeIf { selectedIncident != null && it.startsWith("QB-") })
}
