package com.dev.scorekeeper.ui.referee

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.dev.scorekeeper.data.model.*
import com.dev.scorekeeper.navigation.AppRoutes
import com.dev.scorekeeper.ui.common.*
import com.dev.scorekeeper.ui.theme.*
import com.dev.scorekeeper.ui.viewer.matchdetails.Scoreboard

private sealed interface Dlg {
    data class Goal(val side: TeamSide) : Dlg
    data object Card : Dlg
    data object Sub : Dlg
    data object Save : Dlg
    data object FixTime : Dlg
    data object Added : Dlg
    data object Edit : Dlg
    data object RevertPhase : Dlg
    data object DeleteMatch : Dlg
    data object CancelMatch : Dlg
    data object EndDraw : Dlg
    data object StopAssisting : Dlg
    data object ExtraTime : Dlg
    data class DeleteEvent(val kind: EventKind, val id: String, val label: String) : Dlg
}

private fun TeamSide.other() = if (this == TeamSide.A) TeamSide.B else TeamSide.A

/** Everything the referee does during a match. Every action can be reverted. */
@Composable
fun MatchControlScreen(navController: NavController, vm: ManageViewModel = hiltViewModel()) {
    val state by vm.state.collectAsState()
    val detail = state.detail
    val context = LocalContext.current
    var dlg by remember { mutableStateOf<Dlg?>(null) }
    val now by rememberNow(active = detail?.match?.status == MatchStatus.LIVE)

    LaunchedEffect(state.message) { state.message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show(); vm.clearMessage() } }

    ScreenScaffold(
        "Match control", { navController.popBackStack() },
        actions = {
            // Escape hatch if penalties were opened by mistake: finish the match as a draw
            if (detail?.match?.status == MatchStatus.PENALTY_SHOOTOUT) {
                Text(
                    "End as draw", color = White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).border(1.dp, White.copy(alpha = 0.7f), RoundedCornerShape(50))
                        .clickable { dlg = Dlg.EndDraw }.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
    ) {
        if (detail == null) {
            if (state.loading) FootballLoading() else Box(Modifier.fillMaxSize(), Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(state.error ?: "Couldn't load", color = GreyText)
                    Spacer(Modifier.height(12.dp)); PrimaryButton("Retry", vm::load, Modifier.width(160.dp), outlined = true)
                }
            }
            return@ScreenScaffold
        }
        // what the match will look like once the waiting (offline) actions are sent
        val m = com.dev.scorekeeper.data.offline.OptimisticMatch.apply(detail.match, state.pending)
        val phaseWaits = com.dev.scorekeeper.data.offline.OptimisticMatch.needsServer(state.pending, vm.matchId)
        val busy = state.busy

        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item { Scoreboard(m, now) }
            item { Text("ID  #${m.matchCode}", color = GreyText, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) }
            if (state.pending.isNotEmpty() || state.rejections.isNotEmpty()) item {
                SyncBanner(state.pending.size, state.syncing, state.rejections, detail.match, onSyncNow = vm::syncNow, onDismissRejections = vm::dismissRejections)
            }

            // ---- phase buttons (referee only)
            if (!state.isOwner) item {
                Text("You are assisting this match. You can log goals, cards, substitutions and saves; the referee controls the clock and the match phases.",
                    color = GreyText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            if (state.isOwner) item { Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PhaseButtons(m, detail.penalties, busy || phaseWaits, vm, onExtraTime = { dlg = Dlg.ExtraTime })
                if (m.status != MatchStatus.CANCELLED) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallButton(revertLabel(m) ?: "Undo phase", Modifier.weight(1f), enabled = revertLabel(m) != null && !busy) { dlg = Dlg.RevertPhase }
                    SmallButton("Fix time", Modifier.weight(1f), enabled = !busy) { dlg = Dlg.FixTime }
                    if (m.period <= 2 && m.status != MatchStatus.FULLTIME_EXTRA && m.status != MatchStatus.PENALTY_SHOOTOUT) SmallButton("Added time", Modifier.weight(1f), enabled = !busy) { dlg = Dlg.Added }
                }
            } }

            // ---- in-play actions
            if (m.status != MatchStatus.UPCOMING && m.status != MatchStatus.FINISHED && m.status != MatchStatus.CANCELLED) item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("MATCH EVENTS")
                    if (m.status == MatchStatus.PENALTY_SHOOTOUT) ShootoutPanel(detail, busy, vm)
                    else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionButton("⚽  Goal\n${m.teamAName}", Modifier.weight(1f), enabled = m.status == MatchStatus.LIVE && !busy) { dlg = Dlg.Goal(TeamSide.A) }
                            ActionButton("⚽  Goal\n${m.teamBName}", Modifier.weight(1f), enabled = m.status == MatchStatus.LIVE && !busy) { dlg = Dlg.Goal(TeamSide.B) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionButton("🟨🟥  Card", Modifier.weight(1f), enabled = !busy) { dlg = Dlg.Card }
                            ActionButton("⇅  Substitution", Modifier.weight(1f), enabled = !busy) { dlg = Dlg.Sub }
                            ActionButton("🧤  Save", Modifier.weight(1f), enabled = m.status == MatchStatus.LIVE && !busy) { dlg = Dlg.Save }
                        }
                        if (m.status != MatchStatus.LIVE) Text("Goals and saves are only recorded while the ball is in play.", color = GreyText, fontSize = 12.sp)
                    }
                }
            }

            // ---- history with revert
            item { SectionLabel("HISTORY  ·  tap ✕ to revert", Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp)) }
            val rows = historyRows(detail)
            // waiting (offline) actions first, newest on top
            items(state.pending.reversed(), key = { "pending-" + it.id }) { op -> PendingRow(describeOp(op, detail.match)) { vm.cancelPending(op.id) } }
            if (rows.isEmpty() && state.pending.isEmpty()) item { Text("Nothing recorded yet.", color = GreyText, fontSize = 14.sp, modifier = Modifier.padding(16.dp)) }
            items(rows, key = { it.key }) { r ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(r.minute, color = GreyText, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(40.dp))
                    Column(Modifier.weight(1f)) {
                        Text(r.title, color = White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(r.team, color = GreyText, fontSize = 12.sp)
                    }
                    Text("✕", color = GreyText, fontSize = 18.sp, modifier = Modifier.clickable { dlg = Dlg.DeleteEvent(r.kind, r.id, r.title) }.padding(8.dp))
                }
            }

            item { com.dev.scorekeeper.ui.viewer.matchdetails.RetentionFooter(detail, now) }

            // ---- manage
            item { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("MANAGE")
                if (state.isOwner) {
                    SmallButton("Players & lineup", Modifier.fillMaxWidth()) { navController.navigate(AppRoutes.Roster.createRoute(m.id)) }
                    SmallButton("Edit match details", Modifier.fillMaxWidth()) { dlg = Dlg.Edit }
                }
                SmallButton("Share match link", Modifier.fillMaxWidth()) {
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"; putExtra(Intent.EXTRA_TEXT, "Follow ${m.teamAName} vs ${m.teamBName} live on ScoreKeeper.\nMatch ID: ${m.matchCode}\nOpen: scorekeeper://match/${m.id}")
                    }, "Share match"))
                }
                if (m.status == MatchStatus.FINISHED) SmallButton(if (state.reportBusy) "Creating report…" else "Match report (PDF)", Modifier.fillMaxWidth(), enabled = !state.reportBusy) {
                    vm.buildReport(context) { file ->
                        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = "application/pdf"; putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(Intent.EXTRA_SUBJECT, "Match report: ${m.matchName}")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }, "Share match report"))
                    }
                }
                if (state.isOwner && m.status == MatchStatus.UPCOMING) SmallButton("Cancel match", Modifier.fillMaxWidth(), danger = true) { dlg = Dlg.CancelMatch }
                if (state.isOwner && (m.status == MatchStatus.UPCOMING || m.status == MatchStatus.CANCELLED)) SmallButton("Delete match", Modifier.fillMaxWidth(), danger = true) { dlg = Dlg.DeleteMatch }
                if (!state.isOwner) SmallButton("Stop assisting this match", Modifier.fillMaxWidth(), danger = true) { dlg = Dlg.StopAssisting }
            } }
            if (state.isOwner) item { AssistantsCard(state.assistantCode, state.assistants, vm, m.matchName) }
        }

        // ---- dialogs
        when (val d = dlg) {
            is Dlg.Goal -> GoalDialog(d.side, detail, vm) { dlg = null }
            Dlg.Card -> CardDialog(detail, vm) { dlg = null }
            Dlg.Sub -> SubDialog(detail, vm) { dlg = null }
            Dlg.Save -> SaveDialog(detail, vm) { dlg = null }
            Dlg.FixTime -> FixTimeDialog(detail.match, vm, now) { dlg = null }
            Dlg.Added -> AddedTimeDialog(detail.match, vm) { dlg = null }
            Dlg.Edit -> EditDialog(detail.match, vm) { dlg = null }
            Dlg.RevertPhase -> AppDialog(revertLabel(detail.match) ?: "Undo", "Undo", { dlg = null }, { dlg = null; vm.run("Reverted") { revertStatus(vm.matchId) } }) {
                Text("The match goes back one step. Events already recorded are kept.", color = GreyText)
            }
            Dlg.CancelMatch -> AppDialog("Cancel this match?", "Cancel match", { dlg = null }, { dlg = null; vm.run("Match cancelled") { cancelMatch(vm.matchId) } }) {
                Text("It stays visible to viewers as “Cancelled”. You can reinstate it later, or delete it.", color = GreyText)
            }
            Dlg.ExtraTime -> ExtraTimeDialog(detail.match, vm) { dlg = null }
            Dlg.StopAssisting -> AppDialog("Stop assisting?", "Stop", { dlg = null }, { dlg = null; vm.leaveAssistant { navController.popBackStack() } }) {
                Text("You will no longer see or log events on this match. You can join again with the assistant code.", color = GreyText)
            }
            Dlg.EndDraw -> AppDialog("End the match as a draw?", "End as draw", { dlg = null }, { dlg = null; vm.run("Match ended as a draw") { finishAsDraw(vm.matchId) } }) {
                Text("Any penalty kicks recorded so far are discarded, and the final result is published as a draw.", color = GreyText)
            }
            Dlg.DeleteMatch -> AppDialog("Delete this match?", "Delete", { dlg = null }, {
                dlg = null; vm.run { deleteMatch(vm.matchId) }; navController.popBackStack()
            }) { Text("This removes the match and its players. It can't be undone.", color = GreyText) }
            is Dlg.DeleteEvent -> AppDialog("Revert “${d.label}”?", "Revert", { dlg = null }, { dlg = null; vm.run("Reverted") { deleteEvent(vm.matchId, d.kind, d.id) } }) {
                Text("It will be removed from the match and the score is corrected.", color = GreyText)
            }
            null -> Unit
        }
    }
}

