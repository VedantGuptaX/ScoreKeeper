package com.dev.scorekeeper.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/** Black & white theme. [darkTheme] true = white on black, false = black on white (set in Settings). */
@Composable
fun ScoreKeeperTheme(
    darkTheme: Boolean = ThemeState.isDark,
    content: @Composable () -> Unit
) {
    ThemeState.isDark = darkTheme
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = White, secondary = White, tertiary = White,
            background = Black, surface = Black, surfaceVariant = LightBlack,
            onPrimary = Black, onSecondary = Black, onTertiary = Black,
            onBackground = White, onSurface = White, onSurfaceVariant = GreyText, outline = GreyText
        )
    } else {
        lightColorScheme(
            primary = White, secondary = White, tertiary = White,
            background = Black, surface = Black, surfaceVariant = LightBlack,
            onPrimary = Black, onSecondary = Black, onTertiary = Black,
            onBackground = White, onSurface = White, onSurfaceVariant = GreyText, outline = GreyText
        )
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = Black.toArgb()
            window.navigationBarColor = Black.toArgb()
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Black.toArgb()))
            WindowCompat.getInsetsController(window, view).apply {
                // dark icons on a white page, light icons on a black page
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
    MaterialTheme(colorScheme = colorScheme, typography = Typography, shapes = Shapes, content = content)
}
