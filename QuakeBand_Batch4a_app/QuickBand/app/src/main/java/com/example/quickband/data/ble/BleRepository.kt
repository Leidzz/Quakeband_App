package com.example.quickband.data.ble

import kotlinx.coroutines.flow.Flow

/**
 * Contract for BLE beacon scanning.
 *
 * Implementations release the platform scanner when collection stops.
 */
interface BleRepository {

    /**
     * Starts scanning for QuakeBand BLE beacons and emits readings as they
     * are discovered.
     *
     * The returned [Flow] is cold — scanning begins when collected and stops
     * when the collector is cancelled.
     *
     * @return a [Flow] of [BeaconReading] items, each representing one
     *         advertisement packet received from a nearby QuakeBand device.
     */
    fun scanForBeacons(): Flow<BeaconReading>
}
