package com.dev.scorekeeper.ui.referee

import android.content.Intent
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.dev.scorekeeper.data.model.MatchDetail
import com.dev.scorekeeper.data.model.Player
import com.dev.scorekeeper.data.model.PlayerPosition
import com.dev.scorekeeper.data.model.TeamSide
import com.dev.scorekeeper.navigation.AppRoutes
import com.dev.scorekeeper.ui.common.*
import com.dev.scorekeeper.ui.theme.*
import kotlinx.coroutines.launch

/** Roster management: add players by hand (photo, team, number, position) or share a join link. */
@Composable
fun RosterScreen(navController: NavController, vm: ManageViewModel = hiltViewModel()) {
    val state by vm.state.collectAsState()
    val detail = state.detail
    val context = LocalContext.current
    var side by rememberSaveable { mutableStateOf(TeamSide.A) }
    var adding by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) { state.message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show(); vm.clearMessage() } }

    ScreenScaffold("Players", { navController.popBackStack() }) {
        if (detail == null) {
            if (state.loading) FootballLoading() else Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(state.error ?: "Couldn't load", color = GreyText, textAlign = TextAlign.Center)
                    PrimaryButton("Retry", vm::load, Modifier.width(160.dp), outlined = true)
                }
            }
            return@ScreenScaffold
        }
        val m = detail.match
        val team = if (side == TeamSide.A) m.teamAName else m.teamBName
        val players = detail.players.filter { it.side == side }.sortedWith(compareBy({ it.isSubstitute }, { it.jerseyNumber }))
        val starters = players.count { !it.isSubstitute }
        val formation = if (side == TeamSide.A) m.teamAFormation else m.teamBFormation
        val needed = com.dev.scorekeeper.data.model.Formation.players(formation)

        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { JoinCard(vm, m.teamAName, m.teamBName, state.joinCode) }
            item {
                SlidingToggle(listOf(m.teamAName, m.teamBName), if (side == TeamSide.A) 0 else 1, { side = if (it == 0) TeamSide.A else TeamSide.B },
                    Modifier.fillMaxWidth().padding(top = 6.dp))
            }
            item {
                Text("$team · $formation · $starters/$needed starters · ${players.size - starters} subs", color = GreyText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 4.dp))
            }
            if (players.isEmpty()) item {
                Text("No players yet. Add them here, or share the join link so players can add themselves.", color = GreyText,
                    fontSize = 14.sp, modifier = Modifier.padding(vertical = 16.dp), textAlign = TextAlign.Center)
            }
            items(players, key = { it.id }) { p -> PlayerRow(p) { vm.run("Player removed") { removePlayer(p.id) } } }
            item { PrimaryButton("＋  Add player", { adding = true }, outlined = true) }
            item { PrimaryButton("Edit lineup (drag & drop)", { navController.navigate(AppRoutes.LineupEditor.createRoute(vm.matchId)) }, outlined = true) }
            item { PrimaryButton("Done", { navController.navigate(AppRoutes.LiveMatchControl.createRoute(vm.matchId)) {
                popUpTo(AppRoutes.Roster.route) { inclusive = true } } }) }
        }

        if (adding) AddPlayerDialog(detail, side, vm) { adding = false }
    }
}

@Composable
private fun JoinCard(vm: ManageViewModel, teamA: String, teamB: String, code: String?) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(SurfaceDark)
            .border(1.dp, White.copy(alpha = 0.6f), RoundedCornerShape(18.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Players can join themselves", color = White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
        Text("Share the link. They pick a team, number, position and photo.", color = GreyText, fontSize = 13.sp)
        if (code != null) {
            Text(code, color = White, fontSize = 30.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace, letterSpacing = 6.sp,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            PrimaryButton("Share join link", {
                val text = "Join my match $teamA vs $teamB on ScoreKeeper.\nCode: $code\nOpen: scorekeeper://join/$code"
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }, "Share join link"))
            })
        } else Text("Loading code…", color = GreyText, fontSize = 13.sp)
    }
}

