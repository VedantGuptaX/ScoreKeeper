package com.dev.scorekeeper.ui.viewer.matchdetails

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.dev.scorekeeper.ui.common.SlidingToggle
import com.dev.scorekeeper.ui.theme.Black
import com.dev.scorekeeper.ui.theme.SurfaceDark
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dev.scorekeeper.data.model.CardEvent
import com.dev.scorekeeper.data.model.CardType
import com.dev.scorekeeper.data.model.Formation
import com.dev.scorekeeper.data.model.GoalEvent
import com.dev.scorekeeper.data.model.MatchDetail
import com.dev.scorekeeper.data.model.Player
import com.dev.scorekeeper.data.model.PlayerPosition
import com.dev.scorekeeper.data.model.SubstitutionEvent
import com.dev.scorekeeper.data.model.TeamSide
import com.dev.scorekeeper.ui.common.PlayerAvatar
import com.dev.scorekeeper.ui.theme.CardYellow
import com.dev.scorekeeper.ui.theme.GreyText
import com.dev.scorekeeper.ui.theme.Hairline
import com.dev.scorekeeper.ui.theme.LiveRed
import com.dev.scorekeeper.ui.theme.White

/** What a player has done in this match, used for the little badges on the lineup. */
data class PlayerStats(
    val goals: Int = 0, val ownGoals: Int = 0, val assists: Int = 0, val saves: Int = 0,
    val yellow: Int = 0, val red: Boolean = false, val subbedOff: Boolean = false, val subbedOn: Boolean = false
)

internal fun isMine(p: Player, id: String?, name: String?) = id == p.id || (id == null && name != null && name == p.name)

/** (label, minute) for every goal, assist, save and card of this player, in match order. */
internal fun timedEvents(p: Player, d: MatchDetail): List<Pair<String, Long>> {
    val list = mutableListOf<Pair<String, Long>>()
    d.events.forEach { e ->
        when (e) {
            is GoalEvent -> {
                if (isMine(p, e.scorerPlayerId, e.playerName)) list += (if (e.isOwnGoal) "Own goal" else "Goal") to e.matchTimeSeconds
                if (isMine(p, e.assistPlayerId, e.assistName)) list += "Assist" to e.matchTimeSeconds
            }
            is CardEvent -> if (isMine(p, e.playerId, e.playerName)) list +=
                (if (e.isSecondYellow) "Second yellow" else if (e.cardType == CardType.RED) "Red card" else "Yellow card") to e.matchTimeSeconds
            else -> Unit
        }
    }
    d.saves.filter { isMine(p, it.playerId, it.playerName) }.forEach { list += "Save" to it.matchTimeSeconds }
    return list.sortedBy { it.second }
}

fun statsFor(p: Player, d: MatchDetail): PlayerStats {
    fun mine(id: String?, name: String?) = isMine(p, id, name)
    val goals = d.events.filterIsInstance<GoalEvent>()
    return PlayerStats(
        goals = goals.count { !it.isOwnGoal && mine(it.scorerPlayerId, it.playerName) },
        ownGoals = goals.count { it.isOwnGoal && mine(it.scorerPlayerId, it.playerName) },
        assists = goals.count { mine(it.assistPlayerId, it.assistName) },
        saves = d.saves.count { mine(it.playerId, it.playerName) },
        yellow = d.events.filterIsInstance<CardEvent>().count { it.cardType == CardType.YELLOW && !it.isSecondYellow && mine(it.playerId, it.playerName) },
        red = d.events.filterIsInstance<CardEvent>().any { it.cardType == CardType.RED && mine(it.playerId, it.playerName) },
        subbedOff = d.events.filterIsInstance<SubstitutionEvent>().any { mine(it.playerOutId, it.playerOutName) },
        subbedOn = d.events.filterIsInstance<SubstitutionEvent>().any { mine(it.playerInId, it.playerInName) }
    )
}

