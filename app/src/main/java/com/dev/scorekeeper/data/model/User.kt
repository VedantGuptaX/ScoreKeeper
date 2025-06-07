package com.dev.scorekeeper.data.model

/**
 * Represents a user in the ScoreKeeper app, primarily for referee authentication.
 *
 * @property uid Unique Firebase User ID for the referee.
 * @property email The referee's email address.
 * @property username The referee's chosen username (optional).
 */
data class User(
    val uid: String = "",
    val email: String? = null,
    val username: String? = null
)
