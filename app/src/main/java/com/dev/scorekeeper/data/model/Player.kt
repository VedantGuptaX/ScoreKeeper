package com.dev.scorekeeper.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Pitch positions a player can be assigned, grouped into lines for the lineup view. */
enum class PlayerPosition(val code: String, val label: String, val line: Line) {
    GK("GK", "Goalkeeper", Line.GK),
    CB("CB", "Centre back", Line.DEF), LB("LB", "Left back", Line.DEF), RB("RB", "Right back", Line.DEF),
    LWB("LWB", "Left wing back", Line.DEF), RWB("RWB", "Right wing back", Line.DEF),
    CDM("CDM", "Defensive midfielder", Line.MID), CM("CM", "Central midfielder", Line.MID),
    CAM("CAM", "Attacking midfielder", Line.MID), LM("LM", "Left midfielder", Line.MID), RM("RM", "Right midfielder", Line.MID),
    LW("LW", "Left winger", Line.FWD), RW("RW", "Right winger", Line.FWD),
    SS("SS", "Second striker", Line.FWD), CF("CF", "Centre forward", Line.FWD), ST("ST", "Striker", Line.FWD);

    enum class Line { GK, DEF, MID, FWD }

    companion object {
        fun fromCode(code: String?): PlayerPosition? = values().firstOrNull { it.code == code }
    }
}

@Serializable
data class Player(
    val id: String,
    @SerialName("match_id") val matchId: String = "",
    val side: TeamSide,
    val name: String = "",
    @SerialName("jersey_number") val jerseyNumber: Int = 0,
    val position: String = "",
    @SerialName("photo_url") val photoUrl: String? = null,
    @SerialName("is_captain") val isCaptain: Boolean = false,
    @SerialName("is_substitute") val isSubstitute: Boolean = false,
    @SerialName("joined_via") val joinedVia: String = "referee"
) {
    val pos: PlayerPosition? get() = PlayerPosition.fromCode(position)
}

/** Result of looking up a join code. */
@Serializable
data class JoinInfo(
    @SerialName("match_id") val matchId: String,
    @SerialName("match_name") val matchName: String,
    @SerialName("team_a") val teamA: String,
    @SerialName("team_b") val teamB: String,
    val status: MatchStatus,
    @SerialName("a_count") val aCount: Int = 0,
    @SerialName("b_count") val bCount: Int = 0
)
