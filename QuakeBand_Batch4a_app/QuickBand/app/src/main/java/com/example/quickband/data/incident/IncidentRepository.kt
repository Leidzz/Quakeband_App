package com.example.quickband.data.incident

import com.example.quickband.data.Result
import com.example.quickband.data.model.Incident
import com.example.quickband.data.model.IncidentStatus
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore

/**
 * Contract for local+remote incident operations.
 * 
 * Offline-first: writes go to local DataStore first, then sync to Firestore.
 * The [synced] flag tracks whether the write has been accepted by Firestore.
 */
interface IncidentRepository {

    /** Save a new incident locally and schedule Firestore sync. */
    suspend fun saveIncident(
        deviceId: String,
        reporterUid: String,
        lat: Double?,
        lng: Double?,
        rssi: Int,
        status: IncidentStatus
    ): Result<Incident>

    /** List all incidents (from local DataStore). */
    suspend fun listIncidents(): List<Incident>

    /** Update incident status (only valid transitions). */
    suspend fun updateIncidentStatus(
        incidentId: String,
        newStatus: IncidentStatus
    ): Result<Unit>

    /** Mark incident as synced with Firestore. */
    suspend fun markSynced(incidentId: String)
}