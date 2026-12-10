package com.example.quickband.data.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import java.util.concurrent.TimeUnit
import javax.inject.Inject

internal class AndroidBleRepository @Inject constructor(@ApplicationContext private val context: Context) : BleRepository {
    /** Emits valid named QuakeBand advertisements using Android's capture time; stops scanning on cancellation. */
    @SuppressLint("MissingPermission")
    override fun scanForBeacons(): Flow<BeaconReading> = callbackFlow {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            ?: error("Bluetooth LE is unavailable on this phone.")
        check(adapter.isEnabled) { "Bluetooth off. Turn it on and resume scanning." }
        val location = context.getSystemService(LocationManager::class.java)
        val locationOff = "Phone Location is off. Turn on Location in Quick Settings, then tap Resume scan."
        check(location.isLocationEnabled) { locationOff }
        val scanner = adapter.bluetoothLeScanner ?: error("Bluetooth scan failed. Resume to retry.")
        val callback = object : ScanCallback() {
            override fun onScanResult(type: Int, result: ScanResult) {
                val record = result.scanRecord
                val packet = QuakeBandAdvertisement.parse(record?.deviceName,
                    record?.getManufacturerSpecificData(QuakeBandAdvertisement.COMPANY_ID))
                val id = packet?.deviceId
                val captured = TimeUnit.NANOSECONDS.toMillis(result.timestampNanos)
                val age = (SystemClock.elapsedRealtime() - captured).coerceAtLeast(0)
                val timestamp = System.currentTimeMillis() - age
                val accepted = id != null && result.rssi in -127..20 && age < 60_000
                Log.d("QB_BLE", "result id=${id ?: "filtered"} rssi=${result.rssi} dBm timestamp=$timestamp accepted=$accepted")
                if (packet != null && accepted) trySend(BeaconReading(packet.deviceId, result.rssi, timestamp, captured,
                    packet.reason, packet.heartRate, packet.batteryPercent, packet.spo2))
            }
            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, it) }
            }
            override fun onScanFailed(errorCode: Int) {
                close(IllegalStateException("Bluetooth scan failed ($errorCode). Resume to retry."))
            }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == LocationManager.MODE_CHANGED_ACTION && !location.isLocationEnabled)
                    close(IllegalStateException(locationOff))
                if (intent.action == BluetoothAdapter.ACTION_STATE_CHANGED && !adapter.isEnabled)
                    close(IllegalStateException("Bluetooth off. Turn it on and resume scanning."))
            }
        }
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED).apply { addAction(LocationManager.MODE_CHANGED_ACTION) }
        ContextCompat.registerReceiver(context, receiver, filter,
            ContextCompat.RECEIVER_EXPORTED)
        var started = false
        try {
            scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
            started = true
            Log.d("QB_BLE", "scan start")
            awaitClose()
        } finally {
            if (started) {
                runCatching { scanner.stopScan(callback) }.onFailure { Log.e("QB_BLE", "stop error", it) }
                Log.d("QB_BLE", "scan stop")
            }
            context.unregisterReceiver(receiver)
        }
    }.catch { error ->
        Log.e("QB_BLE", "scan error", error)
        throw error
    }
}