// ------------------------------------------------------------------ pieces

@Composable private fun SectionLabel(t: String, modifier: Modifier = Modifier) =
    Text(t, color = GreyText, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, modifier = modifier)

@Composable
private fun ActionButton(text: String, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Text(
        text, color = if (enabled) White else GreyDim, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
        modifier = modifier.clip(shape).background(SurfaceDark).border(1.dp, White.copy(alpha = if (enabled) 0.6f else 0.2f), shape)
            .clickable(enabled = enabled, onClick = onClick).padding(vertical = 16.dp, horizontal = 8.dp)
    )
}

@Composable
private fun SmallButton(text: String, modifier: Modifier, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(
        text, color = when { !enabled -> GreyDim; danger -> LiveRed; else -> White }, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1,
        modifier = modifier.clip(shape).border(1.dp, (if (danger) LiveRed else White).copy(alpha = if (enabled) 0.5f else 0.15f), shape)
            .clickable(enabled = enabled, onClick = onClick).padding(vertical = 11.dp, horizontal = 6.dp)
    )
}

private fun revertLabel(m: Match): String? = when {
    m.status == MatchStatus.LIVE && m.period == 1 -> "Undo kick-off"
    m.status == MatchStatus.HALFTIME && m.period >= 3 -> "Undo extra-time break"
    m.status == MatchStatus.HALFTIME -> "Undo half time"
    m.status == MatchStatus.LIVE && m.period == 3 -> "Undo extra time"
    m.status == MatchStatus.LIVE && m.period == 4 -> "Undo ET 2nd half"
    m.status == MatchStatus.LIVE -> "Undo 2nd half"
    m.status == MatchStatus.FULLTIME_EXTRA -> "Undo end of extra time"
    m.status == MatchStatus.FULLTIME_REGULAR -> "Undo full time"
    m.status == MatchStatus.PENALTY_SHOOTOUT -> "Undo penalties"
    m.status == MatchStatus.FINISHED -> "Reopen match"
    else -> null   // upcoming: nothing to undo; cancelled: has its own Reinstate button
}

