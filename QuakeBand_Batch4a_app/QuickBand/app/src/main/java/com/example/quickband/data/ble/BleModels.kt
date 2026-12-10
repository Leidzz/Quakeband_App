package com.example.quickband.data.ble

/**
 * A single BLE beacon reading captured during scanning.
 *
 * @property deviceId The QuakeBand device identifier (e.g. "QB-4821").
 * @property rssi Received Signal Strength Indicator in dBm.
 * @property timestamp Epoch millis when the reading was captured.
 */
data class BeaconReading(
    val deviceId: String,
    val rssi: Int,
    val timestamp: Long,
    val capturedElapsedMs: Long,
    /** Raw reason byte from the watch: 0 standby, 1 manual, 2 fall, 3 quake. Null if not advertised. */
    val reason: Int? = null,
    /** Beats per minute, or null when the watch has no reading. Supplementary, not a medical value. */
    val heartRate: Int? = null,
    /** 0-100, or null when the watch does not know its battery level. */
    val batteryPercent: Int? = null,
    /** v9: blood oxygen %, or null when not sent. Supplementary, not a medical value. */
    val spo2: Int? = null,
) {
    /** Firestore value for `triggerReason`, or null when the watch is not in SOS. */
    val triggerReason: String?
        get() = when (reason) {
            1 -> "MANUAL"
            2 -> "FALL"
            3 -> "QUAKE"
            else -> null
        }

    /** True while the watch is broadcasting an active SOS. */
    val sos: Boolean get() = triggerReason != null

    /** Uses the same monotonic time base as ScanResult.timestampNanos, including while paused. */
    fun isFreshAt(elapsedMs: Long): Boolean = elapsedMs - capturedElapsedMs in 0L until 60_000L
}

/** Responder-facing text for a stored `triggerReason`. */
internal fun triggerLabel(trigger: String?): String? = when (trigger) {
    "MANUAL" -> "Manual SOS"
    "FALL" -> "Fall detected"
    "QUAKE" -> "Quake, no motion"
    else -> null
}

/** One line such as "Fall detected · Pulse 72 bpm · Battery 80%". Blank when nothing is known. */
internal fun beaconSummary(trigger: String?, heartRate: Int?, battery: Int?): String =
    listOfNotNull(triggerLabel(trigger), heartRate?.let { "Pulse $it bpm" }, battery?.let { "Battery $it%" })
        .joinToString(" · ")

/**
 * Human-readable proximity labels derived from RSSI values.
 */
enum class ProximityLabel {
    /** Strongest signal band. */
    IMMEDIATE,
    /** Middle signal band. */
    NEAR,
    /** Weakest signal band. */
    FAR;

    companion object {
        /**
         * Converts an RSSI value (dBm) to an approximate [ProximityLabel].
         *
         * Thresholds are qualitative estimates; transmitter power and obstructions affect RSSI:
         * - IMMEDIATE: rssi >= -50
         * - NEAR: -50 > rssi >= -75
         * - FAR: rssi < -75
         */
        fun fromRssi(rssi: Int): ProximityLabel = when {
            rssi >= -50 -> IMMEDIATE
            rssi >= -75 -> NEAR
            else -> FAR
        }
    }
}
