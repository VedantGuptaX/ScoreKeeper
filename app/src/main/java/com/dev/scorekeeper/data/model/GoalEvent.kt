package com.dev.scorekeeper.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Anything that shows on the match timeline. */
sealed interface MatchEvent {
    val id: String
    val side: TeamSide
    val matchTimeSeconds: Long
    /** 1/2 = halves, 3/4 = extra time, 0 = unknown (derived from the time). */
    val period: Int
}

@Serializable
data class GoalEvent(
    override val id: String,
    @SerialName("match_id") val matchId: String = "",
    override val side: TeamSide,
    @SerialName("player_name") val playerName: String? = null,
    @SerialName("scorer_player_id") val scorerPlayerId: String? = null,
    @SerialName("assist_player_id") val assistPlayerId: String? = null,
    @SerialName("assist_name") val assistName: String? = null,
    @SerialName("is_own_goal") val isOwnGoal: Boolean = false,
    @SerialName("match_time_seconds") override val matchTimeSeconds: Long = 0,
    override val period: Int = 0
) : MatchEvent