@Composable
private fun PhaseButtons(m: Match, penalties: List<PenaltyEvent>, busy: Boolean, vm: ManageViewModel, onExtraTime: () -> Unit) {
    fun go(s: MatchStatus, msg: String) = vm.run(msg) { setMatchStatus(vm.matchId, s) }
    when (m.status) {
        MatchStatus.UPCOMING -> PrimaryButton("Kick off", { go(MatchStatus.LIVE, "Kick-off!") }, enabled = !busy)
        MatchStatus.LIVE -> when (m.period) {
            1 -> PrimaryButton("Half time", { go(MatchStatus.HALFTIME, "Half time") }, enabled = !busy)
            2 -> PrimaryButton("Full time", { go(MatchStatus.FULLTIME_REGULAR, "Full time") }, enabled = !busy)
            3 -> PrimaryButton("Extra time: half time", { go(MatchStatus.HALFTIME, "Extra time: half time") }, enabled = !busy)
            else -> PrimaryButton("End extra time", { go(MatchStatus.FULLTIME_EXTRA, "Extra time ended") }, enabled = !busy)
        }
        MatchStatus.HALFTIME ->
            if (m.period >= 3) PrimaryButton("Start extra-time 2nd half", { go(MatchStatus.LIVE, "Extra-time 2nd half started") }, enabled = !busy)
            else PrimaryButton("Start 2nd half", { go(MatchStatus.LIVE, "Second half started") }, enabled = !busy)
        MatchStatus.FULLTIME_REGULAR ->
            if (m.teamAScore == m.teamBScore) DrawPrompt(m, busy,
                onExtraTime = onExtraTime,
                onPenalties = { go(MatchStatus.PENALTY_SHOOTOUT, "Penalty shoot-out") },
                onKeepDraw = { go(MatchStatus.FINISHED, "Result published: draw") })
            else PrimaryButton("Finish match", { go(MatchStatus.FINISHED, "Match finished") }, enabled = !busy)
        MatchStatus.FULLTIME_EXTRA ->
            if (m.teamAScore == m.teamBScore) {
                // normally the app goes straight to penalties; this only shows if a goal was reverted afterwards
                Text("Still level after extra time", color = White, fontSize = 16.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                PrimaryButton("Proceed with penalties", { go(MatchStatus.PENALTY_SHOOTOUT, "Penalty shoot-out") }, enabled = !busy)
            } else PrimaryButton("Finish match", { go(MatchStatus.FINISHED, "Match finished") }, enabled = !busy)
        MatchStatus.PENALTY_SHOOTOUT -> {
            val decided = shootoutState(penalties).decided
            PrimaryButton("Finish match", { go(MatchStatus.FINISHED, "Match finished") }, enabled = decided && !busy)
            if (!decided) Text("Finish unlocks when the shoot-out has a winner.", color = GreyText, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
        MatchStatus.FINISHED -> Text("Match finished", color = GreyText, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        MatchStatus.CANCELLED -> {
            Text("This match was cancelled", color = LiveRed, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            PrimaryButton("Reinstate match", { vm.run("Match reinstated") { revertStatus(vm.matchId) } }, enabled = !busy)
        }
    }
}

/** Shown at full time only when the score is level: play penalties, or stay with the draw and publish. */
@Composable
private fun DrawPrompt(m: Match, busy: Boolean, onExtraTime: () -> Unit, onPenalties: () -> Unit, onKeepDraw: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(SurfaceDark).border(1.dp, White.copy(alpha = 0.6f), shape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("The match ended in a draw", color = White, fontSize = 17.sp, fontWeight = FontWeight.Black)
        Text("${m.teamAName} ${m.teamAScore} – ${m.teamBScore} ${m.teamBName}", color = GreyText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text("Play extra time, go straight to penalties, or keep the draw and publish the result.", color = GreyText, fontSize = 13.sp)
        PrimaryButton("Play extra time", onExtraTime, enabled = !busy)
        PrimaryButton("Proceed with penalties", onPenalties, enabled = !busy, outlined = true)
        PrimaryButton("Keep the draw & publish result", onKeepDraw, enabled = !busy, outlined = true)
    }
}

/** The shoot-out: kick tracker for both teams, whose turn it is, and ✓ / ✕ for the next kick only. */
@Composable
private fun ShootoutPanel(d: MatchDetail, busy: Boolean, vm: ManageViewModel) {
    val m = d.match
    val st = shootoutState(d.penalties)
    var kicker by remember { mutableStateOf("") }
    val nextName = if (st.nextSide == TeamSide.A) m.teamAName else m.teamBName
    val winnerName = st.winner?.let { if (it == TeamSide.A) m.teamAName else m.teamBName }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Penalty shoot-out", color = White, fontSize = 18.sp, fontWeight = FontWeight.Black)
        KickRow(m.teamAName, d.penalties.filter { it.side == TeamSide.A }.sortedBy { it.penaltyShotNumber }.map { it.isGoal }, st.aGoals, maxOf(5, st.aTaken, st.bTaken))
        KickRow(m.teamBName, d.penalties.filter { it.side == TeamSide.B }.sortedBy { it.penaltyShotNumber }.map { it.isGoal }, st.bGoals, maxOf(5, st.aTaken, st.bTaken))

        if (st.decided) {
            val shape = RoundedCornerShape(16.dp)
            Column(Modifier.fillMaxWidth().clip(shape).background(White).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$winnerName win ${maxOf(st.aGoals, st.bGoals)}–${minOf(st.aGoals, st.bGoals)} on penalties", color = Black, fontSize = 16.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
                Text("Use “Finish match” above to publish the result.", color = Black.copy(alpha = 0.65f), fontSize = 12.sp, textAlign = TextAlign.Center)
            }
        } else {
            Text(
                "Next kick: $nextName" + if (st.suddenDeath) "  ·  sudden death" else "  ·  kick ${(if (st.nextSide == TeamSide.A) st.aTaken else st.bTaken) + 1} of 5",
                color = White, fontSize = 15.sp, fontWeight = FontWeight.Bold
            )
            val kickerP = vm.player(st.nextSide, kicker.toIntOrNull())
            val kickerOff = vm.isSentOff(st.nextSide, kicker.toIntOrNull())
            AppField(kicker, { kicker = it.filter(Char::isDigit).take(2) }, "Kicker number (optional)", keyboardType = KeyboardType.Number)
            if (kickerOff) Text("⛔ ${kickerP?.name ?: "#$kicker"} has been sent off and can't take a penalty.", color = LiveRed, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            else if (kicker.isNotBlank()) Text(kickerP?.let { "→ ${it.name}" } ?: "No player #$kicker on the sheet", color = GreyText, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton("✓  Scored", Modifier.weight(1f), enabled = !busy && !kickerOff) {
                    vm.run { addPenaltyKick(vm.matchId, st.nextSide, true, kickerP?.name ?: kicker.takeIf { it.isNotBlank() }?.let { "#$it" }) }; kicker = ""
                }
                ActionButton("✕  Missed", Modifier.weight(1f), enabled = !busy && !kickerOff) {
                    vm.run { addPenaltyKick(vm.matchId, st.nextSide, false, kickerP?.name ?: kicker.takeIf { it.isNotBlank() }?.let { "#$it" }) }; kicker = ""
                }
            }
        }
        Text("Started penalties by mistake? Use “End as draw” at the top right.", color = GreyText, fontSize = 12.sp)
    }
}

@Composable
private fun KickRow(name: String, results: List<Boolean>, goals: Int, slots: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(name, color = White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.width(92.dp))
        (0 until slots).forEach { i ->
            val r = results.getOrNull(i)
            Box(
                Modifier.size(26.dp).clip(CircleShape)
                    .background(if (r == true) White else Color.Transparent)
                    .border(1.5.dp, when (r) { true -> White; false -> LiveRed; null -> White.copy(alpha = 0.3f) }, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                when (r) {
                    true -> Text("✓", color = Black, fontSize = 13.sp, fontWeight = FontWeight.Black)
                    false -> Text("✕", color = LiveRed, fontSize = 13.sp, fontWeight = FontWeight.Black)
                    null -> Unit
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Text("$goals", color = White, fontSize = 20.sp, fontWeight = FontWeight.Black)
    }
}

// ------------------------------------------------------------------ history rows

private data class HRow(val key: String, val kind: EventKind, val id: String, val period: Int, val seconds: Long, val minute: String, val title: String, val team: String)

private fun label(d: MatchDetail, id: String?, name: String?, side: TeamSide): String {
    val p = id?.let { pid -> d.players.firstOrNull { it.id == pid } }
    return when {
        p != null -> "#${p.jerseyNumber} ${p.name}"
        !name.isNullOrBlank() -> name
        else -> "Unknown player"
    }
}

private fun historyRows(d: MatchDetail): List<HRow> {
    fun team(s: TeamSide) = if (s == TeamSide.A) d.match.teamAName else d.match.teamBName
    fun min(s: Long) = "${s / 60 + 1}'"
    val rows = mutableListOf<HRow>()
    d.events.forEach { e ->
        when (e) {
            is GoalEvent -> rows += HRow("g${e.id}", EventKind.GOAL, e.id, e.periodIn(d.match), e.matchTimeSeconds, min(e.matchTimeSeconds),
                "⚽ " + label(d, e.scorerPlayerId, e.playerName, e.side) + (if (e.isOwnGoal) " (own goal)" else "") +
                    (if (e.assistPlayerId != null || !e.assistName.isNullOrBlank()) "  · assist ${label(d, e.assistPlayerId, e.assistName, e.side)}" else ""), team(e.side))
            is CardEvent -> rows += HRow("c${e.id}", EventKind.CARD, e.id, e.periodIn(d.match), e.matchTimeSeconds, min(e.matchTimeSeconds),
                (if (e.cardType == CardType.RED) "🟥 " else "🟨 ") + label(d, e.playerId, e.playerName, e.side) + if (e.isSecondYellow) " (2nd yellow)" else "", team(e.side))
            is SubstitutionEvent -> rows += HRow("s${e.id}", EventKind.SUB, e.id, e.periodIn(d.match), e.matchTimeSeconds, min(e.matchTimeSeconds),
                "⇅ ↑ ${label(d, e.playerInId, e.playerInName, e.side)}  ↓ ${label(d, e.playerOutId, e.playerOutName, e.side)}", team(e.side))
        }
    }
    d.penalties.forEach { pk ->
        rows += HRow("p${pk.id}", EventKind.PENALTY, pk.id, 9, 10_000_000L + pk.penaltyShotNumber * 2L + (if (pk.side == TeamSide.B) 1 else 0), "P${pk.penaltyShotNumber}",
            (if (pk.isGoal) "✓ Scored" else "✕ Missed") + (pk.playerName?.let { " · $it" } ?: ""), team(pk.side))
    }
    d.saves.forEach { s -> rows += HRow("v${s.id}", EventKind.SAVE, s.id, if (s.period in 1..4) s.period else if (s.matchTimeSeconds >= d.match.halfMinutes * 60L) 2 else 1, s.matchTimeSeconds, min(s.matchTimeSeconds), "🧤 Save · " + label(d, s.playerId, s.playerName, s.side), team(s.side)) }
    return rows.sortedWith(compareByDescending<HRow> { it.period }.thenByDescending { it.seconds })
}

// ------------------------------------------------------------------ dialogs

/** Number box that shows which player the number resolves to. */
@Composable
private fun NumberPick(label: String, value: String, onChange: (String) -> Unit, side: TeamSide, vm: ManageViewModel, optional: Boolean = false) {
    AppField(value, { onChange(it.filter(Char::isDigit).take(2)) }, label, keyboardType = KeyboardType.Number)
    val n = value.toIntOrNull()
    val p = vm.player(side, n)
    val off = vm.isSentOff(side, n)
    val text = when {
        value.isBlank() -> if (optional) "Optional" else "Enter the jersey number"
        off -> "⛔ ${p?.name ?: "#$n"} has been sent off and can't take part."
        p != null -> "→ ${p.name}  (${p.position})"
        else -> "No player #$n on the sheet. It will be logged as #$n."
    }
    Text(text, color = if (off) LiveRed else if (p != null) White else GreyText, fontSize = 12.sp, fontWeight = if (off) FontWeight.Bold else FontWeight.Normal)
}

private fun nameOf(p: Player?, n: Int?): String? = p?.name ?: n?.let { "#$it" }

@Composable
private fun GoalDialog(side: TeamSide, d: MatchDetail, vm: ManageViewModel, onClose: () -> Unit) {
    var scorer by remember { mutableStateOf("") }
    var assist by remember { mutableStateOf("") }
    var own by remember { mutableStateOf(false) }
    val credited = d.match.let { if (side == TeamSide.A) it.teamAName else it.teamBName }
    val scorerSide = if (own) side.other() else side
    val blocked = vm.isSentOff(scorerSide, scorer.toIntOrNull()) || (!own && vm.isSentOff(side, assist.toIntOrNull()))
    AppDialog("Goal for $credited", "Add goal", onClose, {
        val sn = scorer.toIntOrNull(); val an = assist.toIntOrNull()
        val sp = vm.player(scorerSide, sn); val ap = if (own) null else vm.player(side, an)
        vm.run("Goal!") { addGoal(vm.matchId, side, sp?.id, nameOf(sp, sn), ap?.id, nameOf(ap, an), own) }
        onClose()
    }, confirmEnabled = !blocked) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SwitchRow("Own goal", own) { own = it }
            NumberPick(if (own) "Scorer (opponent) number" else "Scorer number", scorer, { scorer = it }, scorerSide, vm, optional = true)
            if (!own) NumberPick("Assist number", assist, { assist = it }, side, vm, optional = true)
        }
    }
}

@Composable
private fun CardDialog(d: MatchDetail, vm: ManageViewModel, onClose: () -> Unit) {
    var side by remember { mutableStateOf(TeamSide.A) }
    var red by remember { mutableStateOf(false) }
    var num by remember { mutableStateOf("") }
    AppDialog("Show a card", "Show card", onClose, {
        val n = num.toIntOrNull(); val p = vm.player(side, n)
        vm.run(if (red) "Red card" else "Yellow card") { addCard(vm.matchId, side, if (red) CardType.RED else CardType.YELLOW, p?.id, nameOf(p, n)) }
        onClose()
    }, confirmEnabled = num.isNotBlank() && !vm.isSentOff(side, num.toIntOrNull())) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SlidingToggle(listOf(d.match.teamAName, d.match.teamBName), if (side == TeamSide.A) 0 else 1, { side = if (it == 0) TeamSide.A else TeamSide.B }, Modifier.fillMaxWidth())
            SlidingToggle(listOf("Yellow", "Red"), if (red) 1 else 0, { red = it == 1 }, Modifier.fillMaxWidth())
            NumberPick("Player number", num, { num = it }, side, vm)
            Text("A second yellow automatically becomes a red.", color = GreyText, fontSize = 12.sp)
        }
    }
}

@Composable
private fun SubDialog(d: MatchDetail, vm: ManageViewModel, onClose: () -> Unit) {
    var side by remember { mutableStateOf(TeamSide.A) }
    var off by remember { mutableStateOf("") }
    var on by remember { mutableStateOf("") }
    AppDialog("Substitution", "Confirm", onClose, {
        val offN = off.toIntOrNull(); val onN = on.toIntOrNull()
        val offP = vm.player(side, offN); val onP = vm.player(side, onN)
        vm.run("Substitution made") { addSubstitution(vm.matchId, side, onP?.id, nameOf(onP, onN) ?: "", offP?.id, nameOf(offP, offN) ?: "") }
        onClose()
    }, confirmEnabled = off.isNotBlank() && on.isNotBlank() && !vm.isSentOff(side, off.toIntOrNull()) && !vm.isSentOff(side, on.toIntOrNull())) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SlidingToggle(listOf(d.match.teamAName, d.match.teamBName), if (side == TeamSide.A) 0 else 1, { side = if (it == 0) TeamSide.A else TeamSide.B }, Modifier.fillMaxWidth())
            NumberPick("Player OFF (number)", off, { off = it }, side, vm)
            NumberPick("Player ON (number)", on, { on = it }, side, vm)
        }
    }
}

@Composable
private fun SaveDialog(d: MatchDetail, vm: ManageViewModel, onClose: () -> Unit) {
    var side by remember { mutableStateOf(TeamSide.A) }
    var num by remember { mutableStateOf("") }
    // pre-fill with the keeper of the team that made the save
    LaunchedEffect(side) { num = d.players.firstOrNull { it.side == side && it.position == "GK" && !it.isSubstitute }?.jerseyNumber?.toString() ?: "" }
    AppDialog("Goalkeeper save", "Add save", onClose, {
        val n = num.toIntOrNull(); val p = vm.player(side, n)
        vm.run("Save recorded") { addSave(vm.matchId, side, p?.id, nameOf(p, n)) }
        onClose()
    }, confirmEnabled = num.isNotBlank() && !vm.isSentOff(side, num.toIntOrNull())) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SlidingToggle(listOf(d.match.teamAName, d.match.teamBName), if (side == TeamSide.A) 0 else 1, { side = if (it == 0) TeamSide.A else TeamSide.B }, Modifier.fillMaxWidth())
            NumberPick("Keeper number", num, { num = it }, side, vm)
        }
    }
}

