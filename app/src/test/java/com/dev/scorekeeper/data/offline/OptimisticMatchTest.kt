package com.dev.scorekeeper.data.offline

import com.dev.scorekeeper.data.model.Match
import com.dev.scorekeeper.data.model.MatchStatus
import kotlinx.datetime.Instant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OptimisticMatchTest {
    private val t0 = Instant.parse("2026-11-02T10:00:00Z").toEpochMilliseconds()
    private fun op(kind: String, at: Long, vararg args: Pair<String, Any>) =
        QueuedOp("id$at$kind", "u1", "m", kind, JsonObject(args.associate { (k, v) -> k to JsonPrimitive(v.toString()) }.let { m ->
            m.mapValues { (k, v) -> if (v.content.toIntOrNull() != null && k == "minutes") JsonPrimitive(v.content.toInt()) else v } }), at)
    private fun status(s: String, at: Long) = op(OpKind.SET_STATUS, at, "status" to s)

    private val upcoming = Match(id = "m", status = MatchStatus.UPCOMING, totalDurationMinutes = 90)

    @Test fun kickOffWhileOfflineStartsTheClockAtTheTapTime() {
        val m = OptimisticMatch.apply(upcoming, listOf(status("LIVE", t0)))
        assertEquals(MatchStatus.LIVE, m.status); assertEquals(1, m.period)
        assertTrue(m.clockRunning); assertEquals(Instant.fromEpochMilliseconds(t0), m.clockStartedAt)
    }

    @Test fun halfTimeFreezesTheClockWhereItWas() {
        val m = OptimisticMatch.apply(upcoming, listOf(status("LIVE", t0), status("HALFTIME", t0 + 45 * 60_000 + 30_000)))
        assertEquals(MatchStatus.HALFTIME, m.status)
        assertEquals(45 * 60L + 30, m.currentTimeSeconds)
        assertFalse(m.clockRunning); assertNull(m.clockStartedAt)
    }

    @Test fun secondHalfRestartsAtTheHalfwayMark() {
        val m = OptimisticMatch.apply(upcoming, listOf(status("LIVE", t0), status("HALFTIME", t0 + 45 * 60_000), status("LIVE", t0 + 60 * 60_000)))
        assertEquals(2, m.period); assertEquals(45 * 60L, m.currentTimeSeconds); assertTrue(m.clockRunning)
    }

    @Test fun offlineGoalsAddToTheScoreOfTheCreditedTeam() {
        val live = upcoming.copy(status = MatchStatus.LIVE)
        val m = OptimisticMatch.apply(live, listOf(op(OpKind.GOAL, t0, "side" to "A"), op(OpKind.GOAL, t0 + 1, "side" to "B"), op(OpKind.GOAL, t0 + 2, "side" to "A")))
        assertEquals(2, m.teamAScore); assertEquals(1, m.teamBScore)
    }

    @Test fun extraTimeStartsFromTheEndOfRegulation() {
        val ft = upcoming.copy(status = MatchStatus.FULLTIME_REGULAR, period = 2, teamAScore = 1, teamBScore = 1)
        val m = OptimisticMatch.apply(ft, listOf(op(OpKind.START_EXTRA_TIME, t0, "minutes" to 15)))
        assertEquals(MatchStatus.LIVE, m.status); assertEquals(3, m.period); assertEquals(15, m.extraTimeMinutes)
        assertEquals(90 * 60L, m.currentTimeSeconds)
    }

    @Test fun levelAfterExtraTimeGoesStraightToPenalties() {
        val et2 = upcoming.copy(status = MatchStatus.LIVE, period = 4, extraTimeMinutes = 15, teamAScore = 2, teamBScore = 2,
            currentTimeSeconds = 105 * 60L, clockRunning = true, clockStartedAt = Instant.fromEpochMilliseconds(t0))
        val m = OptimisticMatch.apply(et2, listOf(status("FULLTIME_EXTRA", t0 + 15 * 60_000)))
        assertEquals(MatchStatus.PENALTY_SHOOTOUT, m.status)
    }

    @Test fun otherMatchesAreIgnoredAndUnknownActionsLeaveTheMatchAlone() {
        val other = op(OpKind.GOAL, t0, "side" to "A").copy(matchId = "other")
        assertEquals(upcoming, OptimisticMatch.apply(upcoming, listOf(other, op(OpKind.CARD, t0, "side" to "A"))))
    }

    @Test fun undoAndClockFixesNeedTheServer() {
        assertTrue(OptimisticMatch.needsServer(listOf(op(OpKind.REVERT_STATUS, t0)), "m"))
        assertTrue(OptimisticMatch.needsServer(listOf(op(OpKind.SET_CLOCK, t0, "seconds" to 10)), "m"))
        assertFalse(OptimisticMatch.needsServer(listOf(op(OpKind.GOAL, t0, "side" to "A")), "m"))
    }
}
