package com.example.quickband.data.model

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId

/**
 * Firestore document model for `incidents/{incidentId}`.
 *
 * Status is stored as a String matching [IncidentStatus] enum names.
 */
data class Incident(
    @DocumentId val id: String = "",
    val deviceId: String = "",
    val reporterUid: String = "",
    val status: String = "DETECTED",
    val lat: Double? = null,
    val lng: Double? = null,
    val rssi: Int = 0,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null,
    val synced: Boolean = false,
) {
    /** Convenience accessor that converts the [status] string to its typed enum. */
    val statusEnum: IncidentStatus
        get() = try {
            IncidentStatus.valueOf(status)
        } catch (_: IllegalArgumentException) {
            IncidentStatus.DETECTED
        }
}

/**
 * Ordered lifecycle states for a survivor incident.
 *
 * Transitions must follow ordinal order:
 * DETECTED → LOCATED → ATTENDED → RESCUED
 */
enum class IncidentStatus {
    DETECTED, LOCATED, ATTENDED, RESCUED,
    /** v6: a beacon incident closed as a false alarm. Final like RESCUED; not one of the four [stages]. */
    FALSE_ALARM;

    /** RESCUED or FALSE_ALARM: the incident is in History and cannot be advanced. */
    val closed: Boolean get() = this == RESCUED || this == FALSE_ALARM

    /**
     * Returns `true` if transitioning from this status to [next] is valid.
     * Only +1 ordinal transitions are allowed (no skipping). FALSE_ALARM has its own action.
     */
    fun isValidTransitionTo(next: IncidentStatus): Boolean {
        return !closed && next != FALSE_ALARM && ordinal + 1 == next.ordinal
    }

    companion object {
        /** The four lifecycle stages shown in progress bars. */
        val stages = listOf(DETECTED, LOCATED, ATTENDED, RESCUED)
    }
}

/** True when this (current) status already contains the change to [target]: "the offline update was sent". */
internal fun IncidentStatus.reached(target: IncidentStatus): Boolean =
    if (target == IncidentStatus.FALSE_ALARM) this == target
    else this != IncidentStatus.FALSE_ALARM && ordinal >= target.ordinal

internal val IncidentStatus.requiresEvidence: Boolean
    get() = this == IncidentStatus.ATTENDED || this == IncidentStatus.RESCUED
