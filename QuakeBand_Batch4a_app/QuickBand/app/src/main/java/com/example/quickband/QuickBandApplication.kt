package com.example.quickband

import android.app.Application
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.PersistentCacheSettings
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/**
 * Application entry point.
 *
 * - Bootstraps Hilt's component hierarchy via [@HiltAndroidApp].
 * - Enables Firestore **offline persistence** at startup so all reads/writes
 *   are cached locally and flushed to the server when connectivity returns.
 */
@HiltAndroidApp
class QuickBandApplication : Application() {

    /** v8: notifies a responder when the head responder assigns an incident to their team. */
    @Inject lateinit var assignmentNotifier: com.example.quickband.data.notify.AssignmentNotifier

    override fun onCreate() {
        super.onCreate()
        configureFirestore()
        assignmentNotifier.start()
    }

    private fun configureFirestore() {
        val settings = FirebaseFirestoreSettings.Builder()
            .setLocalCacheSettings(PersistentCacheSettings.newBuilder().build())
            .build()
        FirebaseFirestore.getInstance().firestoreSettings = settings
    }
}
