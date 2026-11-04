package com.dev.scorekeeper.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormationTest {
    @Test fun countsPlayersIncludingKeeper() {
        assertEquals(11, Formation.players("4-4-2"))
        assertEquals(11, Formation.players("4-2-3-1"))
        assertEquals(7, Formation.players("2-3-1"))
    }

    @Test fun parsesLines() {
        assertEquals(listOf(4, 2, 3, 1), Formation.parse("4-2-3-1"))
        assertEquals(emptyList<Int>(), Formation.parse(null))
    }

    @Test fun everyPresetIsBetween5And11Players() {
        Formation.PRESETS.forEach { assertTrue("$it has ${Formation.players(it)}", Formation.players(it) in 5..11) }
    }
}
