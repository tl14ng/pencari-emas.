package com.example

import android.app.Application
import android.util.Log
import com.example.core.notifications.TradeNotificationHelper
import com.example.core.service.ScalpingRuntimeManager
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.firestoreSettings
import com.google.firebase.firestore.persistentCacheSettings

class AurumScalpApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        if (FirebaseApp.getApps(this).isEmpty()) {
            FirebaseApp.initializeApp(this)
        }
        TradeNotificationHelper.ensureChannels(this)
        configureBoundedFirestoreCache()

        // If a user is already authenticated when Android cold-restarts the process in the background
        // (e.g. via START_STICKY or WorkManager), pre-warm the runtime session immediately.
        runCatching {
            Firebase.auth.currentUser?.uid?.takeIf { it.isNotBlank() }?.let { uid ->
                ScalpingRuntimeManager.ensureSession(applicationContext, uid)
            }
        }.onFailure {
            Log.w(TAG, "Background runtime pre-warm skipped: ${it.message}")
        }
    }

    private fun configureBoundedFirestoreCache() {
        runCatching {
            val databaseId = getString(R.string.firestore_database_id)
            if (databaseId.isBlank()) return
            val db = FirebaseFirestore.getInstance(databaseId)
            db.firestoreSettings = firestoreSettings {
                setLocalCacheSettings(
                    persistentCacheSettings {
                        setSizeBytes(40L * 1024L * 1024L)
                    }
                )
            }
        }.onFailure {
            Log.d(TAG, "Firestore settings left at default: ${it.message}")
        }
    }

    private companion object {
        const val TAG = "AurumScalpApp"
    }
}
