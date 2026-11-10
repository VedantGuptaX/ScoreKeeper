package com.dev.scorekeeper.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tiny persisted app settings. Demo mode swaps live data for simulated matches (no network needed), but it is an
 * invite-only experimental feature: it can be on only while the signed-in account has been granted it
 * (see [ExperimentalAccess]). The grant is cached here so granted testers can still use it offline.
 */
@Singleton
class AppSettings @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val developerBuild = com.dev.scorekeeper.BuildConfig.DEMO_MODE_DEFAULT
    private var features: Set<String> = prefs.getStringSet(KEY_FEATURES, emptySet()).orEmpty().toSet()
    private var demoChosen: Boolean = prefs.getBoolean(KEY_DEMO, developerBuild)

    private val _demoAvailable = MutableStateFlow(ExperimentalAccess.demoAvailable(features, developerBuild))
    /** True when this account may use demo mode. Settings shows the experimental section only then. */
    val demoModeAvailable: StateFlow<Boolean> = _demoAvailable

    private val _demoMode = MutableStateFlow(ExperimentalAccess.demoActive(demoChosen, _demoAvailable.value))
    /** True only when demo mode was switched on AND this account is still allowed to use it. */
    val demoMode: StateFlow<Boolean> = _demoMode

    /** The experimental features granted to the signed-in account (empty for guests). Called after login, logout and refresh. */
    fun setExperimentalFeatures(granted: Set<String>) {
        features = granted
        prefs.edit().putStringSet(KEY_FEATURES, granted).apply()
        refreshDemo()
    }

    private fun refreshDemo() {
        _demoAvailable.value = ExperimentalAccess.demoAvailable(features, developerBuild)
        _demoMode.value = ExperimentalAccess.demoActive(demoChosen, _demoAvailable.value)
    }

    private val _darkTheme = MutableStateFlow(prefs.getBoolean(KEY_DARK, true))
    /** true = white on black (default), false = black on white. */
    val darkTheme: StateFlow<Boolean> = _darkTheme

    private val _silentNotifications = MutableStateFlow(prefs.getBoolean(KEY_SILENT, false))
    /** true = match alerts are still delivered but muted (no sound, vibration or pop-up); read by PushService. */
    val silentNotifications: StateFlow<Boolean> = _silentNotifications

    fun setSilentNotifications(silent: Boolean) {
        prefs.edit().putBoolean(KEY_SILENT, silent).apply()
        _silentNotifications.value = silent
    }

    init { com.dev.scorekeeper.ui.theme.ThemeState.isDark = _darkTheme.value }

    fun setDarkTheme(dark: Boolean) {
        prefs.edit().putBoolean(KEY_DARK, dark).apply()
        _darkTheme.value = dark
        com.dev.scorekeeper.ui.theme.ThemeState.isDark = dark   // every screen recomposes
    }

    /** Ignored unless the account has been granted demo mode. */
    fun setDemoMode(enabled: Boolean) {
        if (!_demoAvailable.value) return
        demoChosen = enabled
        prefs.edit().putBoolean(KEY_DEMO, enabled).apply()
        refreshDemo()
    }

    private companion object {
        const val KEY_DEMO = "demo_mode"; const val KEY_DARK = "dark_theme"; const val KEY_SILENT = "silent_notifications"
        const val KEY_FEATURES = "experimental_features"
    }
}
