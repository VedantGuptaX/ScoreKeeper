package com.dev.scorekeeper.data.model

import kotlinx.datetime.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class ExtraTimeTest {
    private val t0 = Instant.parse("2026-11-02T10:00:00Z")

    /** A live match at [elapsedMinutes] played, in [period], with 15 + 15 extra time. */
    private fun live(period: Int, baseMinutes: Long) = Match(
        id = "m", status = MatchStatus.LIVE, period = period, totalDurationMinutes = 90, extraTimeMinutes = 15,
        currentTimeSeconds = baseMinutes * 60, clockRunning = true, clockStartedAt = t0
    )

    @Test fun extraTimeFirstHalfRunsFrom91To105() {
        assertEquals("91'", live(3, 90).minuteLabel(t0))
        assertEquals("105'", live(3, 104).minuteLabel(t0))
        assertEquals("105+2'", live(3, 106).minuteLabel(t0))      // stoppage time inside extra time
    }

    @Test fun extraTimeSecondHalfRunsFrom106To120() {
        assertEquals("106'", live(4, 105).minuteLabel(t0))
        assertEquals("120'", live(4, 119).minuteLabel(t0))
        assertEquals("120+1'", live(4, 120).minuteLabel(t0))
    }

    @Test fun customExtraTimeLengthIsUsed() {
        val m = Match(id = "m", status = MatchStatus.LIVE, period = 4, totalDurationMinutes = 60, extraTimeMinutes = 10,
            currentTimeSeconds = 80 * 60L, clockRunning = true, clockStartedAt = t0)
        assertEquals("80+1'", m.minuteLabel(t0))                    // 60 + 10 + 10 = 80 is the end
    }

    @Test fun regulationLabelsAreUnchanged() {
        val m = Match(id = "m", status = MatchStatus.LIVE, period = 2, totalDurationMinutes = 90,
            currentTimeSeconds = 90 * 60L, clockRunning = true, clockStartedAt = t0)
        assertEquals("90+1'", m.minuteLabel(t0))
    }

    @Test fun eventsAreOrderedByPeriodBeforeTime() {
        val match = Match(id = "m", totalDurationMinutes = 90, extraTimeMinutes = 15)
        val stoppage = GoalEvent("g1", side = TeamSide.A, matchTimeSeconds = 91 * 60L + 20, period = 2)  // 90+1'
        val etStart = GoalEvent("g2", side = TeamSide.B, matchTimeSeconds = 90 * 60L, period = 3)        // ET begins at 90:00
        val ordered = listOf(etStart, stoppage).inMatchOrder(match)
        assertEquals(listOf("g1", "g2"), ordered.map { it.id })     // stoppage goal comes BEFORE the extra-time goal
    }

    @Test fun eventsWithoutAPeriodFallBackToTheTime() {
        val match = Match(id = "m", totalDurationMinutes = 90)
        assertEquals(1, GoalEvent("a", side = TeamSide.A, matchTimeSeconds = 10 * 60L).periodIn(match))
        assertEquals(2, GoalEvent("b", side = TeamSide.A, matchTimeSeconds = 60 * 60L).periodIn(match))
    }
}
