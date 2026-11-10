package com.dev.scorekeeper.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.SportsSoccer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import com.dev.scorekeeper.ui.common.FootballLoader
import com.dev.scorekeeper.ui.common.PrimaryButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.material3.Icon
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.dev.scorekeeper.data.model.CardType
import com.dev.scorekeeper.data.model.LatestEvent
import com.dev.scorekeeper.data.model.Match
import com.dev.scorekeeper.data.model.TeamSide
import com.dev.scorekeeper.ui.common.AnimatedScore
import com.dev.scorekeeper.ui.common.MatchProgress
import com.dev.scorekeeper.ui.theme.CardYellow
import com.dev.scorekeeper.data.model.MatchStatus
import com.dev.scorekeeper.navigation.AppRoutes
import com.dev.scorekeeper.ui.common.DefaultAvatar
import com.dev.scorekeeper.ui.common.FootballLoading
import com.dev.scorekeeper.ui.common.LiveDot
import com.dev.scorekeeper.ui.common.SlidingToggle
import com.dev.scorekeeper.ui.common.TeamBadge
import com.dev.scorekeeper.data.repository.VIEWER_DELAY_SECONDS
import com.dev.scorekeeper.ui.common.rememberNow
import com.dev.scorekeeper.ui.common.statusLabel
import com.dev.scorekeeper.ui.theme.Black
import com.dev.scorekeeper.ui.theme.GreyDim
import com.dev.scorekeeper.ui.theme.GreyText
import com.dev.scorekeeper.ui.theme.Hairline
import com.dev.scorekeeper.ui.theme.SurfaceDark
import com.dev.scorekeeper.ui.theme.LiveRed
import com.dev.scorekeeper.ui.theme.White
import kotlinx.datetime.Instant

private const val SEARCH_PAGE = -1

private enum class Filter(val label: String) { ALL("All"), LIVE("Live"), UPCOMING("Upcoming"), FINISHED("Finished") }

