package com.dev.scorekeeper.ui.viewer.matchdetails

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dev.scorekeeper.data.model.CardEvent
import com.dev.scorekeeper.data.model.CardType
import com.dev.scorekeeper.data.model.GoalEvent
import com.dev.scorekeeper.data.model.MatchDetail
import com.dev.scorekeeper.data.model.MatchStatus
import com.dev.scorekeeper.data.model.SubstitutionEvent
import com.dev.scorekeeper.data.model.TeamSide
import com.dev.scorekeeper.ui.common.TeamBadge
import com.dev.scorekeeper.ui.common.teamColor
import com.dev.scorekeeper.ui.theme.GreyText
import com.dev.scorekeeper.ui.theme.Hairline
import com.dev.scorekeeper.ui.theme.White

private class Stat(val label: String, val a: Int, val b: Int)

/** Team against team on what the referee records: goals, cards, saves, substitutions, then who stood out. */
@Composable
internal fun StatsTab(detail: MatchDetail) {
    val m = detail.match
    if (m.status == MatchStatus.UPCOMING || m.status == MatchStatus.CANCELLED) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                if (m.status == MatchStatus.CANCELLED) "This match was cancelled." else "Stats appear once the match starts.",
                color = GreyText, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(32.dp)
            )
        }
        return
    }
    val goals = detail.events.filterIsInstance<GoalEvent>()
    val cards = detail.events.filterIsInstance<CardEvent>()
    val subs = detail.events.filterIsInstance<SubstitutionEvent>()
    val stats = buildList {
        add(Stat("Goals", goals.count { it.side == TeamSide.A }, goals.count { it.side == TeamSide.B }))
        add(Stat("Yellow cards", cards.count { it.side == TeamSide.A && it.cardType == CardType.YELLOW }, cards.count { it.side == TeamSide.B && it.cardType == CardType.YELLOW }))
        add(Stat("Red cards", cards.count { it.side == TeamSide.A && it.cardType == CardType.RED }, cards.count { it.side == TeamSide.B && it.cardType == CardType.RED }))
        add(Stat("Saves", detail.saves.count { it.side == TeamSide.A }, detail.saves.count { it.side == TeamSide.B }))
        add(Stat("Substitutions", subs.count { it.side == TeamSide.A }, subs.count { it.side == TeamSide.B }))
        if (detail.penalties.isNotEmpty()) add(Stat("Penalties scored", detail.penalties.count { it.side == TeamSide.A && it.isGoal }, detail.penalties.count { it.side == TeamSide.B && it.isGoal }))
    }

    /** The name(s) with the highest count, for "Top scorer" style rows. */
    fun leaders(names: List<String?>, unit: String): String? {
        val counts = names.filterNotNull().filter { it.isNotBlank() }.groupingBy { it }.eachCount()
        val top = counts.values.maxOrNull() ?: return null
        val tied = counts.filterValues { it == top }.keys
        // three or more players level: say how many instead of listing them all
        val who = if (tied.size > 2) "${tied.size} players" else tied.joinToString(", ")
        return who + "  ·  $top $unit" + (if (top == 1) "" else "s") + if (tied.size > 2) " each" else ""
    }
    val performers = listOfNotNull(
        leaders(goals.filter { !it.isOwnGoal }.map { it.playerName }, "goal")?.let { "Top scorer" to it },
        leaders(goals.map { it.assistName }, "assist")?.let { "Most assists" to it },
        leaders(detail.saves.map { it.playerName }, "save")?.let { "Most saves" to it }
    )

    val colorA = teamColor(m.teamAName); val colorB = teamColor(m.teamBName)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TeamBadge(m.teamAName, size = 28.dp)
                Text(m.teamAName, color = White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
            }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                Text(m.teamBName, color = White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.weight(1f, fill = false))
                TeamBadge(m.teamBName, size = 28.dp)
            }
        }
        stats.forEach { StatRow(it, colorA, colorB) }

        if (performers.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                Text("TOP PERFORMERS", color = GreyText, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, modifier = Modifier.padding(bottom = 6.dp))
                performers.forEach { (label, value) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, color = GreyText, fontSize = 14.sp, modifier = Modifier.width(110.dp))
                        Text(value, color = White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun StatRow(s: Stat, colorA: androidx.compose.ui.graphics.Color, colorB: androidx.compose.ui.graphics.Color) {
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("${s.a}", color = if (s.a >= s.b) White else GreyText, fontSize = 17.sp, fontWeight = FontWeight.Black, modifier = Modifier.width(48.dp))
            Text(s.label, color = GreyText, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            Text("${s.b}", color = if (s.b >= s.a) White else GreyText, fontSize = 17.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.End, modifier = Modifier.width(48.dp))
        }
        Spacer(Modifier.height(7.dp))
        Row(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            if (s.a + s.b == 0) Box(Modifier.fillMaxSize().background(White.copy(alpha = 0.12f)))
            else {
                if (s.a > 0) Box(Modifier.weight(s.a.toFloat()).fillMaxHeight().background(colorA))
                if (s.b > 0) Box(Modifier.weight(s.b.toFloat()).fillMaxHeight().background(colorB))
            }
        }
    }
}
