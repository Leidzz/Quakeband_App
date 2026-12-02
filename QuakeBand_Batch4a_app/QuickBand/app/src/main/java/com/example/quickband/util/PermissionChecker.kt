package com.example.quickband.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Utility that checks the current runtime permission state.
 *
 * Does **not** request permissions — that must happen from an Activity via
 * `rememberLauncherForActivityResult`. This class only inspects what is
 * already granted so ViewModels can reflect the correct state.
 */
@Singleton
class PermissionChecker @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    // ── Bluetooth / Nearby devices ────────────────────────────────────────────

    /**
     * Returns `true` when all BLE-related runtime permissions are granted.
     *
     * - API 31+: `BLUETOOTH_SCAN` + `BLUETOOTH_CONNECT`
     * - API 28–30: legacy `BLUETOOTH` and `BLUETOOTH_ADMIN` are normal
     *   permissions (auto-granted). BLE scanning on these APIs requires
     *   `ACCESS_FINE_LOCATION`, which is treated as a separate permission row.
     */
    fun isBluetoothGranted(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            check(Manifest.permission.BLUETOOTH_SCAN) &&
                check(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            true // normal permissions, auto-granted at install
        }
    }

    /** Returns the permission strings to request for the Bluetooth row. */
    fun getBluetoothPermissions(): List<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            emptyList() // nothing to request at runtime
        }
    }

    // ── Notifications ─────────────────────────────────────────────────────────

    /**
     * Returns `true` when notification posting is allowed.
     *
     * - API 33+: requires `POST_NOTIFICATIONS` runtime permission.
     * - API 28–32: notifications are allowed by default.
     */
    fun isNotificationGranted(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            check(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }
    }

    /** Returns the permission strings to request for the Notification row. */
    fun getNotificationPermissions(): List<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            listOf(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            emptyList()
        }
    }

    // ── Location (optional) ───────────────────────────────────────────────────

    /** Returns `true` when fine location is granted. */
    fun isLocationGranted(): Boolean = check(Manifest.permission.ACCESS_FINE_LOCATION)

    /** Returns the permission string for the Location row. */
    fun getLocationPermissions(): List<String> =
        listOf(Manifest.permission.ACCESS_FINE_LOCATION)

    // ── Internal helper ───────────────────────────────────────────────────────

    private fun check(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
