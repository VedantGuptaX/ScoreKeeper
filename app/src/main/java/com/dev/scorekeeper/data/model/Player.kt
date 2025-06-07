package com.dev.scorekeeper.data.model

/**
 * Represents an individual player participating in a match.
 * This model will be stored in a sub-collection under each match document.
 *
 * @property playerId Unique ID for the player within the context of a match.
 * @property name The player's full name.
 * @property jerseyNumber The player's jersey number.
 * @property position The player's primary position (e.g., "Forward", "Defender").
 * @property teamId The ID of the team this player belongs to.
 * @property isCaptain Boolean indicating if this player is the team captain.
 * @property isSubstitute Boolean indicating if this player starts as a substitute.
 * @property isActiveOnField Boolean indicating if the player is currently on the field.
 * Updated during substitutions.
 * @property goalsScored The total goals scored by this player in the current match.
 * @property yellowCards The total yellow cards received by this player in the current match.
 * @property redCards The total red cards received by this player in the current match.
 */
data class Player(
    val playerId: String = "",
    val name: String = "",
    val jerseyNumber: Int = 0,
    val position: String = "",
    val teamId: String = "", // Refers to TeamStatus.id in Match or Team.teamId
    val isCaptain: Boolean = false,
    val isSubstitute: Boolean = false,
    val isActiveOnField: Boolean = false, // True if currently on field, false if subbed out/unused sub
    val goalsScored: Int = 0,
    val yellowCards: Int = 0,
    val redCards: Int = 0
)
