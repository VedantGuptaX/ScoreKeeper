package com.dev.scorekeeper.ui.common

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dev.scorekeeper.ui.theme.Black // Import your custom Black color
import com.dev.scorekeeper.ui.theme.ScoreKeeperTheme // Your app's theme
import com.dev.scorekeeper.ui.theme.White // Import your custom White color

/**
 * A reusable Composable that displays a blinking "Live" indicator.
 * It features a blinking red circle and a "LIVE" text label.
 *
 * @param modifier Modifier to be applied to the overall Row layout.
 */
@Composable
fun BlinkingLiveIndicator(modifier: Modifier = Modifier) {
    // Creates an infinite animation transition for the blinking effect.
    val infiniteTransition = rememberInfiniteTransition(label = "live_indicator_transition")

    // Animates the alpha (transparency) from 1f (fully opaque) to 0f (fully transparent) and back.
    val animatedAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000, easing = LinearEasing), // 1 second blink cycle
            repeatMode = RepeatMode.Reverse // Blinks in and out
        ),
        label = "alpha_animation"
    )

    Row(
        modifier = modifier
            .background(
                color = Black.copy(alpha = 0.8f), // Slightly transparent black background for the indicator
                shape = RoundedCornerShape(8.dp) // Rounded corners for the background box
            )
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp) // Space between circle and text
    ) {
        // Blinking red circle indicator
        Box(
            modifier = Modifier
                .size(8.dp) // Size of the circle
                .alpha(animatedAlpha) // Apply the blinking alpha animation
                .background(Color.Red, CircleShape) // Red color, perfectly circular shape
        )

        // "LIVE" text label
        Text(
            text = "LIVE",
            color = White, // White text color
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/**
 * Preview for the BlinkingLiveIndicator.
 * Shows how the indicator will look.
 */
@Preview(showBackground = true)
@Composable
fun BlinkingLiveIndicatorPreview() {
    ScoreKeeperTheme {
        BlinkingLiveIndicator()
    }
}
