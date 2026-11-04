package com.dev.scorekeeper.data.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SentOffTest {
    private fun detail(vararg cards: CardEvent) =
        MatchDetail(Match(id = "m"), cards.toList(), emptyList())

    private fun card(side: TeamSide, type: CardType, id: String?, name: String?) =
        CardEvent("c${id}${name}", side = side, cardType = type, playerId = id, playerName = name)

    @Test fun redCardSendsPlayerOffById() {
        val d = detail(card(TeamSide.A, CardType.RED, "p5", "Five"))
        assertTrue(d.isSentOff(TeamSide.A, "p5", "Five"))
    }

    @Test fun yellowCardDoesNotSendOff() {
        assertFalse(detail(card(TeamSide.A, CardType.YELLOW, "p5", "Five")).isSentOff(TeamSide.A, "p5", "Five"))
    }

    @Test fun otherPlayersAndOtherTeamAreNotAffected() {
        val d = detail(card(TeamSide.A, CardType.RED, "p5", "Five"))
        assertFalse(d.isSentOff(TeamSide.A, "p9", "Nine"))
        assertFalse(d.isSentOff(TeamSide.B, "p5", "Five"))      // same id string on the other team
    }

    @Test fun playersNotOnTheSheetAreMatchedByName() {
        val d = detail(card(TeamSide.B, CardType.RED, null, "#7"))
        assertTrue(d.isSentOff(TeamSide.B, null, "#7"))
        assertFalse(d.isSentOff(TeamSide.B, null, "#8"))
    }

    @Test fun differentIdsWithTheSameNameAreDifferentPlayers() {
        val d = detail(card(TeamSide.A, CardType.RED, "p1", "Sam"))
        assertFalse(d.isSentOff(TeamSide.A, "p2", "Sam"))
    }
}
