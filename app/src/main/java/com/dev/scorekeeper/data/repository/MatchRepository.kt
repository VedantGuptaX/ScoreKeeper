package com.dev.scorekeeper.data.repository

import com.dev.scorekeeper.data.model.CardType
import com.dev.scorekeeper.data.model.EventKind
import com.dev.scorekeeper.data.model.JoinInfo
import com.dev.scorekeeper.data.model.Match
import com.dev.scorekeeper.data.model.MatchDetail
import com.dev.scorekeeper.data.model.MatchStatus
import com.dev.scorekeeper.data.model.TeamSide
import kotlinx.coroutines.flow.Flow

/** What viewers see is this many seconds behind the referee. Must match viewer_delay_seconds() in the database. */
const val VIEWER_DELAY_SECONDS = 30

/**
 * Viewer API (public, realtime), player join API (needs a join code) and referee API (needs login).
 * Rules and permissions are enforced by Supabase RLS and the SQL functions in supabase/migrations.
 */
interface MatchRepository {
    // ---- Viewer: always [VIEWER_DELAY_SECONDS] behind the referee (enforced by the server) ----
    fun observeMatches(): Flow<List<Match>>
    fun observeMatchDetail(matchId: String): Flow<MatchDetail>

    // ---- Referee / admin: live, no delay ----
    fun observeManagedMatch(matchId: String): Flow<MatchDetail>
    suspend fun matchDetail(matchId: String): MatchDetail

    // ---- Player join (anonymous, via the referee's join code) ----
    suspend fun joinInfo(code: String): JoinInfo
    /** Returns a private withdraw code that only this player holds. */
    suspend fun joinMatch(code: String, side: TeamSide, name: String, number: Int, position: String, photoUrl: String?): String
    suspend fun withdrawFromMatch(withdrawToken: String)
    suspend fun uploadPhoto(bytes: ByteArray): String

    // ---- Referee: matches ----
    fun observeMyMatches(): Flow<List<Match>>
    suspend fun hostMatch(name: String, location: String, durationMinutes: Int, teamA: String, teamB: String, maxSubstitutions: Int = 99, formationA: String = "4-4-2", formationB: String = "4-4-2"): String
    suspend fun updateMatch(matchId: String, name: String, location: String, teamA: String, teamB: String, formationA: String, formationB: String)
    suspend fun deleteMatch(matchId: String)
    suspend fun joinCode(matchId: String): String?

    // ---- Referee: lifecycle & clock ----
    suspend fun setMatchStatus(matchId: String, status: MatchStatus)
    suspend fun revertStatus(matchId: String)   // also reinstates a cancelled match
    /** Calls off a match that has not started. */
    suspend fun cancelMatch(matchId: String)
    /** Ends a shoot-out started by mistake as a draw (kicks are discarded). */
    suspend fun finishAsDraw(matchId: String)
    suspend fun isAdmin(): Boolean
    suspend fun setClock(matchId: String, seconds: Long)
    /** Added (stoppage) time for a half, 0-15 minutes. */
    suspend fun setExtraTime(matchId: String, half: Int, seconds: Long)
    /** Extra time after a level full time: [minutesPerHalf] + [minutesPerHalf]. Still level afterwards = straight to penalties. */
    suspend fun startExtraTime(matchId: String, minutesPerHalf: Int)

    // ---- Referee: roster ----
    suspend fun addPlayer(matchId: String, side: TeamSide, name: String, number: Int, position: String, photoUrl: String?, substitute: Boolean, captain: Boolean)
    suspend fun removePlayer(playerId: String)
    /** Drag & drop: change a player's team, position and starter/substitute status. */
    suspend fun movePlayer(playerId: String, side: TeamSide, position: String, substitute: Boolean)

    // ---- Referee: events (goal side = team credited) ----
    suspend fun addGoal(matchId: String, side: TeamSide, playerId: String?, playerName: String?, assistId: String?, assistName: String?, ownGoal: Boolean = false)
    suspend fun addCard(matchId: String, side: TeamSide, card: CardType, playerId: String?, playerName: String?)
    suspend fun addSubstitution(matchId: String, side: TeamSide, inId: String?, inName: String, outId: String?, outName: String)
    suspend fun addSave(matchId: String, side: TeamSide, playerId: String?, playerName: String?)
    suspend fun deleteEvent(matchId: String, kind: EventKind, eventId: String)
    suspend fun addPenaltyKick(matchId: String, side: TeamSide, isGoal: Boolean, playerName: String? = null)
}
