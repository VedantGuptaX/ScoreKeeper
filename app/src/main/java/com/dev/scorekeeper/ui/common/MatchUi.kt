package com.dev.scorekeeper.ui.common

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import com.dev.scorekeeper.ui.theme.GreyText
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dev.scorekeeper.data.model.Match
import com.dev.scorekeeper.data.model.MatchStatus
import com.dev.scorekeeper.ui.theme.White
import kotlinx.coroutines.delay
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlin.time.Duration.Companion.seconds

private val CrestColors = listOf(
    0xFFF5A623, 0xFF2D9CDB, 0xFFE8743B, 0xFF9B6BE8, 0xFF4FB37A,
    0xFFC98A5B, 0xFFD95763, 0xFF2BB3B1, 0xFFE06AA8, 0xFFA3B83B
).map { Color(it) }

/** A steady colour for a team, taken from its name, so the same team always looks the same. */
fun teamColor(name: String): Color = CrestColors[(name.trim().lowercase().hashCode() and 0x7fffffff) % CrestColors.size]

/** Round monogram used instead of a team logo (e.g. "Eagles" -> "EA", "Red Lions" -> "RL"), ringed in the team's colour. */
@Composable
fun TeamBadge(name: String, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    val words = name.trim().split(" ").filter { it.isNotEmpty() }
    val initials = when {
        words.size >= 2 -> "${words[0].first()}${words[1].first()}"
        words.size == 1 -> words[0].take(2)
        else -> "?"
    }.uppercase()
    val tint = teamColor(name)
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.16f))
            .border(BorderStroke(if (size < 28.dp) 1.5.dp else 2.dp, tint), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(initials, color = White, fontSize = (size.value * 0.38f).sp, fontWeight = FontWeight.Bold)
    }
}

/**
 * Minute bar for regular time: fills as the match goes on, with a tick at half time.
 * Draws nothing in extra time or a shoot-out, where a 90-minute bar would be wrong.
 */
@Composable
fun MatchProgress(match: Match, now: Instant, modifier: Modifier = Modifier, showLabels: Boolean = false) {
    if (match.period >= 3 || match.status !in listOf(MatchStatus.LIVE, MatchStatus.HALFTIME, MatchStatus.FULLTIME_REGULAR)) return
    val target = if (match.status == MatchStatus.FULLTIME_REGULAR) 1f
        else (match.elapsedSeconds(now) / (match.totalDurationMinutes * 60f)).coerceIn(0f, 1f)
    val fraction by animateFloatAsState(target, tween(700), label = "match_progress")
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(9.dp)) {
            val bar = 3.dp.toPx(); val y = (size.height - bar) / 2
            drawRoundRect(White.copy(alpha = 0.18f), Offset(0f, y), Size(size.width, bar), CornerRadius(bar / 2))
            drawRoundRect(White, Offset(0f, y), Size(size.width * fraction, bar), CornerRadius(bar / 2))
            drawRect(White.copy(alpha = 0.5f), Offset(size.width / 2 - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))   // half time
        }
        if (showLabels) Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            val label = TextStyle(color = GreyText, fontSize = 10.sp)
            Text("0'", style = label); Text("HT", style = label); Text("${match.totalDurationMinutes}'", style = label)
        }
    }
}

/** A score that rolls up when it changes. */
@Composable
fun AnimatedScore(text: String, color: Color, fontSize: TextUnit, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = text,
        transitionSpec = { (slideInVertically { it } + fadeIn()) togetherWith (slideOutVertically { -it } + fadeOut()) },
        modifier = modifier, label = "score"
    ) { t -> Text(t, color = color, fontSize = fontSize, fontWeight = FontWeight.Black) }
}

/**
 * Ticks once per second while [active]; used for the live match minute.
 * Viewer screens pass [delaySeconds] so the clock is as far behind as the data is.
 */
@Composable
fun rememberNow(active: Boolean, delaySeconds: Int = 0): State<Instant> {
    val now = remember { mutableStateOf(Clock.System.now() - delaySeconds.seconds) }
    LaunchedEffect(active, delaySeconds) {
        while (active) {
            now.value = Clock.System.now() - delaySeconds.seconds
            delay(1_000)
        }
    }
    return now
}

/** Short status shown in the left column of a match row / under the score. */
fun Match.statusLabel(now: Instant): String = when (status) {
    MatchStatus.LIVE -> (if (period >= 3) "ET " else "") + (minuteLabel(now) ?: "LIVE")
    MatchStatus.HALFTIME -> if (period >= 3) "ET HT" else "HT"
    MatchStatus.FULLTIME_REGULAR -> "FT"
    MatchStatus.FULLTIME_EXTRA -> "AET"
    MatchStatus.PENALTY_SHOOTOUT -> "PEN"
    MatchStatus.FINISHED -> "FT"
    MatchStatus.UPCOMING -> "—"
    MatchStatus.CANCELLED -> "Cancelled"
}
