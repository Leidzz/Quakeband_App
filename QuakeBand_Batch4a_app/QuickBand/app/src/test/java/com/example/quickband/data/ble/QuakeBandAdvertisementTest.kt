package com.example.quickband.data.ble

import org.junit.Assert.*
import org.junit.Test

class QuakeBandAdvertisementTest {
    private val packet = byteArrayOf(0x51, 0x42, 1, 1, 70, -1, 0, 0xAB.toByte(), 0x08)

    @Test fun decodesFirmwarePacketWithoutScanResponse() {
        assertEquals("QB-08AB", QuakeBandAdvertisement.deviceId(null, packet))
        assertEquals("QB-08AB", QuakeBandAdvertisement.deviceId("QuakeBand-08AB", packet))
    }

    @Test fun fullHardwareIdDistinguishesWatchesWithTheSameShortId() {
        val full = packet.copyOf(15).apply { this[2] = 2; this[14] = 0x7A }
        assertEquals("QB-7A000000000008AB", QuakeBandAdvertisement.deviceId(null, full))
        full[14] = 0x7B
        assertEquals("QB-7B000000000008AB", QuakeBandAdvertisement.deviceId(null, full))
        assertNull(QuakeBandAdvertisement.deviceId("QB-7A000000000008AB", full))
    }

    @Test fun readsReasonPulseAndBatteryFromTheCurrentFirmwarePacket() {
        // Q, B, version 2, reason 2 (fall), 72 bpm, 80 %, sequence, 8-byte chip ID
        val sos = byteArrayOf(0x51, 0x42, 2, 2, 72, 80, 9, 0xAB.toByte(), 0x08, 0, 0, 0, 0, 0, 0x7A)
        assertEquals(BeaconPacket("QB-7A000000000008AB", 2, 72, 80), QuakeBandAdvertisement.parse(null, sos))
        val reading = BeaconReading("QB-7A000000000008AB", -60, 0L, 0L, 2, 72, 80)
        assertEquals("FALL", reading.triggerReason)
        assertTrue(reading.sos)
    }

    @Test fun treatsZeroPulseAndUnknownBatteryAsMissing() {
        val idle = byteArrayOf(0x51, 0x42, 2, 0, 0, -1, 9, 0xAB.toByte(), 0x08, 0, 0, 0, 0, 0, 0x7A)
        assertEquals(BeaconPacket("QB-7A000000000008AB", 0, null, null), QuakeBandAdvertisement.parse(null, idle))
        assertFalse(BeaconReading("QB-7A000000000008AB", -60, 0L, 0L, 0).sos)
        assertEquals(BeaconPacket("QB-4821"), QuakeBandAdvertisement.parse("QB-4821", null))
    }

    @Test fun readsOptionalSpo2AfterTheChipId() {
        val base = byteArrayOf(0x51, 0x42, 2, 0, 72, 80, 9, 0xAB.toByte(), 0x08, 0, 0, 0, 0, 0, 0x7A)
        assertNull(QuakeBandAdvertisement.parse(null, base)?.spo2)                        // old firmware: 15 bytes
        assertEquals(BeaconPacket("QB-7A000000000008AB", 0, 72, 80, 97),
            QuakeBandAdvertisement.parse(null, base + 97.toByte()))                         // v9: SpO2 97 %
        assertNull(QuakeBandAdvertisement.parse(null, base + 0.toByte())?.spo2)           // 0 = no reading
        assertNull(QuakeBandAdvertisement.parse(null, base + (-1).toByte())?.spo2)        // 255 is not a percent
    }

    @Test fun summarizesWhatTheWatchReported() {
        assertEquals("Fall detected · Pulse 72 bpm · Battery 80%", beaconSummary("FALL", 72, 80))
        assertEquals("Manual SOS", beaconSummary("MANUAL", null, null))
        assertEquals("", beaconSummary(null, null, null))
    }

    @Test fun recognizesWatchAndExistingAdvertisedNames() {
        assertEquals("QB-08AB", QuakeBandAdvertisement.deviceId("QuakeBand-08ab", null))
        assertEquals("QB-4821", QuakeBandAdvertisement.deviceId("QB-4821", null))
        assertNull(QuakeBandAdvertisement.deviceId("XIAO", null))
    }

    @Test fun rejectsIncompleteUnknownAndConflictingPackets() {
        assertNull(QuakeBandAdvertisement.deviceId(null, packet.copyOf(5)))
        assertNull(QuakeBandAdvertisement.deviceId(null, packet.copyOf().apply { this[2] = 2 }))
        assertNull(QuakeBandAdvertisement.deviceId("QuakeBand-AAAA", packet))
    }
}