internal fun shortName(full: String): String {
    val parts = full.trim().split(" ").filter { it.isNotEmpty() }
    return if (parts.size <= 1) full else "${parts.first().first()}. ${parts.last()}"
}

internal fun lineOf(p: Player) = p.pos?.line ?: PlayerPosition.Line.MID

/** Left-to-right order inside a line, based on the position (left side first). */
internal fun lateral(p: Player): Int = when (p.pos) {
    PlayerPosition.LB, PlayerPosition.LWB, PlayerPosition.LM, PlayerPosition.LW -> 0
    PlayerPosition.RB, PlayerPosition.RWB, PlayerPosition.RM, PlayerPosition.RW -> 2
    else -> 1
}

@Composable
fun LineupTab(
    detail: MatchDetail, now: kotlinx.datetime.Instant, onEditLineup: (() -> Unit)? = null,
    /** Is this player (by name) followed? Used for the Follow button on the player card. */
    followsPlayer: (String) -> Boolean = { false },
    /** Follow / unfollow a player; null hides the button. */
    onFollowPlayer: ((String) -> Unit)? = null
) {
    val starters = detail.players.filter { !it.isSubstitute }
    var selected by remember { mutableStateOf<Player?>(null) }
    if (detail.players.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Lineups aren't available yet.", color = GreyText, fontSize = 15.sp)
        }
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
        if (onEditLineup != null) {
            Text(
                "✎  Edit lineup", color = Black, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(50)).background(White)
                    .clickable(onClick = onEditLineup).padding(vertical = 11.dp)
            )
        }
        Pitch {
            TeamHalf(detail, starters.filter { it.side == TeamSide.A }, detail.match.teamAName, detail.match.teamAFormation, attackingDown = true) { selected = it }
            Spacer(Modifier.height(20.dp))
            TeamHalf(detail, starters.filter { it.side == TeamSide.B }, detail.match.teamBName, detail.match.teamBFormation, attackingDown = false) { selected = it }
        }
        SubstitutesSection(detail) { selected = it }
    }
    selected?.let { p ->
        PlayerCard(
            p, detail, followed = followsPlayer(p.name),
            onFollow = onFollowPlayer?.let { f -> { f(p.name); selected = null } },
            onClose = { selected = null }
        )
    }
}