@Composable
private fun FixTimeDialog(m: Match, vm: ManageViewModel, now: kotlinx.datetime.Instant, onClose: () -> Unit) {
    val current = m.elapsedSeconds(now) / 60
    var minutes by remember { mutableStateOf(current.toString()) }
    AppDialog("Fix match time", "Set time", onClose, {
        vm.run("Clock updated") { setClock(vm.matchId, (minutes.toLongOrNull() ?: 0L) * 60) }; onClose()
    }, confirmEnabled = minutes.isNotBlank()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Use this to correct a late kick-off or a wrong clock. It keeps running if it was running.", color = GreyText, fontSize = 13.sp)
            AppField(minutes, { minutes = it.filter(Char::isDigit).take(3) }, "Minutes played", keyboardType = KeyboardType.Number)
        }
    }
}

@Composable
private fun AddedTimeDialog(m: Match, vm: ManageViewModel, onClose: () -> Unit) {
    var half by remember { mutableStateOf(if (m.period >= 2 || m.status == MatchStatus.FULLTIME_REGULAR) 2 else 1) }
    var mins by remember { mutableStateOf(((if (half == 1) m.halftimeExtraTimeSeconds else m.fulltimeExtraTimeSeconds) / 60).toString()) }
    val n = mins.toIntOrNull()
    AppDialog("Added time", "Set", onClose, {
        vm.run("Added time: +$mins min") { setExtraTime(vm.matchId, half, (n ?: 0) * 60L) }; onClose()
    }, confirmEnabled = n != null && n in 0..15) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SlidingToggle(listOf("1st half", "2nd half"), half - 1, { half = it + 1 }, Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(1, 2, 3, 5, 10, 15).forEach { k ->
                    Text("+$k", color = if (mins == "$k") Black else White, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (mins == "$k") White else Black)
                            .border(1.dp, White.copy(alpha = 0.5f), RoundedCornerShape(50)).clickable { mins = "$k" }.padding(vertical = 8.dp))
                }
            }
            AppField(mins, { mins = it.filter(Char::isDigit).take(2) }, "Minutes added (0–15)", keyboardType = KeyboardType.Number)
            if (n != null && n > 15) Text("Added time can be at most 15 minutes.", color = LiveRed, fontSize = 12.sp)
        }
    }
}

