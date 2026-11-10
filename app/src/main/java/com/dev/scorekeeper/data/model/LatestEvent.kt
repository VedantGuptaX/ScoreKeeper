package com.dev.scorekeeper.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The most recent goal or card of a match in progress; shown on the home screen's live card. */
@Serializable
data class LatestEvent(
    @SerialName("match_id") val matchId: String,
    /** "goal" or "card". */
    val kind: String,
    /** The team the event counts for (for an own goal, the team that gets the goal). */
    val side: TeamSide,
    @SerialName("player_name") val playerName: String? = null,
    @SerialName("match_time_seconds") val matchTimeSeconds: Long = 0,
    @SerialName("is_own_goal") val isOwnGoal: Boolean = false,
    @SerialName("card_type") val cardType: CardType? = null
) {
    val minute: Long get() = matchTimeSeconds / 60 + 1
}
