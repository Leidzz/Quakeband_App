package com.example.quickband.data.auth

import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Firebase-backed implementation of [AuthRepository].
 *
 * Uses [kotlinx.coroutines.tasks.await] to convert Firebase [com.google.android.gms.tasks.Task]
 * into suspending calls, and [callbackFlow] to expose the auth state as a cold [Flow].
 */
@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val firebaseAuth: FirebaseAuth,
    private val db: com.google.firebase.firestore.FirebaseFirestore,
) : AuthRepository {

    override val currentUser: FirebaseUser?
        get() = firebaseAuth.currentUser

    override val authStateFlow: Flow<FirebaseUser?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            trySend(auth.currentUser)
        }
        firebaseAuth.addAuthStateListener(listener)
        // Emit initial value immediately
        trySend(firebaseAuth.currentUser)
        awaitClose { firebaseAuth.removeAuthStateListener(listener) }
    }

    override suspend fun signInAnonymously(): Result<FirebaseUser> = runCatching {
        val result = firebaseAuth.signInAnonymously().await()
        result.user ?: error("Anonymous sign-in returned null user")
    }

    override suspend fun signInWithEmail(
        email: String,
        password: String,
    ): Result<FirebaseUser> = runCatching {
        val result = firebaseAuth.signInWithEmailAndPassword(email, password).await()
        result.user ?: error("Sign-in returned null user")
    }

    override suspend fun createAccountWithEmail(
        email: String,
        password: String,
    ): Result<FirebaseUser> = runCatching {
        val credential = EmailAuthProvider.getCredential(email, password)
        val currentAnon = firebaseAuth.currentUser

        // If already anonymous → upgrade (link) so no data is lost
        val result = if (currentAnon != null && currentAnon.isAnonymous) {
            currentAnon.linkWithCredential(credential).await()
        } else {
            firebaseAuth.createUserWithEmailAndPassword(email, password).await()
        }
        result.user ?: error("Account creation returned null user")
    }

    override suspend fun sendPasswordResetEmail(email: String): Result<Unit> = runCatching {
        firebaseAuth.sendPasswordResetEmail(email).await()
    }

    override suspend fun serverRole(uid: String): String? {
        check(firebaseAuth.currentUser?.uid == uid)
        val profile = db.collection("responders").document(uid)
            .get(com.google.firebase.firestore.Source.SERVER).await()
        if (profile.metadata.hasPendingWrites() || firebaseAuth.currentUser?.uid != uid)
            throw SecurityException("Unverified role")
        if (profile.getBoolean("active") == false) throw SecurityException("Responder account is inactive")
        return when (profile.getString("role")) {
            "responder" -> "responder"
            "head_responder", "admin" -> "head"   // dashboard only, not allowed on the mobile app
            else -> null
        }
    }

    override suspend fun authenticateResponder(id: String, pin: String) {
        val code = id.trim().lowercase(java.util.Locale.ROOT)
        val user = if (pin.length == 6 && code.matches(Regex("bfp-[0-9]{4}"))) {
            try {
                signInWithEmail("$code@quakeband.local", pin).getOrThrow()
            } catch (e: com.google.firebase.auth.FirebaseAuthException) {
                // Six-digit PINs were also supported by the original mobile accounts.
                if (e.errorCode !in setOf("ERROR_INVALID_CREDENTIAL", "ERROR_INVALID_LOGIN_CREDENTIALS",
                        "ERROR_USER_NOT_FOUND", "ERROR_WRONG_PASSWORD")) throw e
                signInWithEmail("$code@responders.quakeband.invalid", "QB-$pin").getOrThrow()
            }
        } else {
            signInWithEmail("$code@responders.quakeband.invalid", "QB-$pin").getOrThrow()
        }
        try {
            when (serverRole(user.uid)) {
                "responder" -> Unit
                "head" -> throw SecurityException("Head responder and admin accounts use the web dashboard. The mobile app is for responders only.")
                else -> throw SecurityException("Your PIN was accepted. Ask the admin to check your responder profile and role under the Authentication UID.")
            }
        } catch (e: Exception) {
            if (firebaseAuth.currentUser?.uid == user.uid) firebaseAuth.signOut()
            throw e
        }
    }

    override suspend fun signOut() {
        // v8: a signed-out phone must stop getting the team's assignment pushes.
        val user = firebaseAuth.currentUser
        if (user != null && !user.isAnonymous) {
            runCatching { db.collection("fcmTokens").document(user.uid).delete() }   // queued offline, never awaited
            runCatching { kotlinx.coroutines.withTimeoutOrNull(3000) {
                com.google.firebase.messaging.FirebaseMessaging.getInstance().deleteToken().await() } }
        }
        firebaseAuth.signOut()
    }
}