/**
 * Public home screen: no login needed. Live scores update in realtime.
 * Referees reach their tools through the "Host" button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    navController: NavController,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val latest by viewModel.latest.collectAsState()
    val demoAvailable by viewModel.demoAvailable.collectAsState()
    var filterIndex by rememberSaveable { mutableIntStateOf(0) }
    var menuOpen by remember { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var refreshing by remember { mutableStateOf(false) }
    val pullState = rememberPullToRefreshState()
    val scope = rememberCoroutineScope()
    val hasQuery = searching && query.isNotBlank()
    BackHandler(enabled = searching) { searching = false; query = "" }

    val source = if (hasQuery) state.matches.filter { it.matchesQuery(query) } else state.matches
    val live = source.filter { it.isInProgress }
    val upcoming = source.filter { it.status == MatchStatus.UPCOMING }.sortedWith(compareBy(nullsLast<Instant>()) { it.kickoffAt })   // next kick-off first
    val finished = source.filter { it.status == MatchStatus.FINISHED || it.status == MatchStatus.CANCELLED }
    val now by rememberNow(active = live.any { it.status == MatchStatus.LIVE }, delaySeconds = VIEWER_DELAY_SECONDS)

    Column(
        Modifier
            .fillMaxSize()
            .background(Black)
            .statusBarsPadding()
    ) {
        // The header and the search bar fade into each other, and the filter tabs fold away, so nothing jumps.
        AnimatedContent(
            targetState = searching,
            transitionSpec = {
                (fadeIn(tween(240, delayMillis = 70)) togetherWith fadeOut(tween(110))) using
                    SizeTransform(clip = false) { _, _ -> tween(280, easing = FastOutSlowInEasing) }
            },
            label = "header_or_search"
        ) { isSearching ->
            if (isSearching) {
                SearchBar(query = query, onQuery = { query = it }, onClose = { searching = false; query = "" })
            } else {
                // Header: bold wordmark + search + avatar that opens the menu
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("ScoreKeeper", color = White, fontSize = 28.sp, fontWeight = FontWeight.Black, letterSpacing = (-0.5).sp, modifier = Modifier.weight(1f))
                    // just a small magnifying glass; the box around it is only the tap target
                    Box(Modifier.size(44.dp).clip(CircleShape).clickable { searching = true }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Search, contentDescription = "Search", tint = White, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    DefaultAvatar(40.dp, Modifier.clickable { menuOpen = true })
                }
            }
        }
        AnimatedVisibility(
            visible = !searching,
            enter = expandVertically(tween(280, easing = FastOutSlowInEasing)) + fadeIn(tween(220, delayMillis = 60)),
            exit = shrinkVertically(tween(280, easing = FastOutSlowInEasing)) + fadeOut(tween(110))
        ) {
            SlidingToggle(
                options = Filter.values().map { it.label },
                selectedIndex = filterIndex,
                onSelect = { filterIndex = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                badges = listOf(0, if (state.matches.any { it.isInProgress }) 1 else 0, 0, 0)   // a dot when a game is on, never how many
            )
        }

        // Swipe the list left/right to flip between filters; content slides in the swipe direction.
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(searching) {
                    if (searching) return@pointerInput
                    var drag = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { drag = 0f },
                        onHorizontalDrag = { _, dx -> drag += dx },
                        onDragEnd = {
                            val max = Filter.values().size - 1
                            if (drag < -120f && filterIndex < max) filterIndex++
                            else if (drag > 120f && filterIndex > 0) filterIndex--
                        }
                    )
                }
        ) {
            AnimatedContent(
                targetState = if (searching) SEARCH_PAGE else filterIndex,
                transitionSpec = {
                    if (initialState == SEARCH_PAGE || targetState == SEARCH_PAGE) {
                        fadeIn(tween(220)) togetherWith fadeOut(tween(120))     // opening or closing search: fade, do not slide
                    } else {
                        val dir = if (targetState > initialState) 1 else -1
                        (slideInHorizontally { dir * it / 5 } + fadeIn()) togetherWith (slideOutHorizontally { -dir * it / 5 } + fadeOut())
                    }
                },
                label = "filter_content"
            ) { idx ->
                val filter = if (idx == SEARCH_PAGE) Filter.ALL else Filter.values()[idx]   // search looks through all matches
                when {
                    state.loading -> FootballLoading()
                    state.error != null && state.matches.isEmpty() -> CenterMessage(
                        "Couldn't load matches.\nCheck your connection.", action = "Retry", onAction = viewModel::load,
                        secondary = if (demoAvailable) "Try demo mode" else null, onSecondary = viewModel::enableDemo
                    )
                    hasQuery && source.isEmpty() -> CenterMessage(
                        "No match found for “${query.trim()}”.\nTry a team name or a match ID like SK-7K2M9Q."
                    )
                    state.matches.isEmpty() -> EmptyHome(
                        isReferee = viewModel.isReferee(),
                        onHost = { navController.navigate(if (viewModel.isReferee()) AppRoutes.RefereeDashboard.route else AppRoutes.Auth.route) },
                        onJoin = { navController.navigate(AppRoutes.Join.createRoute()) },
                        onDemo = if (demoAvailable) viewModel::enableDemo else null
                    )
                    else -> PullToRefreshBox(
                        isRefreshing = refreshing,
                        onRefresh = { refreshing = true; viewModel.load(); scope.launch { delay(900); refreshing = false } },
                        state = pullState,
                        indicator = {
                            // the app's own football spins while the list reloads
                            Box(
                                Modifier.align(Alignment.TopCenter).padding(top = 8.dp)
                                    .graphicsLayer { alpha = if (refreshing) 1f else pullState.distanceFraction.coerceIn(0f, 1f) }
                            ) { FootballLoader(size = 32.dp) }
                        }
                    ) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            fun section(title: String, list: List<Match>, show: Boolean) {
                                if (!show || list.isEmpty()) return
                                item(key = "h_$title") { SectionHeader(title) }
                                items(list, key = { it.id }) { m -> MatchCard(m, now, latest[m.id]) { navController.navigate(AppRoutes.MatchDetails.createRoute(m.id)) } }
                            }
                            section("LIVE", live, filter == Filter.ALL || filter == Filter.LIVE)
                            section("UPCOMING", upcoming, filter == Filter.ALL || filter == Filter.UPCOMING)
                            section("FINISHED", finished, filter == Filter.ALL || filter == Filter.FINISHED)
                        }
                    }
                }
            }
        }
    }

    if (menuOpen) {
        MenuSheet(
            email = viewModel.email(),
            onDismiss = { menuOpen = false },
            onSelect = { item ->
                menuOpen = false
                navController.navigate(
                    when (item) {
                        MenuItem.HOST -> if (viewModel.isReferee()) AppRoutes.RefereeDashboard.route else AppRoutes.Auth.route
                        MenuItem.JOIN -> AppRoutes.Join.createRoute()
                        MenuItem.PROFILE -> AppRoutes.Profile.route
                        MenuItem.FOLLOWING -> AppRoutes.Following.route
                        MenuItem.PAST -> AppRoutes.PastMatches.route
                        MenuItem.SETTINGS -> AppRoutes.Settings.route
                        MenuItem.ABOUT -> AppRoutes.About.route
                    }
                )
            }
        )
    }
}

@Composable
internal fun SectionHeader(title: String) {
    // deliberately no count: people should not be told how many matches are live, upcoming or finished
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 14.dp, bottom = 0.dp)) {
        Text(title, color = GreyText, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, modifier = Modifier.weight(1f))
    }
}

/**
 * One match as a card. Matches in progress get the full card (minute bar, latest event, venue); upcoming and
 * finished matches are one compact row, so the list stays short and the live game stands out.
 */
