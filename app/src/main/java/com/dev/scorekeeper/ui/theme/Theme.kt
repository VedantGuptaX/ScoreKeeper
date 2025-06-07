package com.dev.scorekeeper.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

// Define a dark color scheme that uses your pure black background
private val DarkColorScheme = darkColorScheme(
    primary = White,        // Primary color for elements that stand out (e.g., button text, icons)
    secondary = White,      // Secondary elements
    tertiary = White,       // Tertiary elements
    background = Black,     // Pure black background for the app
    surface = Black,        // Surfaces like cards, dialogs, etc., can also be black
    onPrimary = Black,      // Text/icon color on primary background (makes white text on primary work)
    onSecondary = Black,    // Text/icon color on secondary background
    onTertiary = Black,     // Text/icon color on tertiary background
    onBackground = White,   // Text/icon color on pure black background
    onSurface = White,      // Text/icon color on pure black surface
    surfaceVariant = LightBlack // Slightly lighter black for distinction if needed
)

// For a pure black theme, we won't need a light color scheme if you're only targeting dark.
// However, it's good practice to have it, even if identical.
private val LightColorScheme = lightColorScheme(
    primary = White,
    secondary = White,
    tertiary = White,
    background = Black,
    surface = Black,
    onPrimary = Black,
    onSecondary = Black,
    onTertiary = Black,
    onBackground = White,
    onSurface = White,
    surfaceVariant = LightBlack
    /* Other default colors to override
    background = Color(0xFFFFFBFE),
    surface = Color(0xFFFFFBFE),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onTertiary = Color.White,
    onBackground = Color(0xFF1C1B1F),
    onSurface = Color(0xFF1C1B1F),
    */
)

@Composable
fun ScoreKeeperTheme(
    darkTheme: Boolean = isSystemInDarkTheme(), // We'll force dark mode effectively
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = false, // Set to false to ensure pure black theme
    content: @Composable () -> Unit
) {
    // We will effectively force the DarkColorScheme for a pure black theme.
    // However, if you wanted to support system dark/light mode, you'd use this logic:
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        // Always use the DarkColorScheme for our pure black theme, regardless of system setting
        // Or if darkTheme is true (system is in dark mode)
        else -> DarkColorScheme // Force DarkColorScheme here
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = colorScheme.background.toArgb() // Make status bar black
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = darkTheme // Adjust status bar icons
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography, // Assuming Typography is defined in Type.kt
        shapes = Shapes,         // Use our custom Shapes for rounded corners
        content = content
    )
}