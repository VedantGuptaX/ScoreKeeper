package com.dev.scorekeeper.data.offline

import com.dev.scorekeeper.data.model.Match
import com.dev.scorekeeper.data.model.MatchStatus
import com.dev.scorekeeper.data.model.TeamSide
import kotlinx.datetime.Instant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * What the match will look like once the waiting actions are sent. Used only to keep the referee's screen moving
 * while offline (phase buttons, score, clock); the server remains the source of truth and replays the same actions.
 * Mirrors the server's phase rules for the actions a referee takes in a normal match.
 */
object OptimisticMatch {

    fun apply(match: Match, pending: List<QueuedOp>): Match =
        pending.filter { it.matchId == match.id }.fold(match) { m, op -> applyOne(m, op) }

    private fun applyOne(m: Match, op: QueuedOp): Match {
        val at = Instant.fromEpochMilliseconds(op.atMillis)
        return when (op.kind) {
            OpKind.SET_STATUS -> runCatching { MatchStatus.valueOf(op.args.str("status") ?: "") }
                .map { toStatus(m, it, at) }.getOrDefault(m)
            OpKind.START_EXTRA_TIME -> {
                val minutes = op.args["minutes"]?.jsonPrimitive?.intOrNull ?: return m
                m.copy(
                    status = MatchStatus.LIVE, period = 3, extraTimeMinutes = minutes,
                    currentTimeSeconds = m.totalDurationMinutes * 60L, clockRunning = true, clockStartedAt = at
                )
            }
            OpKind.GOAL -> {
                val side = TeamSide.entries.firstOrNull { it.name == op.args.str("side") } ?: return m
                if (side == TeamSide.A) m.copy(teamAScore = m.teamAScore + 1) else m.copy(teamBScore = m.teamBScore + 1)
            }
            else -> m
        }
    }

    private fun toStatus(m: Match, to: MatchStatus, at: Instant): Match {
        val elapsed = if (m.clockRunning && m.clockStartedAt != null) maxOf(0L, (at - m.clockStartedAt).inWholeSeconds) else 0L
        return if (to == MatchStatus.LIVE) {
            m.copy(
                status = MatchStatus.LIVE,
                period = when { m.status == MatchStatus.UPCOMING -> 1; m.period == 3 -> 4; else -> 2 },
                currentTimeSeconds = when {
                    m.status == MatchStatus.UPCOMING -> 0
                    m.period == 3 -> maxOf(m.currentTimeSeconds, (m.totalDurationMinutes + m.extraTimeMinutes) * 60L)
                    else -> maxOf(m.currentTimeSeconds, m.totalDurationMinutes * 30L)
                },
                clockRunning = true, clockStartedAt = at
            )
        } else {
            val stopped = m.copy(status = to, currentTimeSeconds = m.currentTimeSeconds + elapsed, clockRunning = false, clockStartedAt = null)
            // still level after extra time: straight to penalties (same rule as the server)
            if (to == MatchStatus.FULLTIME_EXTRA && stopped.teamAScore == stopped.teamBScore) stopped.copy(status = MatchStatus.PENALTY_SHOOTOUT) else stopped
        }
    }

    /** True if a waiting action changes something this simulation cannot show (undo, cancel, clock fix...). */
    fun needsServer(pending: List<QueuedOp>, matchId: String): Boolean =
        pending.any { it.matchId == matchId && it.kind in OpKind.NOT_SIMULATED }

    private fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull
}
