package com.example.quickband.data.model

import com.google.firebase.Timestamp

/**
 * Firestore document model for `users/{uid}`.
 *
 * @property role "civilian" or "responder" — responder roles are admin-assigned only.
 * @property displayName User-facing name (optional for civilians).
 * @property email The email used for auth.
 * @property createdAt Server-set timestamp when the user doc was first created.
 */
data class UserProfile(
    val role: String = "civilian",
    val displayName: String = "",
    val email: String = "",
    val createdAt: Timestamp? = null,
)
