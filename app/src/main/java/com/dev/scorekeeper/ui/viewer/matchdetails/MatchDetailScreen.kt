package com.dev.scorekeeper.ui.viewer.match_details

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import com.dev.scorekeeper.ui.theme.ScoreKeeperTheme
import com.dev.scorekeeper.ui.theme.White // Your custom White color

/**
 * MatchDetailScreen Composable (Placeholder).
 * This screen will display detailed information about a specific match.
 *
 * @param navController The NavController for navigation.
 * @param matchId The ID of the match to display details for.
 */
@Composable
fun MatchDetailScreen(
    navController: NavController,
    matchId: String
    // viewModel: MatchDetailViewModel = hiltViewModel() // Will integrate ViewModel later
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background), // Pure black background
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(16.dp)
        ) {
            Text(
                text = "Match Details",
                color = White,
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            Text(
                text = "Match ID: $matchId",
                color = White.copy(alpha = 0.8f),
                fontSize = 18.sp,
                modifier = Modifier.padding(bottom = 16.dp)
            )
            Text(
                text = "This screen will show live scores, events, team rosters etc.",
                color = White.copy(alpha = 0.6f),
                fontSize = 14.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

/**
 * Preview for the MatchDetailScreen.
 */
@Preview(showBackground = true)
@Composable
fun MatchDetailScreenPreview() {
    ScoreKeeperTheme {
        MatchDetailScreen(navController = rememberNavController(), matchId = "sample_match_id")
    }
}
