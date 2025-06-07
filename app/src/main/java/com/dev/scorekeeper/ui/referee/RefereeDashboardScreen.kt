package com.dev.scorekeeper.ui.referee

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import com.dev.scorekeeper.navigation.AppRoutes
import com.dev.scorekeeper.ui.common.CustomButton
import com.dev.scorekeeper.ui.theme.ScoreKeeperTheme
import com.dev.scorekeeper.ui.theme.White // Your custom White color

/**
 * RefereeDashboardScreen is the landing page for a logged-in referee.
 * It provides a single button to host a new match.
 *
 * @param navController The NavController for navigation actions.
 */
@Composable
fun RefereeDashboardScreen(
    navController: NavController
    // viewModel: RefereeDashboardViewModel = hiltViewModel() // Will integrate ViewModel later
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background), // Pure black background
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Text(
                text = "Referee Dashboard",
                color = White,
                fontSize = 32.sp,
                fontWeight = MaterialTheme.typography.headlineLarge.fontWeight,
                modifier = Modifier.padding(bottom = 16.dp)
            )

            // Button to host a new match
            CustomButton(
                text = "Host New Match",
                onClick = {
                    // Navigate to the MatchSetupScreen when the button is clicked
                    navController.navigate(AppRoutes.MatchSetup.route)
                },
                modifier = Modifier.fillMaxWidth(0.7f) // Make button wide but with some padding
            )
            // Optionally, you could add a Logout button here later
            /*
            Spacer(modifier = Modifier.height(16.dp))
            CustomButton(
                text = "Logout",
                onClick = {
                    // authViewModel.logout() // Call a logout function on AuthViewModel or dedicated LogoutViewModel
                    navController.navigate(AppRoutes.Auth.route) {
                        popUpTo(AppRoutes.RefereeDashboard.route) { inclusive = true }
                    }
                },
                modifier = Modifier.fillMaxWidth(0.6f)
            )
            */
        }
    }
}

/**
 * Preview for the RefereeDashboardScreen.
 */
@Preview(showBackground = true)
@Composable
fun RefereeDashboardScreenPreview() {
    ScoreKeeperTheme {
        RefereeDashboardScreen(navController = rememberNavController())
    }
}
