package com.example.quickband.data.auth

import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.flow.Flow

/**
 * Contract for all Firebase Authentication operations.
 *
 * Implementations are injected via Hilt and must not be called from the UI
 * layer directly — always go through a ViewModel.
 */
interface AuthRepository {

    /** The currently signed-in [FirebaseUser], or `null` if no user is authenticated. */
    val currentUser: FirebaseUser?

    /**
     * A [Flow] that emits the current [FirebaseUser] (or `null`) whenever
     * the Firebase auth state changes. Suitable for `collectAsStateWithLifecycle`.
     */
    val authStateFlow: Flow<FirebaseUser?>

    /**
     * Signs the device in anonymously so reports can be tied to a stable uid
     * before the user creates a full account.
     *
     * @return [Result.success] with the [FirebaseUser] on success, or
     *         [Result.failure] with the underlying [Exception] on failure.
     */
    suspend fun signInAnonymously(): Result<FirebaseUser>

    /**
     * Signs in with [email] and [password] using Firebase email/password auth.
     *
     * @return [Result.success] with the signed-in [FirebaseUser] on success,
     *         or [Result.failure] on wrong credentials / network error.
     */
    suspend fun signInWithEmail(email: String, password: String): Result<FirebaseUser>

    /**
     * Creates a new Firebase account with [email] and [password].
     *
     * If the current user is anonymous, this call uses `linkWithCredential`
     * so any data created during the anonymous session is preserved.
     *
     * @return [Result.success] with the linked [FirebaseUser] on success,
     *         or [Result.failure] on duplicate email / network error.
     */
    suspend fun createAccountWithEmail(email: String, password: String): Result<FirebaseUser>

    /**
     * Sends a Firebase password-reset email to [email].
     *
     * @return [Result.success] on success, [Result.failure] on unknown email / network error.
     */
    suspend fun sendPasswordResetEmail(email: String): Result<Unit>

    /** Authenticates a provisioned BFP ID/PIN and verifies its Firestore responder role online. */
    suspend fun authenticateResponder(id: String, pin: String)

    /** Reads the current user's role from the server. A missing profile has no assigned role. */
    suspend fun serverRole(uid: String): String?

    /** Signs out the current user. */
    suspend fun signOut()
}
