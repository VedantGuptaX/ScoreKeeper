package com.dev.scorekeeper.data.offline

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * One referee action waiting to be sent. [atMillis] is the moment the referee tapped it (server-adjusted),
 * so the server can replay it "as of" that moment; [id] makes a retry harmless (the server applies it once).
 */
@Serializable
data class QueuedOp(
    val id: String,
    val userId: String,
    val matchId: String,
    val kind: String,
    val args: JsonObject,
    val atMillis: Long
)

/** Actions that change the match phase / clock; their effect is simulated on screen until they are synced. */
object OpKind {
    const val SET_STATUS = "set_status"
    const val REVERT_STATUS = "revert_status"
    const val CANCEL_MATCH = "cancel_match"
    const val FINISH_AS_DRAW = "finish_as_draw"
    const val SET_CLOCK = "set_clock"
    const val ADDED_TIME = "added_time"
    const val START_EXTRA_TIME = "start_extra_time"
    const val GOAL = "goal"
    const val CARD = "card"
    const val SUB = "sub"
    const val SAVE = "save"
    const val PENALTY = "penalty"
    const val DELETE_EVENT = "delete_event"

    /** Kinds the on-screen simulation cannot reproduce; while one is pending the phase buttons wait for the sync. */
    val NOT_SIMULATED = setOf(REVERT_STATUS, CANCEL_MATCH, FINISH_AS_DRAW, SET_CLOCK)
}

/** An action the server refused when it was finally sent (e.g. "Goals can only be scored while the match is live"). */
data class Rejection(val op: QueuedOp, val message: String)
