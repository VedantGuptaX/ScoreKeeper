package com.dev.scorekeeper.ui.viewer.matchdetails

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.outlined.SportsSoccer
import androidx.compose.material3.Icon
import com.dev.scorekeeper.ui.common.AnimatedScore
import com.dev.scorekeeper.ui.common.MatchProgress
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
    val follow = rememberFollowController(viewModel)
    val follows by viewModel.follows.collectAsState()
    follow.Dialog()   // the "you're following" pop-up

    Column(Modifier.fillMaxSize().background(Black).statusBarsPadding()) {
        // Top bar
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "‹", color = White, fontSize = 32.sp,
                modifier = Modifier.clickable { navController.popBackStack() }.padding(horizontal = 12.dp)
            )
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(detail?.match?.matchName ?: "Match", color = White, fontSize = 17.sp, fontWeight = FontWeight.Black, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                detail?.match?.location?.takeIf { it.isNotBlank() }?.let { Text(it, color = GreyText, fontSize = 12.sp, maxLines = 1) }
            }
            if (detail != null) {
                ShareButton(detail, now)
                AlertsBell(detail.match, viewModel, follow)
            } else Spacer(Modifier.width(48.dp))
        }

        when {
            detail != null -> {
                Scoreboard(detail.match, now, goals = detail.events.filterIsInstance<GoalEvent>(), showDelayNote = true)
                Tabs(tab) { tab = it }
                Box(Modifier.weight(1f)) {
                    // the page slides and fades in the direction of the tab you picked
                    AnimatedContent(
                        targetState = tab,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            val dir = if (targetState > initialState) 1 else -1
                            (slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { dir * it / 5 } + fadeIn(tween(320))) togetherWith
                                (slideOutHorizontally(tween(240, easing = FastOutSlowInEasing)) { -dir * it / 5 } + fadeOut(tween(160)))
                        },
                        label = "detail_tab"
                    ) { t ->
                        when (t) {
                            0 -> Timeline(detail, now)
                            1 -> LineupTab(detail, now, onEditLineup = if (viewModel.isOwner(detail.match.refereeId)) {
                                { navController.navigate(com.dev.scorekeeper.navigation.AppRoutes.LineupEditor.createRoute(detail.match.id)) }
                            } else null,
                                followsPlayer = { name -> viewModel.following("player", name, follows) },
                                onFollowPlayer = { name -> follow.choose("player", name, name) })
                            2 -> StatsTab(detail)
                            else -> Info(detail, now)
                        }
                    }
                }
                RetentionFooter(detail, now, pinned = true)   // always in reach, quiet until the last 24 hours
            }
            state.loading -> FootballLoading()
            else -> Centered(state.error ?: "Couldn't load match", "Retry", viewModel::load)
        }
    }
}

// ---------------------------------------------------------------- scoreboard

