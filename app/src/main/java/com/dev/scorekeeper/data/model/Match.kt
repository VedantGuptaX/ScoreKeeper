package com.dev.scorekeeper.data.model

import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class MatchStatus {
    UPCOMING,           // Set up but not started
    LIVE,               // Ball in play (1st or 2nd half, see Match.period)
    HALFTIME,
    FULLTIME_REGULAR,   // Regulation over; waiting for finish, extra time or penalties
    FULLTIME_EXTRA,     // Extra time over (a level score goes straight to penalties)
    PENALTY_SHOOTOUT,
    FINISHED,
    CANCELLED           // called off before kick-off; can be reinstated
}

@Serializable
enum class TeamSide { A, B }

/** Row of the `matches` table. Viewers read it live; only the owning referee can change it. */
@Serializable
data class Match(
    val id: String,
    /** Short unique ID shown on cards and searchable, e.g. SK-7K2M9Q. */
    @SerialName("match_code") val matchCode: String = "",
    @SerialName("referee_id") val refereeId: String = "",
    @SerialName("match_name") val matchName: String = "",
    val location: String = "",
    @SerialName("total_duration_minutes") val totalDurationMinutes: Int = 90,
    /** Frozen clock base. While [clockRunning], elapsed = base + (now - [clockStartedAt]). */
    @SerialName("current_time_seconds") val currentTimeSeconds: Long = 0,
    val status: MatchStatus = MatchStatus.UPCOMING,
    /** 0 = not started, 1 = first half, 2 = second half, 3 / 4 = extra-time halves. */
    val period: Int = 0,
    @SerialName("clock_running") val clockRunning: Boolean = false,
    @SerialName("clock_started_at") val clockStartedAt: Instant? = null,
    @SerialName("max_substitutions") val maxSubstitutions: Int = 5,
    /** When the referee says the match starts (optional). Matches are still started by hand. */
    @SerialName("kickoff_at") val kickoffAt: Instant? = null,
    /** Minutes per extra-time half (0 = no extra time was played). */
    @SerialName("extra_time_minutes") val extraTimeMinutes: Int = 0,
    @SerialName("team_a_formation") val teamAFormation: String = Formation.DEFAULT,
    @SerialName("team_b_formation") val teamBFormation: String = Formation.DEFAULT,
    @SerialName("team_a_name") val teamAName: String = "",
    @SerialName("team_a_logo_url") val teamALogoUrl: String = "",
    @SerialName("team_a_score") val teamAScore: Int = 0,
    @SerialName("team_a_penalty_score") val teamAPenaltyScore: Int = 0,
    @SerialName("team_b_name") val teamBName: String = "",
    @SerialName("team_b_logo_url") val teamBLogoUrl: String = "",
    @SerialName("team_b_score") val teamBScore: Int = 0,
    @SerialName("team_b_penalty_score") val teamBPenaltyScore: Int = 0,
    @SerialName("halftime_extra_time_seconds") val halftimeExtraTimeSeconds: Long = 0,
    @SerialName("fulltime_extra_time_seconds") val fulltimeExtraTimeSeconds: Long = 0,
    @SerialName("penalty_shootout_total_shots") val penaltyShootoutTotalShots: Int = 0,
    @SerialName("current_penalty_round") val currentPenaltyRound: Int = 0,
    @SerialName("created_at") val createdAt: Instant? = null,
    /** When this match is deleted permanently (3 days after it finishes). */
    @SerialName("expires_at") val expiresAt: Instant? = null
) {
    val halfMinutes: Int get() = totalDurationMinutes / 2

    val isInProgress: Boolean
        get() = status == MatchStatus.LIVE || status == MatchStatus.HALFTIME || status == MatchStatus.PENALTY_SHOOTOUT ||
            status == MatchStatus.FULLTIME_REGULAR || status == MatchStatus.FULLTIME_EXTRA

    val hasPenalties: Boolean
        get() = status == MatchStatus.PENALTY_SHOOTOUT || penaltyShootoutTotalShots > 0

    fun elapsedSeconds(now: Instant = Clock.System.now()): Long {
        val running = if (clockRunning && clockStartedAt != null)
            (now - clockStartedAt).inWholeSeconds.coerceAtLeast(0) else 0
        return currentTimeSeconds + running
    }

    /** Football-style minute label: 34', 45+2', 90+4'. Null when the clock is not meaningful. */
    fun minuteLabel(now: Instant = Clock.System.now()): String? {
        if (status != MatchStatus.LIVE) return null
        val minute = (elapsedSeconds(now) / 60 + 1).toInt()
        // the minute at which the current period is nominally over; later minutes are shown as "end+n'"
        val periodEnd = when (period) {
            1 -> halfMinutes
            2 -> totalDurationMinutes
            3 -> totalDurationMinutes + extraTimeMinutes
            4 -> totalDurationMinutes + 2 * extraTimeMinutes
            else -> Int.MAX_VALUE
        }
        return if (minute > periodEnd) "$periodEnd+${minute - periodEnd}'" else "$minute'"
    }
}
