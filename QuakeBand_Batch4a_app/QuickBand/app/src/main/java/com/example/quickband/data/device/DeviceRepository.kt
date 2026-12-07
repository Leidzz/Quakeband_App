package com.example.quickband.data.device

import android.util.Log
import com.example.quickband.data.auth.AuthRepository
import com.example.quickband.data.model.DeviceDoc
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await
import javax.inject.Inject

internal class PairingCodeException(message: String) : IllegalStateException(message)

class DeviceRepository @Inject constructor(
    private val db: FirebaseFirestore,
    private val auth: AuthRepository,
) {
    /** Retrieves the admin-assigned devices for the authenticated civilian from the server. */
    suspend fun assignedDevices(): List<DeviceDoc> {
        val user = requireNotNull(auth.currentUser) { "Sign in to check your watch assignment." }
        return db.collection("devices").whereEqualTo("linkedUserId", user.uid)
            .get(Source.SERVER).await().toObjects(DeviceDoc::class.java)
    }

    /** Verifies an administrator-issued code against this account's existing device assignment. */
    suspend fun claim(code: String): DeviceDoc = assignedDevices().singleOrNull { it.pairingCode == code }
        ?: throw PairingCodeException("This watch code is not assigned to your account. Contact your administrator.")

    /**
     * The owner's phone heard its own watch: saves `batteryPercent` and `lastSeen` (DATA_CONTRACT v7).
     * firestore.rules lets the linked owner change only these two fields. Queued by Firestore when offline.
     */
    fun reportBattery(deviceId: String, percent: Int?, seenAt: Long) {
        val update = mutableMapOf<String, Any>("lastSeen" to Timestamp(java.util.Date(seenAt)))
        percent?.takeIf { it in 0..100 }?.let { update["batteryPercent"] = it }
        db.collection("devices").document(deviceId).update(update)
            .addOnFailureListener { Log.d("QB_BLE", "own watch $deviceId not updated: ${it.message}") }
    }
}
