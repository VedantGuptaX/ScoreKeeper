package com.dev.scorekeeper.data.repository

import com.dev.scorekeeper.data.model.CardEvent
import com.dev.scorekeeper.data.model.Assistant
import com.dev.scorekeeper.data.model.CardType
import com.dev.scorekeeper.data.model.Official
import com.dev.scorekeeper.data.model.EventKind
import com.dev.scorekeeper.data.model.JoinInfo
import com.dev.scorekeeper.data.model.Player
import com.dev.scorekeeper.data.model.SaveEvent
import com.dev.scorekeeper.data.model.GoalEvent
import com.dev.scorekeeper.data.model.Match
import com.dev.scorekeeper.data.model.MatchDetail
import com.dev.scorekeeper.data.model.MatchEvent
import com.dev.scorekeeper.data.model.MatchStatus
import com.dev.scorekeeper.data.model.PenaltyEvent
import com.dev.scorekeeper.data.model.SubstitutionEvent
import com.dev.scorekeeper.data.model.TeamSide
import com.dev.scorekeeper.data.model.TeamSide.A
import com.dev.scorekeeper.data.model.TeamSide.B
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline simulation used by "Demo mode". One match is live with a ticking clock, and every few
 * seconds a new goal / card / substitution is "played" so the realtime UI can be tested anywhere.
 */
@Singleton
class DemoMatchRepository @Inject constructor() : MatchRepository {

    private val appStart: Instant = Clock.System.now()

    // Scripted live events: tick (10s steps) at which each one happens.
    private val script: List<Pair<Int, (Long) -> MatchEvent>> = listOf(
        3 to { t -> GoalEvent("dl-s1", side = B, playerName = "#10 Imran", matchTimeSeconds = t) },
        5 to { t -> CardEvent("dl-s2", side = A, cardType = CardType.YELLOW, playerName = "#5 Dev", matchTimeSeconds = t) },
        7 to { t -> GoalEvent("dl-s3", side = A, playerName = "#9 Rahul", matchTimeSeconds = t) },
        9 to { t -> SubstitutionEvent("dl-s4", side = B, playerInName = "#17 Zaid", playerOutName = "#8 Omar", matchTimeSeconds = t) },
        11 to { t -> GoalEvent("dl-s5", side = A, playerName = "#7 Arjun", matchTimeSeconds = t) },
    )

    private fun liveEvents(tick: Int): List<MatchEvent> {
        val base = listOf(
            GoalEvent("dl-1", side = A, playerName = "I. Williams", scorerPlayerId = "da-9", assistPlayerId = "da-11", assistName = "M. Sannadi", matchTimeSeconds = 7 * 60L),
            CardEvent("dl-2", side = B, cardType = CardType.YELLOW, playerName = "L. Sucic", playerId = "db-6", matchTimeSeconds = 12 * 60L),
            GoalEvent("dl-3", side = B, playerName = "M. Oyarzabal", scorerPlayerId = "db-10", matchTimeSeconds = 19 * 60L),
            SubstitutionEvent("dl-4", side = A, playerInId = "da-14", playerOutId = "da-6", playerInName = "Sub Player", playerOutName = "P. Canales", matchTimeSeconds = 31 * 60L),
        )
        val elapsed = 34 * 60L + tick * 10L
        return base + script.filter { it.first <= tick }.map { it.second(34 * 60L + it.first * 10L) }
            .filter { it.matchTimeSeconds <= elapsed }
    }

    private fun live(tick: Int): Pair<Match, List<MatchEvent>> {
        val events = liveEvents(tick)
        val a = events.count { it is GoalEvent && it.side == A }
        val b = events.count { it is GoalEvent && it.side == B }
        val m = Match(
            id = "demo-live", matchCode = "SK-L1VE42", matchName = "Demo · City League Final", location = "Main Stadium",
            status = MatchStatus.LIVE, period = 1, currentTimeSeconds = 34 * 60L, clockRunning = true, clockStartedAt = appStart,
            teamAName = "Eagles", teamBName = "Sharks", teamAFormation = "4-4-2", teamBFormation = "4-4-2", teamAScore = a, teamBScore = b, totalDurationMinutes = 90,
        )
        return m to events
    }

    private val halftime = Match(
        id = "demo-ht", matchCode = "SK-H4LF77", matchName = "Demo · District Semifinal", location = "City Arena", status = MatchStatus.HALFTIME, period = 1,
        currentTimeSeconds = 45 * 60L, teamAName = "Lions", teamBName = "Tigers", teamAScore = 1, teamBScore = 1, halftimeExtraTimeSeconds = 120,
    ) to listOf<MatchEvent>(
        GoalEvent("dh-1", side = A, playerName = "#10 Kiran", matchTimeSeconds = 14 * 60L),
        CardEvent("dh-2", side = B, cardType = CardType.YELLOW, playerName = "#3 Raj", matchTimeSeconds = 27 * 60L),
        GoalEvent("dh-3", side = B, playerName = "#9 Ali", matchTimeSeconds = 41 * 60L),
    )

