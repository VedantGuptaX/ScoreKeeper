package com.dev.scorekeeper.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One kick of a penalty shoot-out (not part of the regular timeline). */
@Serializable
data class PenaltyEvent(
    val id: String,
    @SerialName("match_id") val matchId: String = "",
    val side: TeamSide,
    @SerialName("player_name") val playerName: String? = null,
    @SerialName("is_goal") val isGoal: Boolean = false,
    @SerialName("penalty_shot_number") val penaltyShotNumber: Int = 0
)

/** A goalkeeper save (not on the main timeline, shown on the lineup). */
@Serializable
data class SaveEvent(
    val id: String,
    @SerialName("match_id") val matchId: String = "",
    val side: TeamSide,
    @SerialName("player_id") val playerId: String? = null,
    @SerialName("player_name") val playerName: String? = null,
    @SerialName("match_time_seconds") val matchTimeSeconds: Long = 0,
    val period: Int = 0
)

/** Everything a viewer needs for the match page. */
data class MatchDetail(
    val match: Match,
    val events: List<MatchEvent>,
    val penalties: List<PenaltyEvent>,
    val players: List<Player> = emptyList(),
    val saves: List<SaveEvent> = emptyList()
)

enum class EventKind(val key: String) { GOAL("goal"), CARD("card"), SUB("sub"), SAVE("save"), PENALTY("penalty") }


/**
 * True when this player has a red card in the match (straight red or second yellow).
 * Identity: by player id when both sides have one, otherwise by name. Mirrors the database rule is_sent_off().
 */
fun MatchDetail.isSentOff(side: TeamSide, playerId: String?, name: String?): Boolean =
    events.filterIsInstance<CardEvent>().any { c ->
        c.side == side && c.cardType == CardType.RED && (
            (playerId != null && c.playerId == playerId) ||
            (name != null && c.playerName == name && (playerId == null || c.playerId == null || c.playerId == playerId))
        )
    }


/** The period an event belongs to; falls back to the time for old data that has none. */
fun MatchEvent.periodIn(match: Match): Int =
    if (period in 1..4) period else if (matchTimeSeconds >= match.halfMinutes * 60L) 2 else 1

/** Events in match order: by period first (extra-time clock times overlap with stoppage time), then by time. */
fun List<MatchEvent>.inMatchOrder(match: Match): List<MatchEvent> = sortedWith(compareBy({ it.periodIn(match) }, { it.matchTimeSeconds }))
