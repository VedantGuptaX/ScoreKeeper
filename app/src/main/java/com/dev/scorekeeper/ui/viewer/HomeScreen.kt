package com.dev.scorekeeper.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import com.dev.scorekeeper.data.model.Match // Will be created soon
import com.dev.scorekeeper.navigation.AppRoutes
import com.dev.scorekeeper.ui.common.BlinkingLiveIndicator // Will be created soon
import com.dev.scorekeeper.ui.theme.ScoreKeeperTheme // Your app's theme
import com.dev.scorekeeper.ui.theme.White // Your custom White color from Color.kt

/**
 * HomeScreen is the main screen for viewers, displaying a list of live and upcoming matches.
 * Each match is shown as a full-screen card.
 *
 * @param navController The NavController for navigation actions.
 * @param homeViewModel The ViewModel responsible for providing match data. (Will integrate later)
 */
@Composable
fun HomeScreen(
    navController: NavController,
    // homeViewModel: HomeViewModel = hiltViewModel() // Will integrate Hilt later
) {
    // For now, we'll use dummy data. Later, this will come from the HomeViewModel
    // which will fetch data from Firebase.
    val dummyMatches = listOf(
        Match(
            matchId = "match_1",
            matchName = "School Championship Final",
            location = "Main Stadium",
            totalMatchDurationMinutes = 90,
            currentMatchTimeSeconds = 3600, // 60 minutes
            status = "LIVE",
            teamA = Match.TeamStatus(id = "teamA_1", name = "Eagles", logoUrl = "", score = 2, penaltyScore = 0),
            teamB = Match.TeamStatus(id = "teamB_1", name = "Sharks", logoUrl = "", score = 1, penaltyScore = 0),
            halftimeExtraTimeSeconds = 0, fulltimeExtraTimeSeconds = 0, penaltyShootoutTotalShots = 0,
            currentPenaltyRound = 0
        ),
        Match(
            matchId = "match_2",
            matchName = "Junior League Match",
            location = "Field B",
            totalMatchDurationMinutes = 60,
            currentMatchTimeSeconds = 0,
            status = "UPCOMING",
            teamA = Match.TeamStatus(id = "teamA_2", name = "Wolves", logoUrl = "", score = 0, penaltyScore = 0),
            teamB = Match.TeamStatus(id = "teamB_2", name = "Bears", logoUrl = "", score = 0, penaltyScore = 0),
            halftimeExtraTimeSeconds = 0, fulltimeExtraTimeSeconds = 0, penaltyShootoutTotalShots = 0,
            currentPenaltyRound = 0
        ),
        Match(
            matchId = "match_3",
            matchName = "Friendly Exhibition",
            location = "Community Park",
            totalMatchDurationMinutes = 70,
            currentMatchTimeSeconds = 4200, // 70 minutes (full time)
            status = "FINISHED",
            teamA = Match.TeamStatus(id = "teamA_3", name = "Stars", logoUrl = "", score = 3, penaltyScore = 0),
            teamB = Match.TeamStatus(id = "teamB_3", name = "Comets", logoUrl = "", score = 3, penaltyScore = 0),
            halftimeExtraTimeSeconds = 0, fulltimeExtraTimeSeconds = 0, penaltyShootoutTotalShots = 5,
            currentPenaltyRound = 5 // Assuming penalties are done or not applicable
        ),
        Match(
            matchId = "match_4",
            matchName = "District Semifinal",
            location = "City Arena",
            totalMatchDurationMinutes = 90,
            currentMatchTimeSeconds = 2700, //45 minutes (half time)
            status = "HALFTIME",
            teamA = Match.TeamStatus(id = "teamA_4", name = "Lions", logoUrl = "", score = 1, penaltyScore = 0),
            teamB = Match.TeamStatus(id = "teamB_4", name = "Tigers", logoUrl = "", score = 1, penaltyScore = 0),
            halftimeExtraTimeSeconds = 0, fulltimeExtraTimeSeconds = 0, penaltyShootoutTotalShots = 0,
            currentPenaltyRound = 0
        )
    )


    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background) // Pure black background
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Live Matches",
            color = White,
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 16.dp)
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(bottom = 16.dp) // Padding at the bottom for scrolling
        ) {
            items(dummyMatches) { match ->
                MatchCard(match = match, navController = navController)
            }
        }
    }
}

/**
 * Composable for a single match card displayed on the HomeScreen.
 * It's a full-screen width card with match details and a blinking indicator for live matches.
 *
 * @param match The Match data to display.
 * @param navController The NavController for navigation when the card is clicked.
 */
@Composable
fun MatchCard(match: Match, navController: NavController) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp) // Fixed height for consistency
            .clickable {
                // Navigate to MatchDetailsScreen when the card is clicked
                navController.navigate(AppRoutes.MatchDetails.createRoute(match.matchId))
            },
        colors = CardDefaults.cardColors(containerColor = Color.DarkGray.copy(alpha = 0.5f)), // Slightly transparent dark gray
        shape = MaterialTheme.shapes.medium, // Apply rounded corners from theme
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Live Indicator (if match is live)
            if (match.status == "LIVE") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    BlinkingLiveIndicator(modifier = Modifier.padding(bottom = 8.dp)) // Blinking indicator
                }
            } else {
                Spacer(modifier = Modifier.height(30.dp)) // Maintain spacing if no live indicator
            }


            // Match Name and Location
            Text(
                text = match.matchName,
                color = White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(vertical = 4.dp)
            )
            Text(
                text = match.location,
                color = White.copy(alpha = 0.7f),
                fontSize = 16.sp,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Scoreboard Summary
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${match.teamA.name}: ${match.teamA.score}",
                    color = White,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "-",
                    color = White,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "${match.teamB.name}: ${match.teamB.score}",
                    color = White,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Match Status/Time
            Text(
                text = when (match.status) {
                    "LIVE" -> "Live - ${match.currentMatchTimeSeconds / 60} min"
                    "HALFTIME" -> "Half Time"
                    "FULLTIME_REGULAR" -> "Full Time"
                    "PENALTY_SHOOTOUT" -> "Penalties"
                    "FINISHED" -> "Finished"
                    else -> "Upcoming"
                },
                color = if (match.status == "LIVE") Color.Green else White.copy(alpha = 0.8f),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

/**
 * Preview for the HomeScreen.
 * Provides a visual representation of how the screen will look.
 */
@Preview(showBackground = true)
@Composable
fun HomeScreenPreview() {
    ScoreKeeperTheme {
        HomeScreen(navController = rememberNavController())
    }
}