    private val upcoming = Match(
        id = "demo-up", matchCode = "SK-UP9C31", matchName = "Demo · Junior League", location = "Field B", totalDurationMinutes = 60,
        teamAName = "Wolves", teamBName = "Bears", kickoffAt = appStart + 2.hours + 10.minutes,
    ) to emptyList<MatchEvent>()

    private val penalties = Match(
        id = "demo-pens", matchCode = "SK-P3N5A8", matchName = "Demo · Friendly Cup Final", location = "Community Park", status = MatchStatus.FINISHED, period = 2,
        currentTimeSeconds = 90 * 60L, teamAName = "Stars", teamBName = "Comets", teamAScore = 2, teamBScore = 2,
        teamAPenaltyScore = 4, teamBPenaltyScore = 3, penaltyShootoutTotalShots = 10, currentPenaltyRound = 5,
    ) to listOf<MatchEvent>(
        GoalEvent("dp-1", side = A, playerName = "#8 Yash", matchTimeSeconds = 22 * 60L),
        GoalEvent("dp-2", side = B, playerName = "#9 Tej", matchTimeSeconds = 58 * 60L),
        CardEvent("dp-3", side = B, cardType = CardType.RED, playerName = "#2 Hari", matchTimeSeconds = 71 * 60L),
        GoalEvent("dp-4", side = B, playerName = "#7 Meet", matchTimeSeconds = 80 * 60L),
        GoalEvent("dp-5", side = A, playerName = "#10 Dhruv", matchTimeSeconds = 88 * 60L),
    )

    private val penaltyKicks: List<PenaltyEvent> = listOf(
        true to true, true to false, false to true, true to true, true to false
    ).flatMapIndexed { i, (a, b) ->
        listOf(PenaltyEvent("pa-$i", side = A, isGoal = a, penaltyShotNumber = i + 1, playerName = "A${i + 1}"),
               PenaltyEvent("pb-$i", side = B, isGoal = b, penaltyShotNumber = i + 1, playerName = "B${i + 1}"))
    }

    private val finished = Match(
        id = "demo-ft", matchCode = "SK-F7LL63", matchName = "Demo · Sunday League", location = "Ground 3", status = MatchStatus.FINISHED, period = 2,
        currentTimeSeconds = 90 * 60L, teamAName = "Rovers", teamBName = "United", teamAScore = 3, teamBScore = 0,
    ) to listOf<MatchEvent>(
        GoalEvent("df-1", side = A, playerName = "#9 Nikhil", matchTimeSeconds = 11 * 60L),
        GoalEvent("df-2", side = A, playerName = "#9 Nikhil", matchTimeSeconds = 52 * 60L),
        GoalEvent("df-3", side = A, playerName = "#7 Aman", matchTimeSeconds = 77 * 60L),
    )

    private fun detail(id: String, tick: Int): MatchDetail {
        val (m, e) = when (id) {
            "demo-live" -> live(tick)
            "demo-ht" -> halftime
            "demo-up" -> upcoming
            "demo-pens" -> penalties
            else -> finished
        }
        val players = if (id == "demo-live") eagles + sharks else emptyList()
        val saves = if (id == "demo-live") listOf(SaveEvent("ds-1", side = A, playerId = "da-1", playerName = "U. Simon", matchTimeSeconds = 25 * 60L)) else emptyList()
        return MatchDetail(m.copy(expiresAt = appStart + 2.days + 20.hours), e.sortedBy { it.matchTimeSeconds }, if (id == "demo-pens") penaltyKicks else emptyList(), players, saves)
    }

    override fun observeMatches(): Flow<List<Match>> = flow {
        var tick = 0
        while (true) {
            emit(listOf(live(tick).first, halftime.first, upcoming.first, penalties.first, finished.first))
            delay(10_000); tick++
        }
    }

    override fun observeLatestEvents(): Flow<Map<String, com.dev.scorekeeper.data.model.LatestEvent>> = flow {
        var tick = 0
        while (true) {
            val live = live(tick)
            emit(listOfNotNull(
                latestOf(live.first.id, live.second), latestOf(halftime.first.id, halftime.second)
            ).associateBy { it.matchId })
            delay(10_000); tick++
        }
    }

    private fun latestOf(matchId: String, events: List<MatchEvent>): com.dev.scorekeeper.data.model.LatestEvent? =
        events.filter { it is GoalEvent || it is CardEvent }.maxByOrNull { it.matchTimeSeconds }?.let { e ->
            when (e) {
                is GoalEvent -> com.dev.scorekeeper.data.model.LatestEvent(matchId, "goal", e.side, e.playerName, e.matchTimeSeconds, e.isOwnGoal)
                is CardEvent -> com.dev.scorekeeper.data.model.LatestEvent(matchId, "card", e.side, e.playerName, e.matchTimeSeconds, false, e.cardType)
                else -> null
            }
        }

    override fun observeMatchDetail(matchId: String): Flow<MatchDetail> = flow {
        var tick = 0
        while (true) { emit(detail(matchId, tick)); delay(10_000); tick++ }
    }