@Composable
internal fun Scoreboard(
    match: Match, now: kotlinx.datetime.Instant,
    /** Goals so far; when given, scorers are listed under each team. */
    goals: List<GoalEvent> = emptyList(),
    /** Viewers see the match 30 s behind the referee; say so under a live score. */
    showDelayNote: Boolean = false
) {
    val started = match.status != MatchStatus.UPCOMING && match.status != MatchStatus.CANCELLED
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TeamColumn(match.teamAName, Modifier.weight(1f))
        Column(Modifier.weight(1.1f), horizontalAlignment = Alignment.CenterHorizontally) {
            if (started) AnimatedScore("${match.teamAScore} - ${match.teamBScore}", White, 40.sp)
            else Text("vs", color = White, fontSize = 28.sp, fontWeight = FontWeight.Black)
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
                MatchStatus.UPCOMING -> if (match.kickoffAt != null) {
                    StatusText("Kick-off ${com.dev.scorekeeper.ui.common.kickoffLabel(match.kickoffAt)}")
                    Text(com.dev.scorekeeper.ui.common.kickoffCountdown(match.kickoffAt), color = GreyDim, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
                } else StatusText("Not started")
                MatchStatus.CANCELLED -> Text("Cancelled", color = LiveRed, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            if (showDelayNote && match.status == MatchStatus.LIVE) {
                Text("Scores are ${VIEWER_DELAY_SECONDS}s behind the pitch", color = GreyDim, fontSize = 10.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
            }
        }
        TeamColumn(match.teamBName, Modifier.weight(1f))
    }
    if (started) MatchProgress(match, now, Modifier.padding(horizontal = 24.dp), showLabels = true)
    if (goals.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ScorerColumn(scorerLines(goals, TeamSide.A), Alignment.Start, Modifier.weight(1f))
            ScorerColumn(scorerLines(goals, TeamSide.B), Alignment.End, Modifier.weight(1f))
        }
    }
    Spacer(Modifier.height(14.dp))
    Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
}

/** "I. Williams 8', 55'" per scorer, for the team the goals count for (own goals are tagged OG). At most 4 lines. */
private fun scorerLines(goals: List<GoalEvent>, side: TeamSide): List<String> {
    val lines = goals.filter { it.side == side }.sortedBy { it.matchTimeSeconds }
        .groupBy { (it.playerName ?: "Goal") + if (it.isOwnGoal) " (OG)" else "" }
        .map { (name, list) -> name + "  " + list.joinToString(", ") { "${it.matchTimeSeconds / 60 + 1}'" } }
    return if (lines.size > 4) lines.take(4) + "+${lines.size - 4} more" else lines
}

@Composable
private fun ScorerColumn(lines: List<String>, align: Alignment.Horizontal, modifier: Modifier) {
    Column(modifier, horizontalAlignment = align, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        lines.forEach { line ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (align == Alignment.Start) Icon(Icons.Outlined.SportsSoccer, null, tint = GreyText, modifier = Modifier.size(12.dp))
                Text(line, color = White.copy(alpha = 0.85f), fontSize = 12.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                if (align == Alignment.End) Icon(Icons.Outlined.SportsSoccer, null, tint = GreyText, modifier = Modifier.size(12.dp))
            }
        }
    }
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

/** Timeline / Lineup / Info. The underline glides to the chosen tab and the labels fade between white and grey. */
@Composable
private fun Tabs(selected: Int, onSelect: (Int) -> Unit) {
    val labels = listOf("Timeline", "Lineup", "Stats", "Info")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val segment = maxWidth / labels.size
        val offset by animateDpAsState(
            targetValue = segment * selected,
            animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
            label = "tab_indicator"
        )
        Column {
            Row(Modifier.fillMaxWidth()) {
                labels.forEachIndexed { i, label ->
                    val color by animateColorAsState(if (i == selected) White else GreyText, tween(260), label = "tab_color")
                    Box(
                        Modifier.weight(1f).clickable { onSelect(i) }.padding(top = 12.dp, bottom = 10.dp),
                        contentAlignment = Alignment.Center
                    ) { Text(label, color = color, fontSize = 15.sp, fontWeight = FontWeight.Black) }
                }
            }
            Box(Modifier.fillMaxWidth().height(2.dp).background(Hairline)) {
                Box(Modifier.offset(x = offset).width(segment).fillMaxHeight().background(White))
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
    // the score after each goal (1-0, 1-1 ...), counted in the order the goals were scored
    val scoreAfter = remember(detail.events) {
        var a = 0; var b = 0
        detail.events.filterIsInstance<GoalEvent>().sortedBy { it.matchTimeSeconds }
            .associate { g -> if (g.side == TeamSide.A) a++ else b++; g.id to "$a–$b" }
    }

    var asSentences by rememberSaveable { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize()) {
        // the same match, two ways to read it: icons on a line, or sentences
        item(key = "view_switch") {
            com.dev.scorekeeper.ui.common.SlidingToggle(
                options = listOf("Events", "Commentary"), selectedIndex = if (asSentences) 1 else 0, onSelect = { asSentences = it == 1 },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
        if (asSentences) { commentary(detail); item { Spacer(Modifier.height(16.dp)) }; return@LazyColumn }
        if (detail.events.isEmpty() && detail.penalties.isEmpty()) item {
            Text(
                if (match.status == MatchStatus.UPCOMING) "Match hasn't started yet." else "No events yet.", color = GreyText, fontSize = 15.sp,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp)
            )
        }
        if (detail.penalties.isNotEmpty()) {
            item { PeriodHeader("Penalty shoot-out  ${match.teamAPenaltyScore} - ${match.teamBPenaltyScore}") }
            items(detail.penalties.sortedByDescending { it.penaltyShotNumber }) { PenaltyRow(it) }
        }
        if (extra.isNotEmpty()) {
            item { PeriodHeader("Extra time  ${match.extraTimeMinutes} + ${match.extraTimeMinutes}") }
            items(extra) { EventRow(it, scoreAfter[it.id]) }
        }
        if (second.isNotEmpty()) {
            item { PeriodHeader("Second half") }
            items(second) { EventRow(it, scoreAfter[it.id]) }
        }
        if (first.isNotEmpty()) {
            item { PeriodHeader("First half") }
            items(first) { EventRow(it, scoreAfter[it.id]) }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun PeriodHeader(text: String) {
    Text(
        text.uppercase(), color = GreyText, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp,
        modifier = Modifier.fillMaxWidth().background(Hairline.copy(alpha = 0.6f)).padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

/** One timeline row: home events on the left, away events on the right, the minute on a line running down the middle. */
@Composable
private fun SpineRow(label: String, left: (@Composable () -> Unit)?, right: (@Composable () -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 62.dp).height(androidx.compose.foundation.layout.IntrinsicSize.Min).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.weight(1f).padding(vertical = 10.dp).padding(end = 8.dp), contentAlignment = Alignment.CenterEnd) { left?.invoke() }
        Box(Modifier.width(44.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Box(Modifier.width(1.5.dp).fillMaxHeight().background(White.copy(alpha = 0.18f)))
            Box(
                Modifier.size(34.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Black)
                    .border(1.5.dp, White.copy(alpha = 0.4f), androidx.compose.foundation.shape.CircleShape),
                contentAlignment = Alignment.Center
            ) { Text(label, color = White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1) }
        }
        Box(Modifier.weight(1f).padding(vertical = 10.dp).padding(start = 8.dp), contentAlignment = Alignment.CenterStart) { right?.invoke() }
    }
}

@Composable
private fun EventRow(e: MatchEvent, score: String?) {
    SpineRow(
        "${e.matchTimeSeconds / 60 + 1}'",
        left = if (e.side == TeamSide.A) ({ EventContent(e, onLeft = true, score = score) }) else null,
        right = if (e.side == TeamSide.B) ({ EventContent(e, onLeft = false, score = score) }) else null
    )
}

@Composable
private fun EventContent(e: MatchEvent, onLeft: Boolean, score: String?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (onLeft) EventText(e, onLeft, score)
        EventIcon(e)
        if (!onLeft) EventText(e, onLeft, score)
    }
}

@Composable
private fun EventText(e: MatchEvent, alignEnd: Boolean, score: String?) {
    val (title, sub) = when (e) {
        is GoalEvent -> (e.playerName ?: "Goal") to if (e.isOwnGoal) "Own goal" else "Goal"
        is CardEvent -> (e.playerName ?: "Player") to when {
            e.isSecondYellow -> "Second yellow"
            e.cardType == CardType.RED -> "Red card"
            else -> "Yellow card"
        }
        is SubstitutionEvent -> "↑ ${e.playerInName ?: "—"}" to "↓ ${e.playerOutName ?: "—"}"
    }
    Column(horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
            if (score != null) Text(
                score, color = White.copy(alpha = 0.85f), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.border(1.dp, White.copy(alpha = 0.4f), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp)
            )
        }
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
    SpineRow(
        "${p.penaltyShotNumber}",
        left = if (p.side == TeamSide.A) ({ PenaltyContent(p) }) else null,
        right = if (p.side == TeamSide.B) ({ PenaltyContent(p) }) else null
    )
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
        match.kickoffAt?.let { "Kick-off" to com.dev.scorekeeper.ui.common.kickoffLabel(it) },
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

/** "Follow" button in the top bar: follow this match or either team to get goal / card / kick-off / full-time alerts. */
@Composable
private fun AlertsBell(match: Match, viewModel: MatchDetailViewModel, follow: FollowController) {
    val follows by viewModel.follows.collectAsState()
    var open by remember { mutableStateOf(false) }

    val any = viewModel.following("match", match.id, follows) ||
        viewModel.following("team", match.teamAName, follows) || viewModel.following("team", match.teamBName, follows)
    val pill = RoundedCornerShape(50)
    Box {
        // the outer box is the 48dp tap target; the pill inside is what you see
        Box(
            Modifier.heightIn(min = 48.dp).clip(pill).clickable { open = true }.padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                Modifier.clip(pill).background(if (any) White else Black)
                    .border(1.5.dp, White.copy(alpha = if (any) 1f else 0.6f), pill)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                androidx.compose.material3.Icon(
                    if (any) Icons.Filled.Notifications else Icons.Outlined.NotificationsNone,
                    contentDescription = null, tint = if (any) Black else White, modifier = Modifier.size(16.dp)
                )
                Text(if (any) "Following" else "Follow", color = if (any) Black else White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
            }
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
                    onClick = { open = false; follow.choose(kind, target, label) }
                )
            }
        }
    }
}
