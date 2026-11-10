package com.dev.scorekeeper.ui.referee

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.dev.scorekeeper.data.model.MatchStatus
import com.dev.scorekeeper.navigation.AppRoutes
import com.dev.scorekeeper.ui.common.FootballLoading
import com.dev.scorekeeper.ui.common.PrimaryButton
import com.dev.scorekeeper.ui.common.ScreenScaffold
import com.dev.scorekeeper.ui.common.rememberNow
import com.dev.scorekeeper.ui.theme.GreyText
import com.dev.scorekeeper.ui.viewer.MatchCard

/** Referee home: "Host a new match" on top, then the referee's own matches. */
@Composable
fun RefereeDashboardScreen(navController: NavController, vm: DashboardViewModel = hiltViewModel()) {
    val state by vm.state.collectAsState()
    val now by rememberNow(active = state.matches.any { it.status == MatchStatus.LIVE })
    var assisting by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (assisting) AssistDialog(vm, onClose = { assisting = false }, onJoined = { id ->
        assisting = false; navController.navigate(AppRoutes.LiveMatchControl.createRoute(id))
    })

    ScreenScaffold(if (state.isAdmin) "Admin · all matches" else "Referee", { navController.popBackStack() }) {
        when {
            !state.loggedIn -> Column(
                Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Log in to host matches", color = GreyText, fontSize = 16.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                PrimaryButton("Log in", { navController.navigate(AppRoutes.Auth.route) })
            }
            else -> Box(Modifier.fillMaxSize()) { LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 176.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Text(if (state.isAdmin) "ALL MATCHES" else "MY MATCHES", color = GreyText, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp,
                        modifier = Modifier.padding(start = 4.dp, top = 8.dp))
                }
                when {
                    state.loading -> item { Box(Modifier.fillMaxWidth().height(200.dp)) { FootballLoading() } }
                    state.error != null && state.matches.isEmpty() -> item {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp)) {
                            Text(state.error!!, color = GreyText, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(12.dp))
                            PrimaryButton("Retry", vm::load, Modifier.width(160.dp), outlined = true)
                        }
                    }
                    state.matches.isEmpty() -> item {
                        Text("You haven't hosted or assisted a match yet.", color = GreyText, fontSize = 15.sp,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), textAlign = TextAlign.Center)
                    }
                    else -> items(state.matches, key = { it.id }) { m ->
                        Column {
                            if (!state.isAdmin && m.refereeId != vm.userId) Text("ASSISTANT REFEREE", color = GreyText, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp))
                            MatchCard(m, now) { navController.navigate(AppRoutes.LiveMatchControl.createRoute(m.id)) }
                        }
                    }
                }
            }
                // Host button pinned to the bottom, within thumb reach
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()
                        .background(com.dev.scorekeeper.ui.theme.Black).padding(horizontal = 16.dp, vertical = 14.dp)
                ) { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton("＋  Host a new match", { navController.navigate(AppRoutes.MatchSetup.route) })
                    PrimaryButton("Assist a match (enter code)", { assisting = true }, outlined = true)
                } }
            }
        }
    }
}


@androidx.compose.runtime.Composable
private fun AssistDialog(vm: DashboardViewModel, onClose: () -> Unit, onJoined: (String) -> Unit) {
    var code by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    val busy by vm.assistBusy.collectAsState()
    val error by vm.assistError.collectAsState()
    com.dev.scorekeeper.ui.common.AppDialog(
        "Assist a match", if (busy) "Joining…" else "Join", { vm.clearAssistError(); onClose() },
        { vm.joinAsAssistant(code, onJoined) }, confirmEnabled = code.trim().length >= 6 && !busy
    ) {
        Text("Enter the 6-character code the referee shared with you.", color = GreyText, fontSize = 13.sp)
        com.dev.scorekeeper.ui.common.AppField(code, { code = it.uppercase().take(8); vm.clearAssistError() }, "Assistant code")
        error?.let { Text(it, color = com.dev.scorekeeper.ui.theme.LiveRed, fontSize = 13.sp) }
    }
}