/** Asks the referee for the length of each extra-time half (15 + 15 by default, or any x + x). */
@Composable
private fun ExtraTimeDialog(m: Match, vm: ManageViewModel, onClose: () -> Unit) {
    var mins by remember { mutableStateOf("15") }
    val n = mins.toIntOrNull()
    val valid = n != null && n in 1..30
    AppDialog("Play extra time", "Start extra time", onClose, {
        vm.run("Extra time: $mins + $mins minutes") { startExtraTime(vm.matchId, n!!) }; onClose()
    }, confirmEnabled = valid) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Minutes in each half of extra time", color = GreyText, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(5, 10, 15).forEach { k ->
                    Text("$k + $k", color = if (mins == "$k") Black else White, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (mins == "$k") White else Black)
                            .border(1.dp, White.copy(alpha = 0.5f), RoundedCornerShape(50)).clickable { mins = "$k" }.padding(vertical = 8.dp))
                }
            }
            AppField(mins, { mins = it.filter(Char::isDigit).take(2) }, "Minutes per half (1–30)", keyboardType = KeyboardType.Number)
            if (valid) Text(
                "$n + $n = ${n!! * 2} minutes. The clock continues from ${m.totalDurationMinutes}'. If the score is still level afterwards, the match goes straight to penalties.",
                color = GreyText, fontSize = 12.sp
            )
            else Text("Enter 1 to 30 minutes.", color = LiveRed, fontSize = 12.sp)
        }
    }
}

