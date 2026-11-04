package com.dev.scorekeeper.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * The app is black & white, in two modes chosen in Settings:
 *  - dark  = "White on black": white ink on a black page (default)
 *  - light = "Black on white": black ink on a white page
 *
 * The colour tokens below follow this switch, so every screen changes at once.
 * Reading them inside composition or a draw block subscribes to the change.
 */
object ThemeState {
    var isDark by mutableStateOf(true)
}

private val dark: Boolean get() = ThemeState.isDark

/** The page colour (black in dark mode, white in light mode). */
val Black: Color get() = if (dark) Color(0xFF000000) else Color(0xFFFFFFFF)
/** The ink colour: text, icons, outlines (white in dark mode, black in light mode). */
val White: Color get() = if (dark) Color(0xFFFFFFFF) else Color(0xFF000000)
val LightBlack: Color get() = if (dark) Color(0xFF1A1A1A) else Color(0xFFF0F0F2)

val GreyText: Color get() = if (dark) Color(0xFF8E8E93) else Color(0xFF6C6C70)   // secondary text
val GreyDim: Color get() = if (dark) Color(0xFF5A5A5E) else Color(0xFFA6A6AB)    // tertiary / losing team
val Hairline: Color get() = if (dark) Color(0xFF1F1F1F) else Color(0xFFE2E2E6)   // dividers
val SurfaceDark: Color get() = if (dark) Color(0xFF0E0E0E) else Color(0xFFF5F5F7) // raised surfaces (cards, sheets)
val LiveRed: Color get() = if (dark) Color(0xFFFF3B30) else Color(0xFFD70015)     // live dot / minute / red card / warnings
val CardYellow = Color(0xFFFFD60A)                                                // yellow card

// kept from the template
val Purple80 = Color(0xFFD0BCFF)
val PurpleGrey80 = Color(0xFFCCC2DC)
val Pink80 = Color(0xFFEFB8C8)
val Purple40 = Color(0xFF6650a4)
val PurpleGrey40 = Color(0xFF625b71)
val Pink40 = Color(0xFF7D5260)
