package com.dev.scorekeeper.data.model

/**
 * Represents a football team participating in a match.
 *
 * @property teamId Unique ID for the team.
 * @property name The name of the team (e.g., "Eagles").
 * @property logoUrl URL to the team's logo image (optional, e.g., in Firebase Storage).
 * @property players List of player IDs belonging to this team. Actual player details are in the Player model.
 */
data class Team(
    val teamId: String = "",
    val name: String = "",
    val logoUrl: String = "",
    val playerIds: List<String> = emptyList() // List of player UIDs or custom IDs belonging to this team
)
