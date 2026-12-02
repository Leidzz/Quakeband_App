package com.example.quickband.data.incident

import com.example.quickband.data.model.IncidentStatus
import com.google.firebase.firestore.DocumentSnapshot

/** Legacy incidents specify their source. Android civilian submissions carry the reporter UID,
 * including when the reporter has a linked beacon. */
internal fun DocumentSnapshot.isCivilianReport(): Boolean = when (getString("source_type")) {
    "civilian_report" -> true
    "beacon" -> false
    else -> !getString("reporterUid").isNullOrBlank()
}

/** Maps dashboard and Android status values to the same response stages for display. */
internal fun DocumentSnapshot.incidentStage(): IncidentStatus? {
    val value = getString("status")
    return if (value.equals("reported", true)) IncidentStatus.DETECTED
    else IncidentStatus.entries.find { it.name.equals(value, true) }
}

/** Formats the reported landmark, area and coordinates from either incident schema. */
internal fun DocumentSnapshot.incidentLocation(): String {
    val lat = getDouble("lat")
    val lng = getDouble("lng")
    return listOfNotNull(getString("landmark"), getString("location_note"), getString("barangay"),
        if (lat != null && lng != null) "$lat°, $lng°" else null).filter(String::isNotBlank).distinct().joinToString(", ")
}
