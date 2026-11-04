package com.dev.scorekeeper.data.model

import kotlinx.datetime.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MatchClockTest {
    private val t0 = Instant.parse("2026-11-02T10:00:00Z")

    private fun live(period: Int, baseSeconds: Long) = Match(
        id = "m", status = MatchStatus.LIVE, period = period, totalDurationMinutes = 90,
        currentTimeSeconds = baseSeconds, clockRunning = true, clockStartedAt = t0
    )

    @Test fun minuteCountsFromOne() {
        assertEquals("1'", live(1, 0).minuteLabel(t0))
        assertEquals("1'", live(1, 0).minuteLabel(Instant.parse("2026-11-02T10:00:59Z")))
        assertEquals("2'", live(1, 0).minuteLabel(Instant.parse("2026-11-02T10:01:00Z")))
    }

    @Test fun runningClockAddsToFrozenBase() {
        // 34 min frozen + 2 min running = 36 min elapsed -> 37'
        assertEquals("37'", live(1, 34 * 60L).minuteLabel(Instant.parse("2026-11-02T10:02:00Z")))
    }

    @Test fun addedTimeFirstHalf() {
        // 45 min played + 3 min -> 49th minute = 45+4'
        assertEquals("45+4'", live(1, 45 * 60L).minuteLabel(Instant.parse("2026-11-02T10:03:00Z")))
    }

    @Test fun addedTimeSecondHalf() {
        assertEquals("90+2'", live(2, 90 * 60L).minuteLabel(Instant.parse("2026-11-02T10:01:00Z")))
    }

    @Test fun noMinuteWhenNotLive() {
        assertNull(Match(id = "m", status = MatchStatus.HALFTIME).minuteLabel(t0))
    }

    @Test fun frozenClockDoesNotAdvance() {
        val m = Match(id = "m", status = MatchStatus.HALFTIME, currentTimeSeconds = 2700, clockRunning = false)
        assertEquals(2700, m.elapsedSeconds(Instant.parse("2026-11-02T12:00:00Z")))
    }
}
