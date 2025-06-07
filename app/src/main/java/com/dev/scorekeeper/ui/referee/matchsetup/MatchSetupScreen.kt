package com.dev.scorekeeper.ui.referee.match_setup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import com.dev.scorekeeper.ui.common.CustomButton
import com.dev.scorekeeper.ui.theme.ScoreKeeperTheme
import com.dev.scorekeeper.ui.theme.White // Your custom White color
import com.dev.scorekeeper.ui.theme.Black // Your custom Black color

/**
 * MatchSetupScreen Composable for referee to set up a new football match.
 * This screen collects details such as match name, location, total duration,
 * and team A and team B information.
 *
 * @param navController The NavController for navigation actions.
 * @param matchSetupViewModel The ViewModel for handling match setup logic (will be integrated).
 */
@OptIn(ExperimentalMaterial3Api::class) // For OutlinedTextField
@Composable
fun MatchSetupScreen(
    navController: NavController
    // viewModel: MatchSetupViewModel = hiltViewModel() // Will integrate later
) {
    // State variables for match details
    var matchName by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var totalDurationMinutes by remember { mutableStateOf("0") } // Stored as String for TextField
    var teamAName by remember { mutableStateOf("") }
    var teamBName by remember { mutableStateOf("") }

    // Placeholder for "Start Match" action
    val onStartMatchClick: () -> Unit = {
        // In a real scenario, this would call viewModel.createMatch(...)
        // and navigate upon successful creation.
        // For now, let's just print the collected data.
        println("Match Name: $matchName")
        println("Location: $location")
        println("Duration: $totalDurationMinutes minutes")
        println("Team A Name: $teamAName")
        println("Team B Name: $teamBName")

        // Example navigation after "starting" the match (will be to LiveMatchControlScreen)
        // navController.navigate(AppRoutes.LiveMatchControl.createRoute(matchId))
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Set Up New Match", color = White) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Black, // Black background for top bar
                    titleContentColor = White // White text color for title
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background // Pure black background for the screen
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues) // Apply padding from Scaffold
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()), // Make screen scrollable for smaller devices
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp) // Spacing between input fields
        ) {
            Spacer(modifier = Modifier.height(8.dp)) // Initial spacer from top bar

            // Match Name Input
            OutlinedTextField(
                value = matchName,
                onValueChange = { matchName = it },
                label = { Text("Match Name", color = White.copy(alpha = 0.7f)) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = White, unfocusedBorderColor = White.copy(alpha = 0.5f),
                    cursorColor = White, focusedTextColor = White, unfocusedTextColor = White,
                    focusedLabelColor = White, unfocusedLabelColor = White.copy(alpha = 0.7f)
                ),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            )

            // Location Input
            OutlinedTextField(
                value = location,
                onValueChange = { location = it },
                label = { Text("Location", color = White.copy(alpha = 0.7f)) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = White, unfocusedBorderColor = White.copy(alpha = 0.5f),
                    cursorColor = White, focusedTextColor = White, unfocusedTextColor = White,
                    focusedLabelColor = White, unfocusedLabelColor = White.copy(alpha = 0.7f)
                ),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            )

            // Total Duration Input
            OutlinedTextField(
                value = totalDurationMinutes,
                onValueChange = { newValue ->
                    // Allow only digits
                    totalDurationMinutes = newValue.filter { it.isDigit() }
                },
                label = { Text("Total Duration (minutes)", color = White.copy(alpha = 0.7f)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = White, unfocusedBorderColor = White.copy(alpha = 0.5f),
                    cursorColor = White, focusedTextColor = White, unfocusedTextColor = White,
                    focusedLabelColor = White, unfocusedLabelColor = White.copy(alpha = 0.7f)
                ),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            )

            // Team A Name Input
            OutlinedTextField(
                value = teamAName,
                onValueChange = { teamAName = it },
                label = { Text("Team A Name", color = White.copy(alpha = 0.7f)) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = White, unfocusedBorderColor = White.copy(alpha = 0.5f),
                    cursorColor = White, focusedTextColor = White, unfocusedTextColor = White,
                    focusedLabelColor = White, unfocusedLabelColor = White.copy(alpha = 0.7f)
                ),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            )

            // Team B Name Input
            OutlinedTextField(
                value = teamBName,
                onValueChange = { teamBName = it },
                label = { Text("Team B Name", color = White.copy(alpha = 0.7f)) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = White, unfocusedBorderColor = White.copy(alpha = 0.5f),
                    cursorColor = White, focusedTextColor = White, unfocusedTextColor = White,
                    focusedLabelColor = White, unfocusedLabelColor = White.copy(alpha = 0.7f)
                ),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(24.dp)) // Spacer before the button

            // Start Match Button
            CustomButton(
                text = "Start Match",
                onClick = onStartMatchClick,
                modifier = Modifier.fillMaxWidth(0.6f)
            )

            Spacer(modifier = Modifier.height(16.dp)) // Spacer at the bottom
        }
    }
}

/**
 * Preview for the MatchSetupScreen.
 */
@Preview(showBackground = true, widthDp = 360, heightDp = 640)
@Composable
fun MatchSetupScreenPreview() {
    ScoreKeeperTheme {
        MatchSetupScreen(navController = rememberNavController())
    }
}
