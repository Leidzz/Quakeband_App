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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority

/** Bluetooth scan readiness for a watch owner: [ready] checks, [ensure] asks (permission, then Android's own popups). */
internal class WatchRadios(val ready: () -> Boolean, val ensure: () -> Unit)

/**
 * Same flow as the responder's Scan button (ProximityRoute): permissions first, then the one-tap
 * "Turn on Bluetooth?" and "Turn on location?" popups. Calls [onReady] once everything is on.
 * Nothing is asked until the owner taps; [ready] is used to start silently when it is already allowed.
 */
@Composable
internal fun rememberWatchRadios(onReady: () -> Unit): WatchRadios {
    val context = LocalContext.current
    val ready by rememberUpdatedState(onReady)
    val permissions = remember {
        if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }
    fun granted() = permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    fun bluetoothOn() = context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true
    fun locationOn() = context.getSystemService(LocationManager::class.java)?.let { LocationManagerCompat.isLocationEnabled(it) } == true

    var ensure: () -> Unit = {}
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (granted()) ensure()
        else Toast.makeText(context, "Nearby devices permission is needed to read your watch's battery.", Toast.LENGTH_LONG).show()
    }
    val bluetoothPopup = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (bluetoothOn()) ensure()
        else Toast.makeText(context, "Bluetooth is needed to read your watch's battery.", Toast.LENGTH_LONG).show()
    }
    val locationPopup = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (locationOn()) ensure()
        else Toast.makeText(context, "Location is needed for Bluetooth scanning on Android.", Toast.LENGTH_LONG).show()
    }
    ensure = {
        when {
            !granted() -> request.launch(permissions)
            !bluetoothOn() -> bluetoothPopup.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            !locationOn() -> {
                val settings = LocationSettingsRequest.Builder()
                    .addLocationRequest(LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 10_000L).build())
                    .setAlwaysShow(true).build()
                LocationServices.getSettingsClient(context).checkLocationSettings(settings)
                    .addOnSuccessListener { ready() }
                    .addOnFailureListener { e ->
                        if (e is ResolvableApiException) locationPopup.launch(IntentSenderRequest.Builder(e.resolution).build())
                        else context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                    }
            }
            else -> ready()
        }
    }
    val current = ensure
    return WatchRadios(ready = { granted() && bluetoothOn() && locationOn() }, ensure = { current() })
}