    // ---- Demo lineups (4-4-2 each) so the lineup page can be tried offline ----
    private fun squad(prefix: String, side: TeamSide, names: List<String>): List<Player> {
        val pos = listOf("GK", "RB", "CB", "CB", "LB", "RM", "CM", "CM", "LM", "ST", "ST")
        val nums = listOf(1, 2, 5, 4, 3, 7, 8, 6, 11, 9, 10)
        return names.mapIndexed { i, n ->
            Player("$prefix${nums[i]}", "demo-live", side, n, nums[i], pos[i], null, isCaptain = nums[i] == 9)
        } + Player("${prefix}14", "demo-live", side, names.last().let { "Sub Player" }, 14, "CM", null, isSubstitute = true)
    }
    private val eagles = squad("da-", A, listOf("U. Simon", "H. Rincon", "A. Laporte", "D. Vivian", "Y. Berchiche", "A. Berenguer",
        "B. Gerenabarrena", "P. Canales", "N. Williams", "I. Williams", "M. Sannadi"))
    private val sharks = squad("db-", B, listOf("A. Remiro", "J. Aramburu", "J. Martin", "J. Gorrotxategi", "S. Gomez", "G. Guedes",
        "C. Soler", "L. Sucic", "A. Barrenetxea", "M. Oyarzabal", "M. Sarr"))

    override fun observeManagedMatch(matchId: String): Flow<MatchDetail> = observeMatchDetail(matchId)
    override suspend fun matchDetail(matchId: String): MatchDetail = detail(matchId, 0)
    override suspend fun joinInfo(code: String): JoinInfo = throw UnsupportedOperationException("Not available in demo mode")
    override suspend fun joinMatch(code: String, side: TeamSide, name: String, number: Int, position: String, photoUrl: String?): String = demo()
    override suspend fun withdrawFromMatch(withdrawToken: String) = demo()
    override suspend fun movePlayer(playerId: String, side: TeamSide, position: String, substitute: Boolean) = demo()
    override suspend fun uploadPhoto(bytes: ByteArray): String = demo()
    override fun observeMyMatches(): Flow<List<Match>> = observeMatches()
    override suspend fun joinCode(matchId: String): String? = "DEMO42"

    // Referee actions are not available in demo mode.
    private fun demo(): Nothing = throw UnsupportedOperationException("Not available in demo mode")
    override suspend fun hostMatch(name: String, location: String, durationMinutes: Int, teamA: String, teamB: String, maxSubstitutions: Int, formationA: String, formationB: String, kickoffAt: Instant?): String = demo()
    override suspend fun setKickoff(matchId: String, kickoffAt: Instant?) = demo()
    override suspend fun updateMatch(matchId: String, name: String, location: String, teamA: String, teamB: String, formationA: String, formationB: String) = demo()
    override suspend fun deleteMatch(matchId: String) = demo()
    override suspend fun setMatchStatus(matchId: String, status: MatchStatus) = demo()
    override suspend fun revertStatus(matchId: String) = demo()
    override suspend fun cancelMatch(matchId: String) = demo()
    override suspend fun finishAsDraw(matchId: String) = demo()
    override suspend fun isAdmin(): Boolean = false
    override suspend fun setClock(matchId: String, seconds: Long) = demo()
    override suspend fun startExtraTime(matchId: String, minutesPerHalf: Int) = demo()
    override suspend fun setExtraTime(matchId: String, half: Int, seconds: Long) = demo()
    override suspend fun addPlayer(matchId: String, side: TeamSide, name: String, number: Int, position: String, photoUrl: String?, substitute: Boolean, captain: Boolean) = demo()
    override suspend fun removePlayer(playerId: String) = demo()
    override suspend fun addGoal(matchId: String, side: TeamSide, playerId: String?, playerName: String?, assistId: String?, assistName: String?, ownGoal: Boolean) = demo()
    override suspend fun addCard(matchId: String, side: TeamSide, card: CardType, playerId: String?, playerName: String?) = demo()
    override suspend fun addSubstitution(matchId: String, side: TeamSide, inId: String?, inName: String, outId: String?, outName: String) = demo()
    override suspend fun addSave(matchId: String, side: TeamSide, playerId: String?, playerName: String?) = demo()
    override suspend fun deleteEvent(matchId: String, kind: EventKind, eventId: String) = demo()
    override suspend fun addPenaltyKick(matchId: String, side: TeamSide, isGoal: Boolean, playerName: String?) = demo()
    override suspend fun joinAsAssistant(code: String): String = demo()
    override suspend fun assistantCode(matchId: String): String? = null
    override suspend fun newAssistantCode(matchId: String): String = demo()
    override suspend fun assistants(matchId: String): List<Assistant> = emptyList()
    override suspend fun removeAssistant(matchId: String, userId: String) = demo()
    override suspend fun leaveAssistant(matchId: String) = demo()
    override suspend fun officials(matchId: String): List<Official> = emptyList()
}
