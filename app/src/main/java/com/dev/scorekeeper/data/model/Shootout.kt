package com.dev.scorekeeper.data.model

/**
 * Penalty shoot-out state, following the standard rules:
 * teams alternate (A first); 5 kicks each; it ends early once one side can no longer catch up;
 * if still level after 5 each, sudden death: decided after any complete round with different scores.
 * The same rules are enforced by the database (shootout_state), this copy drives the UI.
 */
data class ShootoutState(
    val nextSide: TeamSide,
    val aTaken: Int, val bTaken: Int,
    val aGoals: Int, val bGoals: Int,
    val decided: Boolean,
    val winner: TeamSide?,
    val suddenDeath: Boolean
)

fun shootoutState(kicks: List<PenaltyEvent>): ShootoutState {
    val a = kicks.filter { it.side == TeamSide.A }
    val b = kicks.filter { it.side == TeamSide.B }
    val at = a.size; val bt = b.size
    val ag = a.count { it.isGoal }; val bg = b.count { it.isGoal }
    val remA = maxOf(5 - at, 0); val remB = maxOf(5 - bt, 0)

    var winner: TeamSide? = null
    if (at <= 5 && bt <= 5 && !(at == 5 && bt == 5 && ag == bg)) {
        if (ag > bg + remB) winner = TeamSide.A else if (bg > ag + remA) winner = TeamSide.B
    } else if (at == bt && ag != bg) {
        winner = if (ag > bg) TeamSide.A else TeamSide.B
    }
    return ShootoutState(
        nextSide = if (at <= bt) TeamSide.A else TeamSide.B,
        aTaken = at, bTaken = bt, aGoals = ag, bGoals = bg,
        decided = winner != null, winner = winner,
        suddenDeath = at >= 5 && bt >= 5
    )
}
