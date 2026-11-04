package com.dev.scorekeeper.ui.viewer.matchdetails

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.dev.scorekeeper.data.model.CardEvent
import com.dev.scorekeeper.data.model.CardType
import com.dev.scorekeeper.data.model.GoalEvent
import com.dev.scorekeeper.data.model.Match
import com.dev.scorekeeper.data.model.MatchDetail
import com.dev.scorekeeper.data.model.MatchEvent
import com.dev.scorekeeper.data.model.MatchStatus
import com.dev.scorekeeper.data.model.PenaltyEvent
import com.dev.scorekeeper.data.model.SubstitutionEvent
import com.dev.scorekeeper.data.model.periodIn
import com.dev.scorekeeper.data.model.TeamSide
import com.dev.scorekeeper.ui.common.BlinkingLiveIndicator
import com.dev.scorekeeper.ui.common.FootballLoading
import com.dev.scorekeeper.ui.common.TeamBadge
import com.dev.scorekeeper.data.repository.VIEWER_DELAY_SECONDS
import com.dev.scorekeeper.ui.common.rememberNow
import com.dev.scorekeeper.ui.common.statusLabel
import com.dev.scorekeeper.ui.theme.Black
import com.dev.scorekeeper.ui.theme.CardYellow
import com.dev.scorekeeper.ui.theme.GreyDim
import com.dev.scorekeeper.ui.theme.GreyText
import com.dev.scorekeeper.ui.theme.Hairline
import com.dev.scorekeeper.ui.theme.LiveRed
import com.dev.scorekeeper.ui.theme.White

/** Public match page: scoreboard + live timeline (goals, cards, substitutions, penalties). */
@Composable
fun MatchDetailScreen(
    navController: NavController,
    matchId: String,
    viewModel: MatchDetailViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val detail = state.detail
    val now by rememberNow(active = detail?.match?.status == MatchStatus.LIVE, delaySeconds = VIEWER_DELAY_SECONDS)
    var tab by rememberSaveable { mutableIntStateOf(viewModel.initialTab) }

    Column(Modifier.fillMaxSize().background(Black).statusBarsPadding()) {
        // Top bar
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "‹", color = White, fontSize = 32.sp,
                modifier = Modifier.clickable { navController.popBackStack() }.padding(horizontal = 12.dp)
            )
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(detail?.match?.matchName ?: "Match", color = White, fontSize = 19.sp, fontWeight = FontWeight.Black, maxLines = 1)
                detail?.match?.location?.takeIf { it.isNotBlank() }?.let { Text(it, color = GreyText, fontSize = 12.sp, maxLines = 1) }
            }
            if (detail != null) AlertsBell(detail.match, viewModel) else Spacer(Modifier.width(48.dp))
        }

        when {
            detail != null -> {
                Scoreboard(detail.match, now)
                Tabs(tab) { tab = it }
                when (tab) {
                    0 -> Timeline(detail, now)
                    1 -> LineupTab(detail, now, onEditLineup = if (viewModel.isOwner(detail.match.refereeId)) {
                        { navController.navigate(com.dev.scorekeeper.navigation.AppRoutes.LineupEditor.createRoute(detail.match.id)) }
                    } else null)
                    else -> Info(detail, now)
                }
            }
            state.loading -> FootballLoading()
            else -> Centered(state.error ?: "Couldn't load match", "Retry", viewModel::load)
        }
    }
}

// ---------------------------------------------------------------- scoreboard

