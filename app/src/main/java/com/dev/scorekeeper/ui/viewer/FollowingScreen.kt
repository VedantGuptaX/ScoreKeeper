package com.dev.scorekeeper.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.dev.scorekeeper.data.model.LatestEvent
import com.dev.scorekeeper.data.model.Match
import com.dev.scorekeeper.data.model.MatchStatus
import com.dev.scorekeeper.data.repository.VIEWER_DELAY_SECONDS
import com.dev.scorekeeper.navigation.AppRoutes
import com.dev.scorekeeper.ui.common.FootballLoading
import com.dev.scorekeeper.ui.common.PrimaryButton
import com.dev.scorekeeper.ui.common.ScreenScaffold
import com.dev.scorekeeper.ui.common.TeamBadge
import com.dev.scorekeeper.ui.common.rememberNow
import com.dev.scorekeeper.ui.theme.GreyDim
import com.dev.scorekeeper.ui.theme.GreyText
import com.dev.scorekeeper.ui.theme.SurfaceDark
import com.dev.scorekeeper.ui.theme.White
import kotlinx.datetime.Instant

/** Everything this phone follows: teams, players, and the matches that matter because of them. Opened from the profile menu. */
@Composable
fun FollowingScreen(navController: NavController, vm: HomeViewModel = hiltViewModel()) {
    val state by vm.state.collectAsState()
    val latest by vm.latest.collectAsState()
    val follows by vm.follows.collectAsState()
    val now by rememberNow(active = state.matches.any { it.status == MatchStatus.LIVE }, delaySeconds = VIEWER_DELAY_SECONDS)
    ScreenScaffold("Following", { navController.popBackStack() }) {
        if (state.loading) FootballLoading()
        else FollowingContent(
            matches = state.matches, follows = follows, now = now, latest = latest, vm = vm,
            onOpen = { m -> navController.navigate(AppRoutes.MatchDetails.createRoute(m.id)) },
            onBrowse = { navController.popBackStack() }
        )
    }
}

/**
 * The teams and players followed (each with Unfollow), then the matches that matter: matches followed directly plus
 * games of followed teams. Each match says why it is listed.
 */
@Composable
private fun FollowingContent(
    matches: List<Match>, follows: Set<String>, now: Instant, latest: Map<String, LatestEvent>,
    vm: HomeViewModel, onOpen: (Match) -> Unit, onBrowse: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    fun keys(kind: String) = follows.filter { it.startsWith("$kind|") }.map { it.substringAfter('|') }.sorted()
    val teamKeys = keys("team")
    val playerKeys = keys("player")
    val followed = matches.filter { vm.followsMatch(follows, it.id) || vm.followsTeam(follows, it.teamAName) || vm.followsTeam(follows, it.teamBName) }
    fun stop(kind: String, target: String) = vm.unfollow(kind, target) { err ->
        if (err != null) android.widget.Toast.makeText(context, err, android.widget.Toast.LENGTH_LONG).show()
    }
    // follows are stored lower-case: use a team's real spelling when a match has it, otherwise tidy the stored name
    fun tidy(key: String) = key.split(" ").joinToString(" ") { w -> w.replaceFirstChar { c -> c.uppercase() } }

    if (teamKeys.isEmpty() && playerKeys.isEmpty() && followed.isEmpty()) {
        Column(
            Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)
        ) {
            Icon(Icons.Outlined.NotificationsNone, contentDescription = null, tint = GreyDim, modifier = Modifier.size(64.dp))
            Spacer(Modifier.height(4.dp))
            Text("You're not following anything yet", color = White, fontSize = 20.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
            Text(
                "Open a match and tap Follow to get alerts for that match or for either team. Tap a player in the lineup to follow them.",
                color = GreyText, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 300.dp)
            )
            Spacer(Modifier.height(8.dp))
            PrimaryButton("Browse matches", onBrowse, Modifier.widthIn(max = 280.dp).fillMaxWidth())
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (teamKeys.isNotEmpty()) {
            item(key = "h_teams") { SectionHeader("TEAMS", teamKeys.size) }
            items(teamKeys, key = { "t_$it" }) { key ->
                val name = matches.flatMap { listOf(it.teamAName, it.teamBName) }.firstOrNull { it.trim().lowercase() == key } ?: tidy(key)
                FollowedRow(name, "Team") { stop("team", key) }
            }
        }
        if (playerKeys.isNotEmpty()) {
            item(key = "h_players") { SectionHeader("PLAYERS", playerKeys.size) }
            items(playerKeys, key = { "p_$it" }) { key -> FollowedRow(tidy(key), "Player") { stop("player", key) } }
        }
        fun group(title: String, list: List<Match>) {
            if (list.isEmpty()) return
            item(key = "h_$title") { SectionHeader(title, list.size) }
            items(list, key = { it.id }) { m ->
                Column {
                    MatchCard(m, now, latest[m.id]) { onOpen(m) }
                    FollowReason(m, follows, vm) { stop("match", m.id) }
                }
            }
        }
        group("LIVE", followed.filter { it.isInProgress })
        group("UPCOMING", followed.filter { it.status == MatchStatus.UPCOMING }.sortedWith(compareBy(nullsLast<Instant>()) { it.kickoffAt }))
        group("FINISHED", followed.filter { it.status == MatchStatus.FINISHED || it.status == MatchStatus.CANCELLED })
        if (followed.isEmpty()) item(key = "none") {
            Text(
                "No matches right now. You will get an alert when your teams or players have one.",
                color = GreyText, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp)
            )
        }
    }
}

@Composable
private fun FollowedRow(name: String, kind: String, onUnfollow: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(SurfaceDark).border(1.dp, White.copy(alpha = 0.3f), shape)
            .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TeamBadge(name, size = 36.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(name, color = White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(kind, color = GreyText, fontSize = 11.sp)
        }
        Text(
            "Unfollow", color = White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.clip(RoundedCornerShape(50)).border(1.dp, White.copy(alpha = 0.5f), RoundedCornerShape(50))
                .clickable(onClick = onUnfollow).padding(horizontal = 14.dp, vertical = 9.dp)
        )
    }
}

/** One line under a followed match: how it got on this list, and Unfollow when you followed the match itself. */
@Composable
private fun FollowReason(match: Match, follows: Set<String>, vm: HomeViewModel, onStop: () -> Unit) {
    val direct = vm.followsMatch(follows, match.id)
    val teams = listOf(match.teamAName, match.teamBName).filter { vm.followsTeam(follows, it) }
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 2.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Notifications, contentDescription = null, tint = GreyText, modifier = Modifier.size(12.dp))
        Text(
            if (direct) "Following this match" else "You follow ${teams.joinToString(" and ")}",
            color = GreyText, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f).padding(start = 6.dp)
        )
        if (direct) Text(
            "Unfollow", color = White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onStop).padding(horizontal = 8.dp, vertical = 6.dp)
        )
    }
}
