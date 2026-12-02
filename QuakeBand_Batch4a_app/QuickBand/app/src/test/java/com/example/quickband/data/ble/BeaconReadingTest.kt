package com.example.quickband.data.ble

import org.junit.Assert.*
import org.junit.Test

class BeaconReadingTest {
    @Test fun expiryUsesCaptureTimeAndExcludesTheSixtiethSecond() {
        val reading = BeaconReading("QB-4821", -62, 0L, 10_000L)
        assertTrue(reading.isFreshAt(69_999L))
        assertFalse(reading.isFreshAt(70_000L))
    }

    @Test fun radarBandsFollowRssiThresholds() {
        assertEquals(ProximityLabel.IMMEDIATE, ProximityLabel.fromRssi(-50))
        assertEquals(ProximityLabel.NEAR, ProximityLabel.fromRssi(-51))
        assertEquals(ProximityLabel.NEAR, ProximityLabel.fromRssi(-75))
        assertEquals(ProximityLabel.FAR, ProximityLabel.fromRssi(-76))
    }
}
