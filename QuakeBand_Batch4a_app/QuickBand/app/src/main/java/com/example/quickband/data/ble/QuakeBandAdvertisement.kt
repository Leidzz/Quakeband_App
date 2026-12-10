package com.example.quickband.data.ble

import java.util.Locale

/** One decoded QuakeBand advertisement. Fields are null when the packet did not carry them. */
internal data class BeaconPacket(
    val deviceId: String,
    val reason: Int? = null,
    val heartRate: Int? = null,
    val batteryPercent: Int? = null,
    /** v9: blood oxygen %, or null when the watch has no reading or does not send it. */
    val spo2: Int? = null,
)

/**
 * Decodes the manufacturer data described in DATA_CONTRACT.md section 1.
 * Android strips the two company-ID bytes, so index 0 here is the 'Q' magic byte:
 * Q, B, version, reason, heart rate, battery, sequence, chip ID (low byte first),
 * then (v9, optional) SpO2 at index 15. Firmware without SpO2 sends 15 bytes and still works.
 */
internal object QuakeBandAdvertisement {
    const val COMPANY_ID = 0xFFFF
    private val oldName = Regex("QB-[A-Za-z0-9_-]+")
    private val watchName = Regex("QuakeBand-([0-9A-Fa-f]{4})")

    fun deviceId(name: String?, manufacturer: ByteArray?): String? = parse(name, manufacturer)?.deviceId

    fun parse(name: String?, manufacturer: ByteArray?): BeaconPacket? {
        val namedId = when {
            name == null -> null
            oldName.matches(name) -> name
            else -> watchName.matchEntire(name)?.groupValues?.get(1)?.let { "QB-${it.uppercase(Locale.ROOT)}" }
        }
        if (manufacturer == null || manufacturer.size < 2 ||
            manufacturer[0] != 0x51.toByte() || manufacturer[1] != 0x42.toByte()) return namedId?.let { BeaconPacket(it) }
        val packetId = when {
            // Protocol 2 (current firmware): full 8-byte chip ID, optionally followed by SpO2 (v9).
            manufacturer.size >= 15 && manufacturer[2] == 2.toByte() ->
                "QB-" + (14 downTo 7).joinToString("") { String.format(Locale.ROOT, "%02X", manufacturer[it].toInt() and 255) }
            // Protocol 1 (old firmware): 2-byte chip ID.
            manufacturer.size == 9 && manufacturer[2] == 1.toByte() ->
                String.format(Locale.ROOT, "QB-%04X", (manufacturer[7].toInt() and 255) or ((manufacturer[8].toInt() and 255) shl 8))
            else -> return null
        }
        if (namedId != null && namedId != packetId) return null
        val heartRate = manufacturer[4].toInt() and 255          // 0 = no reading
        val battery = manufacturer[5].toInt() and 255            // 255 = unknown
        val spo2 = if (manufacturer[2] == 2.toByte() && manufacturer.size >= 16)
            manufacturer[15].toInt() and 255 else 0               // 0 = no reading
        return BeaconPacket(packetId, manufacturer[3].toInt() and 255,
            heartRate.takeIf { it > 0 }, battery.takeIf { it <= 100 }, spo2.takeIf { it in 50..100 })
    }
}
