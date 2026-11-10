package com.dev.scorekeeper.ui.referee.matchsetup

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.dev.scorekeeper.navigation.AppRoutes
import com.dev.scorekeeper.data.model.Formation
import com.dev.scorekeeper.ui.common.AppField
import com.dev.scorekeeper.ui.common.FormationPicker
import com.dev.scorekeeper.ui.common.PrimaryButton
import com.dev.scorekeeper.ui.common.ScreenScaffold
import com.dev.scorekeeper.ui.referee.SetupViewModel
import com.dev.scorekeeper.ui.theme.GreyText
import com.dev.scorekeeper.ui.theme.LiveRed

/** Step 1 of hosting: a match is always between exactly two teams. Players are added in step 2. */
@Composable
fun MatchSetupScreen(navController: NavController, vm: SetupViewModel = hiltViewModel()) {
    var name by remember { mutableStateOf("") }
    var venue by remember { mutableStateOf("") }
    var half by remember { mutableStateOf("45") }
    var teamA by remember { mutableStateOf("") }
    var teamB by remember { mutableStateOf("") }
    var formA by remember { mutableStateOf(Formation.DEFAULT) }
    var formB by remember { mutableStateOf(Formation.DEFAULT) }
    var kickoff by remember { mutableStateOf<kotlinx.datetime.Instant?>(null) }
    val busy by vm.busy.collectAsState()
    val error by vm.error.collectAsState()
    val context = LocalContext.current

    val halfN = half.toIntOrNull()
    val valid = name.isNotBlank() && teamA.isNotBlank() && teamB.isNotBlank() &&
        !teamA.trim().equals(teamB.trim(), ignoreCase = true) && halfN != null && halfN in 5..60

    ScreenScaffold("Host a match", { navController.popBackStack() }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Match details", color = GreyText, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            AppField(name, { name = it }, "Match name (e.g. City League Final)")
            AppField(venue, { venue = it }, "Venue")
            AppField(half, { half = it.filter(Char::isDigit).take(2) }, "Half length (min)", keyboardType = KeyboardType.Number)
            com.dev.scorekeeper.ui.common.KickoffField(kickoff, { kickoff = it })
            Text("Teams (exactly two)", color = GreyText, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, modifier = Modifier.padding(top = 8.dp))
            AppField(teamA, { teamA = it }, "Team A")
            AppField(teamB, { teamB = it }, "Team B")

            Text("Formations", color = GreyText, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, modifier = Modifier.padding(top = 8.dp))
            Text("Pick the number of players, then the formation. Do this before the match starts.", color = GreyText, fontSize = 13.sp)
            FormationPicker(teamA.ifBlank { "Team A" }, formA) { formA = it }
            FormationPicker(teamB.ifBlank { "Team B" }, formB) { formB = it }
            error?.let { Text(it, color = LiveRed, fontSize = 13.sp) }
            Spacer(Modifier.height(4.dp))
            PrimaryButton(
                if (busy) "Creating…" else "Create match & add players",
                onClick = {
                    vm.create(name, venue, halfN!!, teamA, teamB, formA, formB, kickoff) { id ->
                        Toast.makeText(context, "Match created", Toast.LENGTH_SHORT).show()
                        navController.navigate(AppRoutes.Roster.createRoute(id)) {
                            popUpTo(AppRoutes.MatchSetup.route) { inclusive = true }
                        }
                    }
                },
                enabled = valid && !busy
            )
            Text("You can add players next, by hand or by sharing a join link.", color = GreyText, fontSize = 13.sp)
        }
    }
}