@Composable
private fun PlayerRow(p: Player, onRemove: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(SurfaceDark).border(1.dp, White.copy(alpha = 0.25f), RoundedCornerShape(14.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PlayerAvatar(p.photoUrl, p.name, 42.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("${p.jerseyNumber}  ${p.name}" + if (p.isCaptain) "  (c)" else "", color = White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(
                (p.pos?.label ?: p.position) + (if (p.isSubstitute) " · Sub" else "") + (if (p.joinedVia == "link") " · joined by link" else ""),
                color = GreyText, fontSize = 12.sp
            )
        }
        Text("✕", color = GreyText, fontSize = 18.sp, modifier = Modifier.clickable { confirm = true }.padding(8.dp))
    }
    if (confirm) AppDialog("Remove ${p.name}?", "Remove", { confirm = false }, { confirm = false; onRemove() }) {
        Text("They will be taken off the team sheet.", color = GreyText)
    }
}

@Composable
private fun AddPlayerDialog(detail: MatchDetail, defaultSide: TeamSide, vm: ManageViewModel, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var side by remember { mutableStateOf(defaultSide) }
    var name by remember { mutableStateOf("") }
    var number by remember { mutableStateOf("") }
    var position by remember { mutableStateOf<PlayerPosition?>(null) }
    var sub by remember { mutableStateOf(false) }
    var captain by remember { mutableStateOf(false) }
    var photo by remember { mutableStateOf<ByteArray?>(null) }
    var saving by remember { mutableStateOf(false) }
    val pick = rememberPhotoPicker { photo = it }
    val n = number.toIntOrNull()
    val taken = n != null && detail.players.any { it.side == side && it.jerseyNumber == n }
    val valid = name.isNotBlank() && n != null && n in 1..99 && !taken && position != null

    AppDialog("Add player", if (saving) "Saving…" else "Add", onClose, confirmEnabled = valid && !saving, onConfirm = {
        scope.launch {
            saving = true
            val url = photo?.let { vm.upload(it) }
            if (photo != null && url == null) { saving = false; return@launch }   // upload failed: keep the dialog open, message already shown
            vm.run("Player added") { addPlayer(vm.matchId, side, name.trim(), n!!, position!!.code, url, sub, captain) }
            saving = false; onClose()
        }
    }) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).clickable(onClick = pick), contentAlignment = Alignment.BottomEnd) {
                val bmp = remember(photo) { photo?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }
                if (bmp != null) androidx.compose.foundation.Image(bmp.asImageBitmap(), "Photo", contentScale = ContentScale.Crop,
                    modifier = Modifier.size(84.dp).clip(CircleShape).border(1.dp, White.copy(alpha = 0.6f), CircleShape))
                else DefaultAvatar(84.dp)
                Text("＋", color = Black, fontWeight = FontWeight.Black, modifier = Modifier.clip(CircleShape).background(White).padding(horizontal = 7.dp, vertical = 1.dp))
            }
            Text("Tap to add a photo", color = GreyText, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
            SlidingToggle(listOf(detail.match.teamAName, detail.match.teamBName), if (side == TeamSide.A) 0 else 1, { side = if (it == 0) TeamSide.A else TeamSide.B }, Modifier.fillMaxWidth())
            AppField(name, { name = it }, "Player name")
            AppField(number, { number = it.filter(Char::isDigit).take(2) }, "Jersey number", keyboardType = KeyboardType.Number)
            if (taken) Text("Number $n is already used in this team.", color = LiveRed, fontSize = 12.sp)
            DropdownField("Position", position?.let { "${it.code} · ${it.label}" } ?: "", PlayerPosition.values().toList(), { "${it.code} · ${it.label}" }, { position = it })
            SwitchRow("Substitute (not starting)", sub) { sub = it }
            SwitchRow("Captain", captain) { captain = it }
        }
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = White, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(checked, onChange, colors = SwitchDefaults.colors(checkedThumbColor = Black, checkedTrackColor = White,
            uncheckedThumbColor = White, uncheckedTrackColor = Black, uncheckedBorderColor = GreyText))
    }
}
