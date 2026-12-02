package com.example.quickband.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

// Top-level extension — DataStore instance is a singleton tied to the process
private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "quickband_prefs")

/**
 * Local persistence layer using Jetpack DataStore.
 *
 * Stores lightweight flags that survive process death:
 * - [userRole] — "civilian" | "responder" (set after auth + Firestore role check)
 * - [hasLinkedWatch] — whether the civilian completed the Link Watch flow
 */
@Singleton
class UserPreferences @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    companion object {
        private val PENDING_WATCH_UID = stringPreferencesKey("pending_watch_uid")
        private val KEY_USER_ROLE = stringPreferencesKey("user_role")
        private val KEY_HAS_LINKED_WATCH = booleanPreferencesKey("has_linked_watch")
        private val KEY_LINKED_DEVICE_ID = stringPreferencesKey("linked_device_id")
    }

    // ── Read flows ────────────────────────────────────────────────────────────

    /** Emits the persisted role string, or `null` if not yet set. */
    val userRole: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[KEY_USER_ROLE]
    }

    /** Emits `true` once the civilian has completed the Link Watch flow. */
    val hasLinkedWatch: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_HAS_LINKED_WATCH] ?: false
    }

    /** Emits the Firestore device document ID linked to this user, or `null`. */
    val linkedDeviceId: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[KEY_LINKED_DEVICE_ID]
    }

    // ── Write helpers ─────────────────────────────────────────────────────────

    /** Removes the signed-in role while retaining pending report receipts. */
    suspend fun clearSessionRole() {
        context.dataStore.edit { it.remove(KEY_USER_ROLE) }
    }

    /** Persists the user's role after a successful auth + Firestore role check. */
    suspend fun saveUserRole(role: String) {
        context.dataStore.edit { prefs -> prefs[KEY_USER_ROLE] = role }
    }

    /** Marks the civilian as having completed (or skipped) the Link Watch flow. */
    suspend fun setHasLinkedWatch(linked: Boolean) {
        context.dataStore.edit { prefs -> prefs[KEY_HAS_LINKED_WATCH] = linked }
    }

    /** Persists the Firestore device document ID after a successful link. */
    suspend fun saveLinkedDeviceId(deviceId: String) {
        context.dataStore.edit { prefs -> prefs[KEY_LINKED_DEVICE_ID] = deviceId }
    }

    /** Returns this account's queued incident ID so Reporting can resume its receipt after restart. */
    suspend fun pendingReport(uid: String): String? =
        context.dataStore.data.first()[stringPreferencesKey("pending_report_$uid")]

    /** Records a locally queued report, or clears its pointer after confirmation or rejection. */
    suspend fun setPendingReport(uid: String, id: String?) {
        val key = stringPreferencesKey("pending_report_$uid")
        context.dataStore.edit { if (id == null) it.remove(key) else it[key] = id }
    }

    /** Responder: a status change made offline for [incidentId] ("LOCATED", ...), so the app can say
     *  when it reached the server, even after the app was closed. */
    suspend fun pendingStatus(incidentId: String): String? =
        context.dataStore.data.first()[stringPreferencesKey("pending_status_$incidentId")]

    /** Every offline status change not announced yet: incident id -> stage. Team incidents uses it to say
     *  "Offline update sent" once the server has the change. */
    val pendingStatuses: Flow<Map<String, String>> = context.dataStore.data.map { prefs ->
        prefs.asMap().mapNotNull { (key, value) ->
            if (key.name.startsWith("pending_status_") && value is String) key.name.removePrefix("pending_status_") to value else null
        }.toMap()
    }

    suspend fun setPendingStatus(incidentId: String, stage: String?) {
        val key = stringPreferencesKey("pending_status_$incidentId")
        context.dataStore.edit { if (stage == null) it.remove(key) else it[key] = stage }
    }

    /** Remembers which signed-in account still needs to verify its assigned code. */
    suspend fun beginWatchVerification(uid: String) {
        context.dataStore.edit { it[PENDING_WATCH_UID] = uid }
    }

    suspend fun needsWatchVerification(uid: String) = context.dataStore.data.first()[PENDING_WATCH_UID] == uid

    /** Stores the confirmed watch ID and linked flag together after Firestore commits. */
    suspend fun recordLinkedWatch(id: String) {
        context.dataStore.edit {
            it.remove(PENDING_WATCH_UID)
            it[KEY_LINKED_DEVICE_ID] = id
            it[KEY_HAS_LINKED_WATCH] = true
        }
    }

    /** Clears all preferences — called on sign-out. */
    suspend fun clear() {
        context.dataStore.edit { it.clear() }
    }
}
