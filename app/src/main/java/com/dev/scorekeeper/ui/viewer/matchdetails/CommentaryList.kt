package com.dev.scorekeeper.ui.viewer.matchdetails

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dev.scorekeeper.data.model.CardEvent
import com.dev.scorekeeper.data.model.CardType
import com.dev.scorekeeper.data.model.GoalEvent
import com.dev.scorekeeper.data.model.MatchDetail
import com.dev.scorekeeper.data.model.MatchEvent
import com.dev.scorekeeper.data.model.MatchStatus
import com.dev.scorekeeper.data.model.SubstitutionEvent
import com.dev.scorekeeper.data.model.TeamSide
import com.dev.scorekeeper.data.model.periodIn
import com.dev.scorekeeper.ui.theme.CardYellow
import com.dev.scorekeeper.ui.theme.GreyText
import com.dev.scorekeeper.ui.theme.Hairline
import com.dev.scorekeeper.ui.theme.LiveRed
import com.dev.scorekeeper.ui.theme.White

private enum class Kind { PLAIN, GOAL, YELLOW, RED, SUB }
private class Line(val key: String, val label: String, val text: String, val kind: Kind)

/** The match told in sentences, newest first: "36' Goal! #9 Rahul scores for Eagles. Eagles 2–2 Sharks." */
internal fun LazyListScope.commentary(detail: MatchDetail) {
    val m = detail.match
    fun team(side: TeamSide) = if (side == TeamSide.A) m.teamAName else m.teamBName

    // score after each goal, in the order they were scored
    var a = 0; var b = 0
    val scoreAfter = HashMap<String, String>()
    detail.events.filterIsInstance<GoalEvent>().sortedBy { it.matchTimeSeconds }.forEach { g ->
        if (g.side == TeamSide.A) a++ else b++
        scoreAfter[g.id] = "${m.teamAName} $a–$b ${m.teamBName}"
    }

    fun line(e: MatchEvent): Line {
        val minute = "${e.matchTimeSeconds / 60 + 1}'"
        return when (e) {
            is GoalEvent -> {
                val who = e.playerName ?: "A player"
                val text = if (e.isOwnGoal) "Own goal! $who puts the ball into their own net, and ${team(e.side)} get the goal."
                else "Goal! $who scores for ${team(e.side)}." + (e.assistName?.takeIf { it.isNotBlank() }?.let { " Assisted by $it." } ?: "")
                Line(e.id, minute, "$text ${scoreAfter[e.id].orEmpty()}.", Kind.GOAL)
            }
            is CardEvent -> {
                val who = e.playerName ?: "A player"
                when {
                    e.isSecondYellow -> Line(e.id, minute, "Second yellow card for $who (${team(e.side)}). $who is sent off.", Kind.RED)
                    e.cardType == CardType.RED -> Line(e.id, minute, "Red card! $who (${team(e.side)}) is sent off.", Kind.RED)
                    else -> Line(e.id, minute, "Yellow card for $who (${team(e.side)}).", Kind.YELLOW)
                }
            }
            is SubstitutionEvent -> Line(
                e.id, minute,
                "Substitution, ${team(e.side)}: ${e.playerInName ?: "a player"} comes on for ${e.playerOutName ?: "a player"}.", Kind.SUB
            )
        }
    }

    fun inPeriods(vararg p: Int) = detail.events.filter { it.periodIn(m) in p }.sortedByDescending { it.matchTimeSeconds }.map(::line)

    // penalty shoot-out kicks with the running shoot-out score
    var pa = 0; var pb = 0
    val shootout = detail.penalties.sortedWith(compareBy({ it.penaltyShotNumber }, { it.side })).map { p ->
        if (p.isGoal) { if (p.side == TeamSide.A) pa++ else pb++ }
        val who = p.playerName ?: "the taker"
        Line("pen-${p.id}", "${p.penaltyShotNumber}", "Penalty ${p.penaltyShotNumber}, ${team(p.side)}: $who ${if (p.isGoal) "scores" else "misses"}. Shoot-out $pa–$pb.", if (p.isGoal) Kind.GOAL else Kind.PLAIN)
    }.reversed()

    val score = "${m.teamAName} ${m.teamAScore}–${m.teamBScore} ${m.teamBName}"
    val status: Pair<String, String>? = when (m.status) {
        MatchStatus.HALFTIME -> "HT" to "Half time. $score."
        MatchStatus.FULLTIME_REGULAR -> "FT" to "Full time. $score."
        MatchStatus.FULLTIME_EXTRA -> "AET" to "Full time after extra time. $score."
        MatchStatus.PENALTY_SHOOTOUT -> "PEN" to "The penalty shoot-out is under way. $score."
        MatchStatus.FINISHED -> "FT" to ("Full time. $score." + if (m.hasPenalties) {
            val winner = if (m.teamAPenaltyScore > m.teamBPenaltyScore) m.teamAName else m.teamBName
            " $winner win ${maxOf(m.teamAPenaltyScore, m.teamBPenaltyScore)}–${minOf(m.teamAPenaltyScore, m.teamBPenaltyScore)} on penalties."
        } else "")
        MatchStatus.CANCELLED -> "" to "This match was cancelled."
        else -> null
    }
    val started = m.status != MatchStatus.UPCOMING && m.status != MatchStatus.CANCELLED
    val kickoff = if (started) listOf(Line("kickoff", "1'", "Kick-off. ${m.teamAName} v ${m.teamBName}.", Kind.PLAIN)) else emptyList()

    if (status == null && detail.events.isEmpty() && detail.penalties.isEmpty()) {
        item(key = "c_empty") {
            Text(
                if (m.status == MatchStatus.UPCOMING) "Commentary starts at kick-off." else "No commentary yet.", color = GreyText, fontSize = 15.sp,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp)
            )
        }
        return
    }
    status?.let { (label, text) -> item(key = "c_status") { CommentaryRow(Line("status", label, text, Kind.PLAIN), emphasis = true) } }
    fun section(title: String, lines: List<Line>) {
        if (lines.isEmpty()) return
        item(key = "c_h_$title") {
            Text(
                title.uppercase(), color = GreyText, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp,
                modifier = Modifier.fillMaxWidth().background(Hairline.copy(alpha = 0.6f)).padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
        items(lines, key = { it.key }) { CommentaryRow(it) }
    }
    section("Penalty shoot-out", shootout)
    section("Extra time", inPeriods(3, 4))
    section("Second half", inPeriods(2))
    section("First half", inPeriods(1) + kickoff)
}

@Composable
private fun CommentaryRow(l: Line, emphasis: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.Top) {
        Text(l.label, color = if (emphasis) White else GreyText, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.width(44.dp).padding(top = 2.dp))
        when (l.kind) {
            Kind.GOAL -> Text("⚽", fontSize = 14.sp, modifier = Modifier.padding(end = 8.dp))
            Kind.YELLOW -> Box(Modifier.padding(end = 8.dp, top = 2.dp).size(width = 9.dp, height = 13.dp).background(CardYellow, RoundedCornerShape(2.dp)))
            Kind.RED -> Box(Modifier.padding(end = 8.dp, top = 2.dp).size(width = 9.dp, height = 13.dp).background(LiveRed, RoundedCornerShape(2.dp)))
            Kind.SUB -> Text("⇄", color = GreyText, fontSize = 14.sp, modifier = Modifier.padding(end = 8.dp))
            Kind.PLAIN -> {}
        }
        Text(
            l.text, color = if (l.kind == Kind.GOAL || emphasis) White else White.copy(alpha = 0.85f), fontSize = 14.sp, lineHeight = 20.sp,
            fontWeight = if (l.kind == Kind.GOAL || emphasis) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f)
        )
    }
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(White.copy(alpha = 0.1f)))
}
