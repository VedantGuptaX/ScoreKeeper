package com.dev.scorekeeper.ui.common

import androidx.compose.foundation.BorderStroke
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

/** Round monogram used instead of a team logo (e.g. "Eagles" -> "EA", "Red Lions" -> "RL"). */
@Composable
fun TeamBadge(name: String, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    val words = name.trim().split(" ").filter { it.isNotEmpty() }
    val initials = when {
        words.size >= 2 -> "${words[0].first()}${words[1].first()}"
        words.size == 1 -> words[0].take(2)
        else -> "?"
    }.uppercase()
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .border(BorderStroke(1.dp, White.copy(alpha = 0.35f)), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(initials, color = White, fontSize = (size.value * 0.38f).sp, fontWeight = FontWeight.Bold)
    }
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
