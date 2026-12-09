package com.example.quickband.data.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.quickband.MainActivity
import com.example.quickband.R
import com.example.quickband.data.auth.AuthRepository
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.messaging.FirebaseMessaging
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tells a responder when the head responder assigns an incident to their team (contract v8).
 *
 * Two paths, same notification (tag = incident id, so they never show twice):
 *  1. **Push (FCM):** this phone's token is saved in `fcmTokens/{uid}`; the Cloud Function `notifyTeamOnAssign`
 *     sends a data message when `assignedSquad` changes. Works with the app in the background or closed
 *     (not after a force stop). Needs the function deployed (Blaze plan).
 *  2. **Fallback (no Cloud Function):** while the app process is alive (open, or recently in the background),
 *     a Firestore listener on the team's incidents posts a local notification for each new assignment.
 */
@Singleton
class AssignmentNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val auth: AuthRepository,
    private val db: FirebaseFirestore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    fun start() {
        if (started) return
        started = true
        createChannel(context)
        scope.launch { watch() }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private suspend fun watch() {
        auth.authStateFlow.map { it?.uid }.distinctUntilChanged().flatMapLatest { uid ->
            if (uid == null || auth.currentUser?.isAnonymous == true) return@flatMapLatest emptyFlow<Unit>()
            responderSquad(uid).distinctUntilChanged().flatMapLatest { squad ->
                if (squad == null) emptyFlow() else {
                    registerToken(uid)
                    diffAssignments(squad, uid)
                }
            }.catch { /* not a responder (civilian, head responder) or offline: no notifications */ }
        }.collect()
    }

    /** The squad of an active responder, or null for anybody else. Civilians are refused by the rules and end here. */
    private fun responderSquad(uid: String): Flow<String?> = callbackFlow {
        val reg = db.collection("responders").document(uid).addSnapshotListener { doc, error ->
            if (error != null) close(error) else if (doc != null) trySend(
                doc.takeIf { it.exists() && it.getString("role") == "responder" && it.getBoolean("active") != false }
                    ?.getString("squad_id")?.takeIf { it.isNotBlank() && '/' !in it })
        }
        awaitClose { reg.remove() }
    }

    private fun diffAssignments(squad: String, uid: String): Flow<Unit> = callbackFlow {
        var known: Map<String, Long?>? = null   // incident id -> assignedAt (ms) at the last server snapshot
        val reg = db.collection("incidents").whereEqualTo("assignedSquad", squad)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snap: QuerySnapshot?, error ->
                if (error != null) { close(error); return@addSnapshotListener }
                if (snap == null || snap.metadata.isFromCache || snap.metadata.hasPendingWrites()) return@addSnapshotListener
                val now = snap.documents.associate { it.id to it.getTimestamp("assignedAt")?.toDate()?.time }
                val before = known
                known = now
                if (before == null) return@addSnapshotListener   // first answer: what was already assigned
                snap.documents.filter { doc ->
                    val open = doc.getString("status")?.uppercase() !in setOf("RESCUED", "FALSE_ALARM")
                    // Skip our own beacon detection (auto-assigned to our team) and our own writes.
                    val mine = doc.getString("assignedBy") == uid || doc.getString("detectedBy") == uid
                    open && !mine && (doc.id !in before || before[doc.id] != now[doc.id])
                }.forEach { show(context, it.id, title(it), body(it)) }
            }
        awaitClose { reg.remove() }
    }

    /** Saves this phone's FCM token so the Cloud Function can reach it. Only the owner can read or write it (rules). */
    private suspend fun registerToken(uid: String) {
        runCatching {
            val token = FirebaseMessaging.getInstance().token.await()
            saveToken(db, uid, token)
        }
    }

    private fun title(doc: DocumentSnapshot) =
        if (doc.getString("sourceType") == "beacon") "New SOS assigned to your team" else "New report assigned to your team"

    private fun body(doc: DocumentSnapshot): String = listOfNotNull(
        doc.getString("incidentType") ?: doc.getString("triggerReason"),
        doc.getString("landmark")?.takeIf { it.isNotBlank() } ?: doc.getString("barangay")?.takeIf { it.isNotBlank() }
            ?: doc.getString("deviceId")?.let { "Watch $it" },
    ).joinToString(" · ").ifBlank { "Open Team incidents in QuakeBand." }

    companion object {
        const val CHANNEL = "assignments"

        internal fun saveToken(db: FirebaseFirestore, uid: String, token: String) {
            db.collection("fcmTokens").document(uid).set(mapOf(
                "token" to token, "platform" to "android", "updatedAt" to FieldValue.serverTimestamp()))
        }

        internal fun createChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL) == null) manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Team assignments", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "When the head responder assigns an incident to your team"
                })
        }

        /** One notification per incident: the push and the fallback listener replace each other. */
        internal fun show(context: Context, incidentId: String, title: String, body: String) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            createChannel(context)
            val open = PendingIntent.getActivity(context, incidentId.hashCode(),
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra("incidentId", incidentId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val notification = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_responder_beacon)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
            runCatching { NotificationManagerCompat.from(context).notify(incidentId, 1, notification) }
        }
    }
}
