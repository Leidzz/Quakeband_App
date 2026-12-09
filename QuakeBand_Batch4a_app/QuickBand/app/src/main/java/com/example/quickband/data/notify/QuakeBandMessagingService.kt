package com.example.quickband.data.notify

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Receives the push the Cloud Function `notifyTeamOnAssign` sends (contract v8). It is a data-only, high-priority
 * message, so this runs in the foreground and in the background, and the app draws the notification itself
 * (same tag as the fallback listener, so it never shows twice).
 */
class QuakeBandMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        val user = FirebaseAuth.getInstance().currentUser ?: return
        if (user.isAnonymous) return
        // The rules only let a responder write their own token doc; for anyone else this write is refused.
        runCatching { AssignmentNotifier.saveToken(FirebaseFirestore.getInstance(), user.uid, token) }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        if (data["type"] != "assignment") return
        val incidentId = data["incidentId"].orEmpty()
        if (incidentId.isBlank()) return
        // A push meant for whoever was signed in before must not show to a different account.
        val target = data["uid"].orEmpty()
        if (target.isNotBlank() && target != FirebaseAuth.getInstance().currentUser?.uid) return
        AssignmentNotifier.show(applicationContext, incidentId,
            data["title"] ?: "New incident assigned to your team",
            data["body"] ?: "Open Team incidents in QuakeBand.")
    }
}