@Composable
private fun Pitch(content: @Composable () -> Unit) {
    val line = Color.White.copy(alpha = 0.95f)
    val grass = Color(0xFF2E7D32)
    val grassAlt = Color(0xFF2A7430)
    Box(
        Modifier
            .padding(12.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(grass)
            .drawBehind {
                val w = size.width; val h = size.height; val s = Stroke(width = 5f)
                // mown-grass stripes
                val stripes = 10
                for (i in 0 until stripes step 2) drawRect(grassAlt, Offset(0f, h / stripes * i), Size(w, h / stripes))
                drawRect(line, style = s)
                drawLine(line, Offset(0f, h / 2), Offset(w, h / 2), strokeWidth = 5f)
                drawCircle(line, radius = w * 0.14f, center = Offset(w / 2, h / 2), style = s)
                val boxW = w * 0.5f; val boxH = h * 0.09f
                drawRect(line, Offset((w - boxW) / 2, 0f), Size(boxW, boxH), style = s)
                drawRect(line, Offset((w - boxW) / 2, h - boxH), Size(boxW, boxH), style = s)
                val sixW = w * 0.26f; val sixH = h * 0.04f
                drawRect(line, Offset((w - sixW) / 2, 0f), Size(sixW, sixH), style = s)
                drawRect(line, Offset((w - sixW) / 2, h - sixH), Size(sixW, sixH), style = s)
            }
            .padding(vertical = 14.dp)
    ) { Column(Modifier.fillMaxWidth()) { content() } }
}

/** How far up the pitch a position normally plays (used to fill the formation lines back to front). */
internal fun depth(p: Player): Int = when (p.pos) {
    PlayerPosition.CB, PlayerPosition.LB, PlayerPosition.RB, PlayerPosition.LWB, PlayerPosition.RWB -> 0
    PlayerPosition.CDM -> 1
    PlayerPosition.CM, PlayerPosition.LM, PlayerPosition.RM -> 2
    PlayerPosition.CAM -> 3
    PlayerPosition.LW, PlayerPosition.RW -> 4
    PlayerPosition.SS -> 5
    PlayerPosition.CF, PlayerPosition.ST -> 6
    else -> 2
}

/**
 * Rows from goalkeeper to striker following the formation (e.g. 4-2-3-1 -> GK, 4, 2, 3, 1).
 * Returns null when the roster doesn't match the formation, so the caller can fall back.
 */
internal fun formationRows(players: List<Player>, formation: String): List<List<Player>>? {
    val lines = Formation.parse(formation)
    val keepers = players.filter { it.pos == PlayerPosition.GK }
    val outfield = players.filter { it.pos != PlayerPosition.GK }
    if (lines.isEmpty() || keepers.size > 1 || outfield.size != lines.sum()) return null
    val sorted = outfield.sortedWith(compareBy({ depth(it) }, { it.jerseyNumber }))
    val rows = mutableListOf<List<Player>>(keepers)
    var i = 0
    lines.forEach { n -> rows += sorted.subList(i, i + n).sortedWith(compareBy({ lateral(it) }, { it.jerseyNumber })); i += n }
    return rows
}

@Composable
private fun TeamHalf(detail: MatchDetail, players: List<Player>, teamName: String, formation: String, attackingDown: Boolean, onPlayer: (Player) -> Unit) {
    // Team name (bold, top-left of its half) with its formation next to it
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(teamName, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black, maxLines = 1)
        Text("  $formation", color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
    val byFormation = formationRows(players, formation)
    val rows: List<List<Player>> = byFormation
        ?: PlayerPosition.Line.values().map { line ->
            players.filter { lineOf(it) == line }.sortedWith(compareBy({ lateral(it) }, { it.jerseyNumber }))
        }
    // Team A defends the top goal (GK first); team B defends the bottom goal (GK last)
    val ordered = if (attackingDown) rows else rows.reversed()
    ordered.filter { it.isNotEmpty() }.forEach { row ->
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Top) {
            row.forEach { PlayerToken(it, statsFor(it, detail), Modifier.weight(1f)) { onPlayer(it) } }
        }
    }
}

@Composable
private fun PlayerToken(p: Player, st: PlayerStats, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(60.dp), contentAlignment = Alignment.Center) {
            PlayerAvatar(p.photoUrl, p.name, 46.dp)
            // top-left: cards
            if (st.red) CardBadge(LiveRed, Modifier.align(Alignment.TopStart).padding(start = 4.dp))
            else if (st.yellow > 0) CardBadge(CardYellow, Modifier.align(Alignment.TopStart).padding(start = 4.dp))
            // top-right: goal / own goal
            if (st.goals > 0) RoundIcon(Icons.Filled.SportsSoccer, White, Black, st.goals, Modifier.align(Alignment.TopEnd))
            else if (st.ownGoals > 0) RoundText("OG", LiveRed, White, Modifier.align(Alignment.TopEnd))
            // bottom-left: substitution
            if (st.subbedOff || st.subbedOn) RoundIcon(Icons.Filled.SwapHoriz, SubBlue, White, 1, Modifier.align(Alignment.BottomStart))
            // bottom-right: assist / save
            if (st.assists > 0) RoundText(if (st.assists > 1) "A${st.assists}" else "A", White, Black, Modifier.align(Alignment.BottomEnd))
            else if (st.saves > 0) RoundIcon(Icons.Filled.PanTool, White, Black, st.saves, Modifier.align(Alignment.BottomEnd))
        }
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${p.jerseyNumber}", color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(3.dp))
            Text(
                shortName(p.name) + if (p.isCaptain) " (c)" else "", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private val GreenOn = Color(0xFF30D158)
val SubBlue = Color(0xFF0A84FF)
private val Ring = Color(0xFF111111)

/** Round icon badge (18dp). A count shows next to the icon when it is more than 1. */
@Composable
private fun RoundIcon(icon: ImageVector, bg: Color, fg: Color, count: Int, modifier: Modifier) {
    Row(
        modifier.height(18.dp).clip(RoundedCornerShape(50)).background(bg).border(1.5.dp, Ring, RoundedCornerShape(50))
            .padding(horizontal = if (count > 1) 4.dp else 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(12.dp))
        if (count > 1) Text("$count", color = fg, fontSize = 9.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(start = 1.dp))
    }
}

@Composable
private fun RoundText(text: String, bg: Color, fg: Color, modifier: Modifier) {
    Box(
        modifier.height(18.dp).clip(RoundedCornerShape(50)).background(bg).border(1.5.dp, Ring, RoundedCornerShape(50)).padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, color = fg, fontSize = 10.sp, fontWeight = FontWeight.Black) }
}

@Composable
private fun CardBadge(color: Color, modifier: Modifier) {
    Box(modifier.size(width = 10.dp, height = 14.dp).clip(RoundedCornerShape(2.dp)).background(color).border(1.dp, Ring, RoundedCornerShape(2.dp)))
}

internal fun findPlayer(d: MatchDetail, id: String?, name: String?, side: TeamSide): Player? =
    d.players.firstOrNull { id != null && it.id == id } ?: d.players.firstOrNull { it.side == side && name != null && it.name == name }

internal fun minute(s: Long) = "${s / 60 + 1}'"

/** Substitutes: pick a team with the toggle; shows its bench and the players who were taken off. */
@Composable
private fun SubstitutesSection(detail: MatchDetail, onPlayer: (Player) -> Unit) {
    var side by rememberSaveable { mutableStateOf(TeamSide.A) }
    val m = detail.match
    val team = detail.players.filter { it.side == side }
    val bench = team.filter { it.isSubstitute }.sortedBy { it.jerseyNumber }
    val off = team.filter { !it.isSubstitute && statsFor(it, detail).subbedOff }.sortedBy { it.jerseyNumber }

    Text(
        "SUBSTITUTES", color = GreyText, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp,
        modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp)
    )
    SlidingToggle(
        listOf(m.teamAName, m.teamBName), if (side == TeamSide.A) 0 else 1, { side = if (it == 0) TeamSide.A else TeamSide.B },
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
    )
    if (bench.isEmpty() && off.isEmpty()) {
        Text("No substitutes for this team.", color = GreyText, fontSize = 14.sp, modifier = Modifier.padding(16.dp))
        return
    }
    if (bench.isNotEmpty()) SubHeader("On the bench")
    bench.forEach { p ->
        val st = statsFor(p, detail)
        val subEv = detail.events.filterIsInstance<SubstitutionEvent>().firstOrNull { it.side == side && (it.playerInId == p.id || (it.playerInId == null && it.playerInName == p.name)) }
        val forWhom = subEv?.let { findPlayer(detail, it.playerOutId, it.playerOutName, side)?.let { o -> "#${o.jerseyNumber} ${shortName(o.name)}" } ?: it.playerOutName }
        BenchRow(p, onPlayer) {
            if (st.subbedOn) Text("↑ ${subEv?.let { minute(it.matchTimeSeconds) } ?: ""} for ${forWhom ?: "—"}", color = GreenOn, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            else Text("Unused", color = GreyText, fontSize = 12.sp)
        }
    }
    if (off.isNotEmpty()) SubHeader("Substituted off")
    off.forEach { p ->
        val subEv = detail.events.filterIsInstance<SubstitutionEvent>().firstOrNull { it.side == side && (it.playerOutId == p.id || (it.playerOutId == null && it.playerOutName == p.name)) }
        val repl = subEv?.let { findPlayer(detail, it.playerInId, it.playerInName, side)?.let { n -> "#${n.jerseyNumber} ${shortName(n.name)}" } ?: it.playerInName }
        BenchRow(p, onPlayer) {
            Text("↓ ${subEv?.let { minute(it.matchTimeSeconds) } ?: ""} by ${repl ?: "—"}", color = LiveRed, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SubHeader(text: String) = Text(
    text.uppercase(), color = GreyText, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp,
    modifier = Modifier.fillMaxWidth().background(Hairline.copy(alpha = 0.6f)).padding(horizontal = 16.dp, vertical = 8.dp)
)

@Composable
private fun BenchRow(p: Player, onPlayer: (Player) -> Unit, status: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onPlayer(p) }.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        PlayerAvatar(p.photoUrl, p.name, 36.dp)
        Spacer(Modifier.width(12.dp))
        Text("${p.jerseyNumber}", color = GreyText, fontSize = 13.sp, modifier = Modifier.width(26.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name, color = White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(p.pos?.label ?: p.position, color = GreyText, fontSize = 11.sp)
        }
        status()
    }
}

/** Tap a player: details, and who they were replaced by / came on for. */
@Composable
private fun PlayerCard(p: Player, d: MatchDetail, followed: Boolean, onFollow: (() -> Unit)?, onClose: () -> Unit) {
    val st = statsFor(p, d)
    val subs = d.events.filterIsInstance<SubstitutionEvent>()
    val offEv = subs.firstOrNull { it.side == p.side && (it.playerOutId == p.id || (it.playerOutId == null && it.playerOutName == p.name)) }
    val onEv = subs.firstOrNull { it.side == p.side && (it.playerInId == p.id || (it.playerInId == null && it.playerInName == p.name)) }
    val replacement = offEv?.let { findPlayer(d, it.playerInId, it.playerInName, p.side) }
    val replaced = onEv?.let { findPlayer(d, it.playerOutId, it.playerOutName, p.side) }

    AlertDialog(
        onDismissRequest = onClose, containerColor = SurfaceDark,
        confirmButton = { TextButton(onClick = onClose) { Text("Close", color = White, fontWeight = FontWeight.ExtraBold) } },
        dismissButton = if (onFollow == null) null else ({
            TextButton(onClick = onFollow) {
                Text(if (followed) "Following ✓" else "Follow", color = White, fontWeight = FontWeight.ExtraBold)
            }
        }),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlayerAvatar(p.photoUrl, p.name, 52.dp)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("${p.jerseyNumber}  ${p.name}" + if (p.isCaptain) " (c)" else "", color = White, fontSize = 18.sp, fontWeight = FontWeight.Black)
                    Text(p.pos?.label ?: p.position, color = GreyText, fontSize = 13.sp)
                }
            }
        },
        text = if (offEv == null && onEv == null && timedEvents(p, d).isEmpty()) null else ({
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (offEv != null) {
                    SubLine("↓  Substituted off at ${minute(offEv.matchTimeSeconds)}", LiveRed)
                    Text("Replaced by", color = GreyText, fontSize = 12.sp)
                    Text(
                        replacement?.let { "#${it.jerseyNumber}  ${it.name}" } ?: (offEv.playerInName ?: "—"),
                        color = White, fontSize = 17.sp, fontWeight = FontWeight.Black
                    )
                }
                if (onEv != null) {
                    SubLine("↑  Came on at ${minute(onEv.matchTimeSeconds)}", GreenOn)
                    Text("Replaced", color = GreyText, fontSize = 12.sp)
                    Text(
                        replaced?.let { "#${it.jerseyNumber}  ${it.name}" } ?: (onEv.playerOutName ?: "—"),
                        color = White, fontSize = 17.sp, fontWeight = FontWeight.Black
                    )
                }
                val timed = timedEvents(p, d)
                timed.forEach { (label, secs) ->
                    Row(Modifier.fillMaxWidth()) {
                        Text(label, color = White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text(minute(secs), color = GreyText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        })
    )
}

@Composable
private fun SubLine(text: String, color: Color) = Text(text, color = color, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