@Composable
internal fun MatchCard(match: Match, now: Instant, latest: LatestEvent? = null, onClick: () -> Unit) {
    if (match.isInProgress) LiveMatchCard(match, now, latest, onClick) else CompactMatchCard(match, onClick)
}

@Composable
private fun LiveMatchCard(match: Match, now: Instant, latest: LatestEvent?, onClick: () -> Unit) {
    val live = match.status == MatchStatus.LIVE
    val scoreText = "${match.teamAScore} - ${match.teamBScore}"
    val shape = RoundedCornerShape(20.dp)

    // a goal flashes the card once
    var lastScore by remember { mutableStateOf(scoreText) }
    val flash = remember { Animatable(0f) }
    LaunchedEffect(scoreText) {
        if (scoreText != lastScore) { lastScore = scoreText; flash.snapTo(1f); flash.animateTo(0f, tween(1100)) }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(SurfaceDark)
            .drawBehind { drawRect(White.copy(alpha = flash.value * 0.16f)) }
            .border(1.dp, White.copy(alpha = if (live) 0.95f else 0.6f), shape)
            .clickable(onClick = onClick)
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(match.matchName, color = GreyText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            if (live) { LiveDot(); Spacer(Modifier.width(6.dp)) }
            Text(
                match.statusLabel(now), color = if (live) LiveRed else GreyText,
                fontSize = 13.sp, fontWeight = FontWeight.ExtraBold
            )
        }
        Spacer(Modifier.height(16.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            CardTeam(match.teamAName, dim = false, modifier = Modifier.weight(1f))
            Column(Modifier.weight(0.9f), horizontalAlignment = Alignment.CenterHorizontally) {
                AnimatedScore(scoreText, if (live) LiveRed else White, 32.sp)
                if (match.hasPenalties) {
                    Text("(${match.teamAPenaltyScore}) - (${match.teamBPenaltyScore}) pens", color = GreyText, fontSize = 11.sp)
                }
            }
            CardTeam(match.teamBName, dim = false, modifier = Modifier.weight(1f))
        }

        MatchProgress(match, now, Modifier.padding(top = 14.dp))
        if (latest != null) LatestEventLine(match, latest, Modifier.padding(top = 10.dp))

        if (match.location.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(White.copy(alpha = 0.12f)))
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(Icons.Outlined.LocationOn, contentDescription = null, tint = GreyText, modifier = Modifier.size(14.dp))
                Text(match.location, color = GreyText, fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}

/** "⚽ 20' M. Oyarzabal · Sharks" or "[card] 13' L. Sucic · Sharks". */
@Composable
private fun LatestEventLine(match: Match, e: LatestEvent, modifier: Modifier = Modifier) {
    val team = if (e.side == TeamSide.A) match.teamAName else match.teamBName
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        if (e.kind == "goal") Text("⚽", fontSize = 13.sp)
        else Box(Modifier.size(width = 9.dp, height = 12.dp).background(if (e.cardType == CardType.RED) LiveRed else CardYellow, RoundedCornerShape(2.dp)))
        Text("${e.minute}'", color = White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(
            (e.playerName ?: if (e.kind == "goal") "Goal" else "Card") + (if (e.isOwnGoal) " (OG)" else "") + "  ·  $team",
            color = GreyText, fontSize = 12.sp, maxLines = 1
        )
    }
}

@Composable
private fun CompactMatchCard(match: Match, onClick: () -> Unit) {
    val started = match.status != MatchStatus.UPCOMING && match.status != MatchStatus.CANCELLED
    val finished = match.status == MatchStatus.FINISHED
    val aWins = finished && (match.teamAScore > match.teamBScore ||
        (match.teamAScore == match.teamBScore && match.teamAPenaltyScore > match.teamBPenaltyScore))
    val bWins = finished && (match.teamBScore > match.teamAScore ||
        (match.teamAScore == match.teamBScore && match.teamBPenaltyScore > match.teamAPenaltyScore))
    val shape = RoundedCornerShape(18.dp)
    // an upcoming match with a kick-off time counts down, so keep "now" fresh (once every 30 s is plenty)
    val kickoff = match.kickoffAt?.takeIf { match.status == MatchStatus.UPCOMING }
    val tick by androidx.compose.runtime.produceState(kotlinx.datetime.Clock.System.now(), kickoff) {
        if (kickoff != null) while (true) { kotlinx.coroutines.delay(30_000); value = kotlinx.datetime.Clock.System.now() }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(SurfaceDark)
            .border(1.dp, White.copy(alpha = 0.45f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOf(match.matchName, match.location).filter { it.isNotBlank() }.joinToString("  ·  "),
                color = GreyText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                when (match.status) { MatchStatus.UPCOMING -> "Upcoming"; MatchStatus.CANCELLED -> "Cancelled"; else -> "FT" },
                color = GreyText, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TeamBadge(match.teamAName, size = 32.dp)
                Text(match.teamAName, color = if (finished && bWins) GreyDim else White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            }
            Column(Modifier.padding(horizontal = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    when {
                        started -> "${match.teamAScore} - ${match.teamBScore}"
                        kickoff != null -> com.dev.scorekeeper.ui.common.kickoffLabel(kickoff, tick)
                        else -> "vs"
                    },
                    color = if (started || kickoff != null) White else GreyText,
                    fontSize = if (started) 22.sp else if (kickoff != null) 16.sp else 16.sp, fontWeight = FontWeight.Black
                )
                val sub = when {
                    match.hasPenalties && started -> "(${match.teamAPenaltyScore}) - (${match.teamBPenaltyScore}) pens"
                    kickoff != null -> com.dev.scorekeeper.ui.common.kickoffCountdown(kickoff, tick)
                    match.status == MatchStatus.UPCOMING -> setUpText(match.createdAt)
                    else -> null
                }
                if (sub != null) Text(sub, color = GreyText, fontSize = 11.sp, maxLines = 1)
            }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                Text(match.teamBName, color = if (finished && aWins) GreyDim else White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    modifier = Modifier.weight(1f, fill = false))
                TeamBadge(match.teamBName, size = 32.dp)
            }
        }
    }
}

/** Matches have no scheduled kick-off (the referee starts them), so an upcoming row says how long ago it was set up. */
private fun setUpText(createdAt: Instant?): String {
    if (createdAt == null) return "Not started"
    val ago = kotlinx.datetime.Clock.System.now() - createdAt
    return when {
        ago.inWholeMinutes < 1 -> "Set up just now"
        ago.inWholeMinutes < 60 -> "Set up ${ago.inWholeMinutes} min ago"
        ago.inWholeHours < 24 -> "Set up ${ago.inWholeHours} h ago"
        else -> "Set up ${ago.inWholeDays} d ago"
    }
}

@Composable
private fun CardTeam(name: String, dim: Boolean, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TeamBadge(name, size = 46.dp)
        Text(
            name, color = if (dim) GreyDim else White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
            maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

/** Shown when no match exists yet: says what is going on and what to do next. */
@Composable
private fun EmptyHome(isReferee: Boolean, onHost: () -> Unit, onJoin: () -> Unit, onDemo: (() -> Unit)?) {
    Column(
        Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)
    ) {
        Icon(Icons.Outlined.SportsSoccer, contentDescription = null, tint = GreyDim, modifier = Modifier.size(72.dp))
        Spacer(Modifier.height(4.dp))
        Text("No matches right now", color = White, fontSize = 22.sp, fontWeight = FontWeight.Black)
        Text(
            "Live games show up here as soon as a referee starts one.", color = GreyText, fontSize = 14.sp, lineHeight = 20.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.widthIn(max = 280.dp)
        )
        Spacer(Modifier.height(8.dp))
        PrimaryButton("Host a match", onHost, Modifier.widthIn(max = 280.dp).fillMaxWidth())
        // a signed-in referee has no use for the player join code (same rule as the menu)
        if (!isReferee) PrimaryButton("Join with a code", onJoin, Modifier.widthIn(max = 280.dp).fillMaxWidth(), outlined = true)
        // only for accounts granted demo mode; everyone else never sees this
        if (onDemo != null) Text(
            "Try demo mode", color = GreyText, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onDemo).padding(horizontal = 12.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun CenterMessage(text: String, action: String? = null, onAction: () -> Unit = {}, secondary: String? = null, onSecondary: () -> Unit = {}) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(text, color = GreyText, fontSize = 15.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            if (action != null) {
                Text(
                    action, color = Black, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.background(White, RoundedCornerShape(50)).clickable(onClick = onAction)
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                )
            }
            if (secondary != null) {
                Text(secondary, color = White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.border(1.dp, White.copy(alpha = 0.35f), RoundedCornerShape(50))
                        .clickable(onClick = onSecondary).padding(horizontal = 20.dp, vertical = 8.dp))
            }
        }
    }
}


/** Matches by match ID (with or without "SK-" / "#"), either team name, or the match title. */
private fun Match.matchesQuery(raw: String): Boolean {
    val q = raw.trim().removePrefix("#").lowercase()
    if (q.isEmpty()) return true
    val compact = q.replace("-", "").replace(" ", "")
    val code = matchCode.lowercase()
    return code.contains(q) || code.replace("-", "").contains(compact) ||
        teamAName.lowercase().contains(q) || teamBName.lowercase().contains(q) || matchName.lowercase().contains(q)
}

@Composable
private fun SearchBar(query: String, onQuery: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    // 0 -> 1 while the bar opens: the field grows from the right (where the magnifier was) to full width
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, tween(300, easing = FastOutSlowInEasing)) }
    // bring the keyboard up only once the bar has mostly opened, so the two animations do not fight
    LaunchedEffect(Unit) { delay(240); focus.requestFocus() }
    Row(
        Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).graphicsLayer { alpha = reveal.value }.clickable(onClick = onClose), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close search", tint = White)
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
        Row(
            Modifier
                .fillMaxWidth(0.2f + 0.8f * reveal.value)
                .height(44.dp)
                .clip(RoundedCornerShape(50))
                .background(SurfaceDark)
                .border(1.dp, White.copy(alpha = 0.6f), RoundedCornerShape(50))
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                BasicTextField(
                    value = query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = TextStyle(color = White, fontSize = 15.sp),
                    cursorBrush = SolidColor(White),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus)
                )
                if (query.isEmpty()) Text("Search team or match ID", color = GreyText, fontSize = 15.sp)
            }
            if (query.isNotEmpty()) {
                Icon(Icons.Filled.Close, contentDescription = "Clear", tint = GreyText,
                    modifier = Modifier.size(20.dp).clickable { onQuery("") })
            }
        }
        }
    }
}