@Composable
internal fun Scoreboard(match: Match, now: kotlinx.datetime.Instant) {
    val started = match.status != MatchStatus.UPCOMING && match.status != MatchStatus.CANCELLED
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TeamColumn(match.teamAName, Modifier.weight(1f))
        Column(Modifier.weight(1.1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (started) "${match.teamAScore} - ${match.teamBScore}" else "vs",
                color = White, fontSize = if (started) 40.sp else 28.sp, fontWeight = FontWeight.Black
            )
            if (match.hasPenalties && started) {
                Text("(${match.teamAPenaltyScore}) - (${match.teamBPenaltyScore}) pens", color = GreyText, fontSize = 12.sp)
            }
            Spacer(Modifier.height(6.dp))
            when (match.status) {
                MatchStatus.LIVE -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BlinkingLiveIndicator()
                    Text(match.statusLabel(now), color = LiveRed, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                MatchStatus.HALFTIME -> StatusText(if (match.period >= 3) "Extra time · half time" else "Half time")
                MatchStatus.FULLTIME_REGULAR -> StatusText("Full time")
                MatchStatus.FULLTIME_EXTRA -> StatusText("After extra time")
                MatchStatus.PENALTY_SHOOTOUT -> StatusText("Penalty shoot-out")
                MatchStatus.FINISHED -> StatusText(when {
                    match.hasPenalties -> "After extra time · Pens".takeIf { match.extraTimeMinutes > 0 } ?: "Full time · Pens"
                    match.extraTimeMinutes > 0 -> "After extra time"
                    else -> "Full time"
                })
                MatchStatus.UPCOMING -> StatusText("Not started")
                MatchStatus.CANCELLED -> Text("Cancelled", color = LiveRed, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
        TeamColumn(match.teamBName, Modifier.weight(1f))
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
}

@Composable
private fun StatusText(text: String) = Text(text, color = GreyText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)

@Composable
private fun TeamColumn(name: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TeamBadge(name, size = 56.dp)
        Text(name, color = White, fontSize = 16.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, maxLines = 2)
    }
}

@Composable
private fun Tabs(selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        listOf("Timeline", "Lineup", "Info").forEachIndexed { i, label ->
            Column(
                Modifier.weight(1f).clickable { onSelect(i) }.padding(top = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(label, color = if (i == selected) White else GreyText, fontSize = 15.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(2.dp).background(if (i == selected) White else Hairline))
            }
        }
    }
}

// ---------------------------------------------------------------- timeline

@Composable
private fun Timeline(detail: MatchDetail, now: kotlinx.datetime.Instant) {
    val match = detail.match
    fun inPeriods(vararg p: Int) = detail.events.filter { it.periodIn(match) in p }.sortedByDescending { it.matchTimeSeconds }
    val extra = inPeriods(3, 4)
    val second = inPeriods(2)
    val first = inPeriods(1)

    LazyColumn(Modifier.fillMaxSize()) {
        if (detail.events.isEmpty() && detail.penalties.isEmpty()) item {
            Text(
                if (match.status == MatchStatus.UPCOMING) "Match hasn't started yet." else "No events yet.", color = GreyText, fontSize = 15.sp,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp)
            )
        }
        if (detail.penalties.isNotEmpty()) {
            item { PeriodHeader("Penalty shoot-out  ${match.teamAPenaltyScore} - ${match.teamBPenaltyScore}") }
            items(detail.penalties.sortedByDescending { it.penaltyShotNumber }) { PenaltyRow(it); RowLine() }
        }
        if (extra.isNotEmpty()) {
            item { PeriodHeader("Extra time  ${match.extraTimeMinutes} + ${match.extraTimeMinutes}") }
            items(extra) { EventRow(it); RowLine() }
        }
        if (second.isNotEmpty()) {
            item { PeriodHeader("Second half") }
            items(second) { EventRow(it); RowLine() }
        }
        if (first.isNotEmpty()) {
            item { PeriodHeader("First half") }
            items(first) { EventRow(it); RowLine() }
        }
        item { RetentionFooter(detail, now) }
    }
}

/** Thin separator line between timeline rows. */
@Composable
private fun RowLine() = Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(White.copy(alpha = 0.2f)))

@Composable
private fun PeriodHeader(text: String) {
    Text(
        text.uppercase(), color = GreyText, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp,
        modifier = Modifier.fillMaxWidth().background(Hairline.copy(alpha = 0.6f)).padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

/** Home events hug the left, away events the right, minute in the middle. */
@Composable
private fun EventRow(e: MatchEvent) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { if (e.side == TeamSide.A) EventContent(e, Alignment.Start) }
        Text("${e.matchTimeSeconds / 60 + 1}'", color = GreyText, fontSize = 12.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, modifier = Modifier.width(44.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { if (e.side == TeamSide.B) EventContent(e, Alignment.End) }
    }
}

@Composable
private fun EventContent(e: MatchEvent, align: Alignment.Horizontal) {
    val toEnd = align == Alignment.End
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (toEnd) EventText(e, toEnd)
        EventIcon(e)
        if (!toEnd) EventText(e, toEnd)
    }
}

@Composable
private fun EventText(e: MatchEvent, toEnd: Boolean) {
    val (title, sub) = when (e) {
        is GoalEvent -> (e.playerName ?: "Goal") to if (e.isOwnGoal) "Own goal" else "Goal"
        is CardEvent -> (e.playerName ?: "Player") to when {
            e.isSecondYellow -> "Second yellow"
            e.cardType == CardType.RED -> "Red card"
            else -> "Yellow card"
        }
        is SubstitutionEvent -> "↑ ${e.playerInName ?: "—"}" to "↓ ${e.playerOutName ?: "—"}"
    }
    Column(horizontalAlignment = if (toEnd) Alignment.End else Alignment.Start) {
        Text(title, color = White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text(sub, color = GreyText, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun EventIcon(e: MatchEvent) {
    when (e) {
        is GoalEvent -> Text("⚽", fontSize = 18.sp)
        is CardEvent -> Box(Modifier.width(11.dp).height(15.dp).background(if (e.cardType == CardType.RED) LiveRed else CardYellow, RoundedCornerShape(2.dp)))
        is SubstitutionEvent -> Box(Modifier.size(22.dp).background(SubBlue, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
            androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.SwapHoriz, contentDescription = "Substitution", tint = White, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun PenaltyRow(p: PenaltyEvent) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { if (p.side == TeamSide.A) PenaltyContent(p) }
        Text("${p.penaltyShotNumber}", color = GreyText, fontSize = 12.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, modifier = Modifier.width(44.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { if (p.side == TeamSide.B) PenaltyContent(p) }
    }
}

@Composable
private fun PenaltyContent(p: PenaltyEvent) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (p.isGoal) "✓" else "✕", color = if (p.isGoal) White else LiveRed, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(p.playerName ?: if (p.isGoal) "Scored" else "Missed", color = White, fontSize = 14.sp)
    }
}

// ---------------------------------------------------------------- info

@Composable
private fun Info(detail: MatchDetail, now: kotlinx.datetime.Instant) {
    val match = detail.match
    val rows = listOf(
        "Match ID" to match.matchCode.ifBlank { "—" },
        "Match" to match.matchName,
        "Venue" to match.location.ifBlank { "—" },
        "Format" to "2 × ${match.halfMinutes} min",
        "Status" to when (match.status) {
            MatchStatus.UPCOMING -> "Upcoming"; MatchStatus.LIVE -> "Live"; MatchStatus.HALFTIME -> "Half time"
            MatchStatus.FULLTIME_REGULAR -> "Full time"; MatchStatus.FULLTIME_EXTRA -> "After extra time"
            MatchStatus.PENALTY_SHOOTOUT -> "Penalty shoot-out"; MatchStatus.FINISHED -> "Finished"; MatchStatus.CANCELLED -> "Cancelled"
        }
    ) + listOfNotNull(
        match.extraTimeMinutes.takeIf { it > 0 }?.let { "Extra time" to "2 × $it min" },
        match.halftimeExtraTimeSeconds.takeIf { it > 0 }?.let { "1st half added time" to "+${it / 60} min" },
        match.fulltimeExtraTimeSeconds.takeIf { it > 0 }?.let { "2nd half added time" to "+${it / 60} min" }
    )
    Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(top = 8.dp)) {
        rows.forEach { (k, v) ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                Text(k, color = GreyText, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Text(v, color = White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
        }
        RetentionFooter(detail, now)
    }
}

@Composable
private fun Centered(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(text, color = GreyText, fontSize = 15.sp, textAlign = TextAlign.Center)
            if (action != null) {
                Text(action, color = Black, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.background(White, RoundedCornerShape(50)).clickable(onClick = onAction)
                        .padding(horizontal = 20.dp, vertical = 8.dp))
            }
        }
    }
}


// ---------------------------------------------------------------- alerts (push notifications)

/** Bell in the top bar: follow this match or either team to get goal / card / kick-off / full-time alerts. */
@Composable
private fun AlertsBell(match: Match, viewModel: MatchDetailViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val follows by viewModel.follows.collectAsState()
    var open by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Pair<String, String>?>(null) }

    fun toggle(kind: String, target: String) = viewModel.toggleFollow(kind, target) { err ->
        if (err != null) android.widget.Toast.makeText(context, err, android.widget.Toast.LENGTH_LONG).show()
    }
    // Android 13+ asks once for permission to show notifications
    val permission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) android.widget.Toast.makeText(context, "Turn on notifications for ScoreKeeper in Settings to get alerts", android.widget.Toast.LENGTH_LONG).show()
        pending?.let { toggle(it.first, it.second) }; pending = null
    }
    fun choose(kind: String, target: String) {
        open = false
        val needsAsk = android.os.Build.VERSION.SDK_INT >= 33 && !viewModel.following(kind, target, follows) &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (needsAsk) { pending = kind to target; permission.launch(android.Manifest.permission.POST_NOTIFICATIONS) } else toggle(kind, target)
    }

    val any = viewModel.following("match", match.id, follows) ||
        viewModel.following("team", match.teamAName, follows) || viewModel.following("team", match.teamBName, follows)
    Box {
        androidx.compose.material3.IconButton(onClick = { open = true }) {
            androidx.compose.material3.Icon(
                if (any) Icons.Filled.Notifications else Icons.Outlined.NotificationsNone,
                contentDescription = "Alerts", tint = White
            )
        }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(
                Triple("match", match.id, "this match"),
                Triple("team", match.teamAName, match.teamAName),
                Triple("team", match.teamBName, match.teamBName)
            ).forEach { (kind, target, label) ->
                val on = viewModel.following(kind, target, follows)
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text((if (on) "✓ Following " else "Follow ") + label) },
                    onClick = { choose(kind, target) }
                )
            }
        }
    }
}
