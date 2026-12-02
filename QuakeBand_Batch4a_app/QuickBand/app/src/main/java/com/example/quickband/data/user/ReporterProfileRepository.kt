package com.example.quickband.data.user

import com.example.quickband.data.auth.AuthRepository
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import javax.inject.Inject

/**
 * Civilians without a watch (DATA_CONTRACT v5): no account, anonymous sign-in, plus an
 * optional name and contact number so rescuers can call back.
 *
 * Writes `users/{uid}` with only the keys the rules allow a civilian to create:
 * role, displayName, email, createdAt, contact_number. A returning civilian can change
 * displayName and contact_number only.
 */
class ReporterProfileRepository @Inject constructor(
    private val auth: AuthRepository,
    private val db: FirebaseFirestore,
) {
    suspend fun start(name: String, contact: String): Result<Unit> = runCatching {
        val cleanName = name.trim().take(MAX_NAME)
        val cleanContact = contact.trim()
        require(cleanContact.isEmpty() || isValidContact(cleanContact)) { "Enter a valid contact number, or leave it empty." }

        // Reuse an existing anonymous session so earlier reports stay visible.
        val current = auth.currentUser
        val user = if (current != null && current.isAnonymous) current else {
            if (current != null) auth.signOut()
            auth.signInAnonymously().getOrThrow()
        }
        val ref = db.collection("users").document(user.uid)
        db.runTransaction { tx ->
            val doc = tx.get(ref)
            if (!doc.exists()) {
                tx.set(ref, mapOf(
                    "role" to "civilian",
                    "displayName" to cleanName,
                    "email" to "",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "contact_number" to cleanContact,
                ))
            } else {
                check(doc.getString("role") == "civilian") { "This phone is signed in with another account. Sign out first." }
                if (doc.getBoolean("has_watch") != true &&
                    (doc.getString("displayName") != cleanName || doc.getString("contact_number").orEmpty() != cleanContact)) {
                    tx.update(ref, mapOf("displayName" to cleanName, "contact_number" to cleanContact))
                }
            }
        }.await()
        Unit
    }

    companion object {
        const val MAX_NAME = 80
        const val MAX_CONTACT = 20

        /** Digits with an optional leading +, spaces or dashes; 7 to 20 characters. */
        fun isValidContact(value: String): Boolean =
            value.length in 7..MAX_CONTACT && Regex("^\\+?[0-9][0-9 -]*$").matches(value)
    }
}
