package com.dev.scorekeeper.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShootoutTest {
    private fun kicks(vararg k: Pair<TeamSide, Boolean>) =
        k.mapIndexed { i, (side, goal) -> PenaltyEvent("k$i", side = side, isGoal = goal, penaltyShotNumber = k.take(i + 1).count { it.first == side }) }

    private val A = TeamSide.A
    private val B = TeamSide.B

    @Test fun teamAKicksFirstThenAlternates() {
        assertEquals(A, shootoutState(emptyList()).nextSide)
        assertEquals(B, shootoutState(kicks(A to true)).nextSide)
        assertEquals(A, shootoutState(kicks(A to true, B to false)).nextSide)
    }

    @Test fun endsEarlyWhenTheOtherSideCannotCatchUp() {
        // 3-0 after 3 kicks each: B has 2 left, can reach 2 at most
        val s = shootoutState(kicks(A to true, B to false, A to true, B to false, A to true, B to false))
        assertTrue(s.decided); assertEquals(A, s.winner)
    }

    @Test fun notDecidedWhileTheOtherSideCanStillWin() {
        val s = shootoutState(kicks(A to true, B to false, A to true, B to false))
        assertFalse(s.decided); assertNull(s.winner)
    }

    @Test fun levelAfterFiveEachGoesToSuddenDeath() {
        val five = (1..5).flatMap { listOf(A to true, B to true) }.toTypedArray()
        val s = shootoutState(kicks(*five))
        assertFalse(s.decided); assertTrue(s.suddenDeath)
    }

    @Test fun suddenDeathIsDecidedAfterACompleteRound() {
        val five = (1..5).flatMap { listOf(A to true, B to true) }.toTypedArray()
        assertFalse(shootoutState(kicks(*five, A to true)).decided)          // B has not kicked yet
        val s = shootoutState(kicks(*five, A to true, B to false))
        assertTrue(s.decided); assertEquals(A, s.winner)
        assertFalse(shootoutState(kicks(*five, A to true, B to true)).decided) // still level
    }

    @Test fun fiveEachDecidedWhenScoresDiffer() {
        val k = (1..5).flatMap { i -> listOf(A to true, B to (i != 5)) }.toTypedArray()
        val s = shootoutState(kicks(*k))
        assertTrue(s.decided); assertEquals(A, s.winner)
    }
}
