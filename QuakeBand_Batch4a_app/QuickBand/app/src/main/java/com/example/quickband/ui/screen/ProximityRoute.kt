package com.example.quickband.ui.screen

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
    ProximityScreen(state, vm::toggle, vm::filter, vm::actions, vm::incidents, vm::select, onHistory, onProfile,
        focused = selectedIncident != null, focusedDevice = device?.takeIf { selectedIncident != null && it.startsWith("QB-") })
}
