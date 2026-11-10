package com.dev.scorekeeper

import android.app.Application
import dagger.hilt.android.HiltAndroidApp // Import this
import kotlinx.coroutines.launch

/**
 * The main Application class for ScoreKeeper.
 * Annotated with @HiltAndroidApp to enable Hilt for dependency injection throughout the app.
 */
@HiltAndroidApp
class ScoreKeeperApp : Application() {
    @javax.inject.Inject lateinit var offlineSync: com.dev.scorekeeper.data.offline.OfflineSync
    @javax.inject.Inject lateinit var auth: com.dev.scorekeeper.data.repository.AuthRepository

    // No custom initialization needed here for Firebase Auth/Firestore directly if using Hilt
    // Hilt will provide instances for your repositories and ViewModels.

    override fun onCreate() {
        super.onCreate()
        offlineSync.start()   // sends any actions saved while there was no signal
        // pick up a newly granted (or removed) invite-only feature for the signed-in account
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { runCatching { auth.refreshExperimentalAccess() } }
        // Any other app-wide initializations that Hilt doesn't handle directly can go here.
    }
}