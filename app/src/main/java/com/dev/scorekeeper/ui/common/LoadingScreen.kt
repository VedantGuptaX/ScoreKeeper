package com.dev.scorekeeper.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dev.scorekeeper.ui.theme.ScoreKeeperTheme // Your app's theme
import com.dev.scorekeeper.ui.theme.Black // Your custom Black color
import com.dev.scorekeeper.ui.theme.White // Your custom White color

/**
 * A full-screen loading indicator Composable.
 * This will overlay the screen during asynchronous operations (e.g., login, data fetching).
 * It uses a semi-transparent black background to obscure the content underneath and
 * a white circular progress indicator.
 *
 * @param modifier Modifier to be applied to the main Box layout.
 */
@Composable
fun LoadingScreen(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Black.copy(alpha = 0.7f)), // Semi-transparent black background
        contentAlignment = Alignment.Center // Center content in the box
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(50.dp), // Size of the loading spinner
            color = White, // White color for the spinner
            strokeWidth = 4.dp // Thickness of the spinner line
        )
    }
}

/**
 * Preview for the LoadingScreen.
 * Displays how the loading indicator will look.
 */
@Preview(showBackground = true)
@Composable
fun LoadingScreenPreview() {
    ScoreKeeperTheme {
        LoadingScreen()
    }
}
