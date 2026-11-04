package com.dev.scorekeeper

import android.app.Application
import dagger.hilt.android.HiltAndroidApp // Import this

/**
 * The main Application class for ScoreKeeper.
 * Annotated with @HiltAndroidApp to enable Hilt for dependency injection throughout the app.
 */
@HiltAndroidApp
class ScoreKeeperApp : Application() {
    @javax.inject.Inject lateinit var offlineSync: com.dev.scorekeeper.data.offline.OfflineSync

    // No custom initialization needed here for Firebase Auth/Firestore directly if using Hilt
    // Hilt will provide instances for your repositories and ViewModels.

    override fun onCreate() {
        super.onCreate()
        offlineSync.start()   // sends any actions saved while there was no signal
        // Any other app-wide initializations that Hilt doesn't handle directly can go here.
    }
}