@Composable
private fun EditDialog(m: Match, vm: ManageViewModel, onClose: () -> Unit) {
    var name by remember { mutableStateOf(m.matchName) }
    var venue by remember { mutableStateOf(m.location) }
    var a by remember { mutableStateOf(m.teamAName) }
    var b by remember { mutableStateOf(m.teamBName) }
    var fa by remember { mutableStateOf(m.teamAFormation) }
    var fb by remember { mutableStateOf(m.teamBFormation) }
    var kickoff by remember { mutableStateOf(m.kickoffAt) }
    AppDialog("Edit match", "Save", onClose, {
        vm.run("Match updated") {
            updateMatch(vm.matchId, name.trim(), venue.trim(), a.trim(), b.trim(), fa, fb)
            if (kickoff != m.kickoffAt) setKickoff(vm.matchId, kickoff)
        }; onClose()
    }, confirmEnabled = name.isNotBlank() && a.isNotBlank() && b.isNotBlank()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppField(name, { name = it }, "Match name"); AppField(venue, { venue = it }, "Venue")
            AppField(a, { a = it }, "Team A"); AppField(b, { b = it }, "Team B")
            if (m.status == MatchStatus.UPCOMING) {
                com.dev.scorekeeper.ui.common.KickoffField(kickoff, { kickoff = it })
                FormationPicker(a, fa) { fa = it }
                FormationPicker(b, fb) { fb = it }
            } else Text("Formations are locked once the match starts.", color = GreyText, fontSize = 12.sp)
        }
    }
}


