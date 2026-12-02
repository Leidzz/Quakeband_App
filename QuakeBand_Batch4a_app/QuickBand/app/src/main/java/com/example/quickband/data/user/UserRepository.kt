package com.example.quickband.data.user

import com.example.quickband.data.model.UserProfile

/**
 * Contract for Firestore `users/{uid}` operations.
 */
interface UserRepository {

    /**
     * Creates or overwrites the user document for [uid].
     * Typically called after first sign-up or anonymous→email upgrade.
     */
    suspend fun createUserProfile(uid: String, profile: UserProfile): Result<Unit>

    /**
     * Reads the user document for [uid].
     *
     * @return [Result.success] with the [UserProfile], or [Result.failure]
     *         if the document doesn't exist or the read failed.
     */
    suspend fun getUserProfile(uid: String): Result<UserProfile>

    /**
     * Reads only the `role` field from `users/{uid}`.
     *
     * @return the role string ("civilian" | "responder"), or `null`
     *         if the document doesn't exist.
     */
    suspend fun getUserRole(uid: String): Result<String?>
}
