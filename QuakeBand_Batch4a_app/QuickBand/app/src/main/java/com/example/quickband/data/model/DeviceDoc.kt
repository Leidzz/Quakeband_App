package com.example.quickband.data.model

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId

/**
 * Firestore document model for `devices/{deviceId}`.
 *
 * @property deviceId Document ID (e.g. "QB-4821") — populated by [@DocumentId].
 * @property pairingCode 6-char code printed on the watch, used during linking.
 * @property linkedUserId UID of the user who linked this device (empty = available).
 * @property batteryPercent Last-reported battery level, or null when no phone has seen the watch yet.
 * @property status "active" or "inactive".
 * @property linkedAt Timestamp when the device was linked.
 * @property lastSeen Timestamp of last BLE heartbeat.
 */
data class DeviceDoc(
    @DocumentId val deviceId: String = "",
    val pairingCode: String = "",
    val linkedUserId: String = "",
    val batteryPercent: Int? = null,
    val status: String = "active",
    val linkedAt: Timestamp? = null,
    val lastSeen: Timestamp? = null,
)
