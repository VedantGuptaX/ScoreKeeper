package com.dev.scorekeeper.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SubstitutionEvent(
    override val id: String,
    @SerialName("match_id") val matchId: String = "",
    override val side: TeamSide,
    @SerialName("player_in_id") val playerInId: String? = null,
    @SerialName("player_out_id") val playerOutId: String? = null,
    @SerialName("player_in_name") val playerInName: String? = null,
    @SerialName("player_out_name") val playerOutName: String? = null,
    @SerialName("match_time_seconds") override val matchTimeSeconds: Long = 0,
    override val period: Int = 0
) : MatchEvent
