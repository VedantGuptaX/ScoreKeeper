package com.dev.scorekeeper.ui.join

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.dev.scorekeeper.data.model.PlayerPosition
import com.dev.scorekeeper.data.model.TeamSide
import com.dev.scorekeeper.navigation.AppRoutes
import com.dev.scorekeeper.ui.common.*
import com.dev.scorekeeper.ui.referee.JoinViewModel
import com.dev.scorekeeper.ui.theme.*

/** For players: enter (or open via link) the referee's code, pick team / number / position / photo, join. */
@Composable
fun JoinMatchScreen(navController: NavController, vm: JoinViewModel = hiltViewModel()) {
    val state by vm.state.collectAsState()
    val leave = { navController.navigate(AppRoutes.Home.route) { popUpTo(AppRoutes.Home.route) { inclusive = true } }; Unit }

    ScreenScaffold("Join a match", { if (state.info != null && !state.joined) vm.back() else navController.popBackStack() }) {
        val info = state.info
        when {
            state.withdrawn -> Column(
                Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("You've withdrawn", color = White, fontSize = 24.sp, fontWeight = FontWeight.Black)
                Text("You've been taken off the team sheet for ${info?.teamA} vs ${info?.teamB}.", color = GreyText, fontSize = 15.sp,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp, bottom = 24.dp))
                PrimaryButton("Done", { leave() })
            }
            state.joined -> {
                var confirm by remember { mutableStateOf(false) }
                Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("✓", color = Black, fontSize = 44.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center,
                        modifier = Modifier.size(96.dp).clip(CircleShape).background(White).padding(top = 16.dp))
                    Spacer(Modifier.height(20.dp))
                    Text("Joined successfully", color = White, fontSize = 24.sp, fontWeight = FontWeight.Black)
                    Text("You're on the team sheet for ${info?.teamA} vs ${info?.teamB}.", color = GreyText, fontSize = 15.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 8.dp, bottom = 24.dp))
                    PrimaryButton("Done", { leave() })
                    Spacer(Modifier.height(12.dp))
                    PrimaryButton(if (state.busy) "Withdrawing…" else "Changed your mind? Withdraw", { confirm = true }, outlined = true, enabled = !state.busy)
                    state.error?.let { Text(it, color = LiveRed, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp)) }
                    Text("You can withdraw until the match starts.", color = GreyText, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                }
                if (confirm) AppDialog("Withdraw from the match?", "Withdraw", { confirm = false }, { confirm = false; vm.withdraw() }) {
                    Text("You'll be removed from the team sheet. You can join again with the same code.", color = GreyText)
                }
            }
            info == null -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Enter the 6-character code the referee shared with you.", color = GreyText, fontSize = 15.sp)
                AppField(state.code, vm::setCode, "Join code")
                state.error?.let { Text(it, color = LiveRed, fontSize = 13.sp) }
                PrimaryButton(if (state.busy) "Checking…" else "Continue", vm::lookup, enabled = state.code.length >= 6 && !state.busy)
            }
            else -> JoinForm(info.matchName, info.teamA, info.teamB, state.busy, state.error) { side, name, number, pos, photo ->
                vm.join(side, name, number, pos, photo)
            }
        }
    }
}

@Composable
private fun JoinForm(
    matchName: String, teamA: String, teamB: String, busy: Boolean, error: String?,
    onJoin: (TeamSide, String, Int, String, ByteArray?) -> Unit
) {
    var side by remember { mutableStateOf(TeamSide.A) }
    var name by remember { mutableStateOf("") }
    var number by remember { mutableStateOf("") }
    var position by remember { mutableStateOf<PlayerPosition?>(null) }
    var photo by remember { mutableStateOf<ByteArray?>(null) }
    val pick = rememberPhotoPicker { photo = it }
    val n = number.toIntOrNull()
    val valid = name.isNotBlank() && n != null && n in 1..99 && position != null

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(matchName, color = White, fontSize = 18.sp, fontWeight = FontWeight.Black)
        Text("Choose your team", color = GreyText, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
        SlidingToggle(listOf(teamA, teamB), if (side == TeamSide.A) 0 else 1, { side = if (it == 0) TeamSide.A else TeamSide.B }, Modifier.fillMaxWidth())
        Box(Modifier.align(Alignment.CenterHorizontally).clickable(onClick = pick), contentAlignment = Alignment.BottomEnd) {
            val bmp = remember(photo) { photo?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }
            if (bmp != null) Image(bmp.asImageBitmap(), "Your photo", contentScale = ContentScale.Crop,
                modifier = Modifier.size(100.dp).clip(CircleShape).border(1.dp, White.copy(alpha = 0.6f), CircleShape))
            else DefaultAvatar(100.dp)
            Text("＋", color = Black, fontWeight = FontWeight.Black, modifier = Modifier.clip(CircleShape).background(White).padding(horizontal = 9.dp, vertical = 2.dp))
        }
        Text("Tap to add your photo", color = GreyText, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
        AppField(name, { name = it }, "Your name")
        AppField(number, { number = it.filter(Char::isDigit).take(2) }, "Jersey number", keyboardType = KeyboardType.Number)
        DropdownField("Position", position?.let { "${it.code} · ${it.label}" } ?: "", PlayerPosition.values().toList(), { "${it.code} · ${it.label}" }, { position = it })
        error?.let { Text(it, color = LiveRed, fontSize = 13.sp) }
        PrimaryButton(if (busy) "Joining…" else "Join match", { onJoin(side, name, n!!, position!!.code, photo) }, enabled = valid && !busy)
    }
}
