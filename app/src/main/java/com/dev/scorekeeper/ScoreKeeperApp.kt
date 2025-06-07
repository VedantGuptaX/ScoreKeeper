package com.dev.scorekeeper

import android.app.Application
import dagger.hilt.android.HiltAndroidApp // Import this

/**
 * The main Application class for ScoreKeeper.
 * Annotated with @HiltAndroidApp to enable Hilt for dependency injection throughout the app.
 */
@HiltAndroidApp
class ScoreKeeperApp : Application() {
    // No custom initialization needed here for Firebase Auth/Firestore directly if using Hilt
    // Hilt will provide instances for your repositories and ViewModels.

    override fun onCreate() {
        super.onCreate()
        // Any other app-wide initializations that Hilt doesn't handle directly can go here.
    }
}