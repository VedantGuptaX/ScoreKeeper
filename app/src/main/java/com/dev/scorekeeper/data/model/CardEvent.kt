package com.dev.scorekeeper.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class CardType { YELLOW, RED }

@Serializable
data class CardEvent(
    override val id: String,
    @SerialName("match_id") val matchId: String = "",
    override val side: TeamSide,
    @SerialName("card_type") val cardType: CardType = CardType.YELLOW,
    @SerialName("player_name") val playerName: String? = null,
    @SerialName("player_receiver_id") val playerId: String? = null,
    @SerialName("is_second_yellow") val isSecondYellow: Boolean = false,
    @SerialName("match_time_seconds") override val matchTimeSeconds: Long = 0,
    override val period: Int = 0
) : MatchEvent
