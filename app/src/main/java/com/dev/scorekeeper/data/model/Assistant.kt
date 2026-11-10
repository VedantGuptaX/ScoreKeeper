package com.dev.scorekeeper.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** An assistant referee of a match (only the referee sees this list). */
@Serializable
data class Assistant(
    @SerialName("user_id") val userId: String,
    val email: String? = null,
    @SerialName("joined_at") val joinedAt: String? = null
)

/** One official named on the match report, e.g. role "Referee", email "ref@club.com". */
@Serializable
data class Official(val role: String, val email: String? = null)
