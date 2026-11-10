package com.dev.scorekeeper.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Tiny persisted app settings. Demo mode swaps live data for simulated matches (no network needed). */
@Singleton
class AppSettings @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _demoMode = MutableStateFlow(prefs.getBoolean(KEY_DEMO, com.dev.scorekeeper.BuildConfig.DEMO_MODE_DEFAULT))
    val demoMode: StateFlow<Boolean> = _demoMode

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

    fun setDemoMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DEMO, enabled).apply()
        _demoMode.value = enabled
    }

    private companion object { const val KEY_DEMO = "demo_mode"; const val KEY_DARK = "dark_theme"; const val KEY_SILENT = "silent_notifications" }
}
