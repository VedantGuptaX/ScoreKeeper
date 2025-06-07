package com.dev.scorekeeper.ui.common

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dev.scorekeeper.ui.theme.ScoreKeeperTheme // Your app's theme
import com.dev.scorekeeper.ui.theme.Black // Your custom Black color
import com.dev.scorekeeper.ui.theme.White // Your custom White color
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background


/**
 * A custom reusable button Composable that applies the app's theme for buttons.
 * It will have a white background, black text, and rounded corners as per the design.
 *
 * @param text The text to display on the button.
 * @param onClick The action to perform when the button is clicked.
 * @param modifier Modifier to be applied to the button.
 * @param enabled Controls the enabled state of the button.
 */
@Composable
fun CustomButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(56.dp), // Fixed height for consistent button size
        enabled = enabled,
        shape = MaterialTheme.shapes.medium, // Applies the rounded corners from your theme
        colors = ButtonDefaults.buttonColors(
            containerColor = White, // White background for the button
            contentColor = Black,   // Black text color for the button
            disabledContainerColor = White.copy(alpha = 0.3f), // Lighter white when disabled
            disabledContentColor = Black.copy(alpha = 0.5f) // Grayer text when disabled
        ),
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 8.dp, // Adds a subtle shadow
            pressedElevation = 2.dp  // Less shadow when pressed
        )
    ) {
        Text(
            text = text,
            fontSize = 18.sp,
            fontWeight = MaterialTheme.typography.titleMedium.fontWeight // Use theme's font weight
        )
    }
}

/**
 * Preview for the CustomButton.
 */
@Preview(showBackground = true)
@Composable
fun CustomButtonPreview() {
    ScoreKeeperTheme {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Black) // Show on black background to visualize
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CustomButton(text = "Enabled Button", onClick = { /* Do nothing */ }, modifier = Modifier.fillMaxWidth(0.7f))
            CustomButton(text = "Disabled Button", onClick = { /* Do nothing */ }, enabled = false, modifier = Modifier.fillMaxWidth(0.7f))
        }
    }
}