// ------------------------------------------------------------------ assistant referees

@Composable
private fun AssistantsCard(code: String?, assistants: List<Assistant>, vm: ManageViewModel, matchName: String) {
    val context = LocalContext.current
    var confirmNew by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Assistant?>(null) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()
        .clip(RoundedCornerShape(16.dp)).background(SurfaceDark).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("ASSISTANT REFEREES")
        Text("Another referee can log goals, cards, substitutions and saves on this match with this code. They can't change the clock, phases, lineup or settings.",
            color = GreyText, fontSize = 12.sp)
        Text(code ?: "······", color = White, fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = 6.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton("Share code", Modifier.weight(1f), enabled = code != null) {
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "Assist me at \"$matchName\" on ScoreKeeper: log in, open the menu, choose Host a match, tap “Assist a match” and enter the code $code")
                }, "Share assistant code"))
            }
            SmallButton("New code", Modifier.weight(1f)) { confirmNew = true }
        }
        if (assistants.isEmpty()) Text("No assistants yet.", color = GreyText, fontSize = 13.sp)
        assistants.forEach { a ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(a.email ?: "Assistant", color = White, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1)
                Text("Remove", color = LiveRed, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { removing = a }.padding(8.dp))
            }
        }
    }
    if (confirmNew) AppDialog("Make a new code?", "New code", { confirmNew = false }, { confirmNew = false; vm.newAssistantCode() }) {
        Text("The old code stops working for new people. Assistants who already joined stay until you remove them.", color = GreyText)
    }
    removing?.let { a ->
        AppDialog("Remove ${a.email ?: "this assistant"}?", "Remove", { removing = null }, { removing = null; vm.removeAssistant(a.userId) }) {
            Text("They can no longer see or log events on this match.", color = GreyText)
        }
    }
}
