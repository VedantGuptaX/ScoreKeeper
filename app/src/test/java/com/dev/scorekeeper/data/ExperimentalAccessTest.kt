package com.dev.scorekeeper.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExperimentalAccessTest {
    private fun meta(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

    @Test fun `a granted account has its features read from app metadata`() {
        assertEquals(setOf("demo_mode"), ExperimentalAccess.parse(meta("""{"provider":"email","experimental_features":["demo_mode"]}""")))
    }

    @Test fun `names are trimmed and lower-cased, blanks and non-text entries are ignored`() {
        val granted = ExperimentalAccess.parse(meta("""{"experimental_features":["  Demo_Mode ", "", 7, null, true, "other"]}"""))
        assertEquals(setOf("demo_mode", "other"), granted)
    }

    @Test fun `no grant means no features`() {
        assertEquals(emptySet<String>(), ExperimentalAccess.parse(null))
        assertEquals(emptySet<String>(), ExperimentalAccess.parse(meta("""{"provider":"email"}""")))
        assertEquals(emptySet<String>(), ExperimentalAccess.parse(meta("""{"experimental_features":"demo_mode"}""")))   // must be a list
        assertEquals(emptySet<String>(), ExperimentalAccess.parse(meta("""{"experimental_features":{"demo_mode":true}}""")))
    }

    @Test fun `demo mode needs the grant, unless this is a developer build`() {
        assertFalse(ExperimentalAccess.demoAvailable(emptySet(), developerBuild = false))
        assertFalse(ExperimentalAccess.demoAvailable(setOf("other"), developerBuild = false))
        assertTrue(ExperimentalAccess.demoAvailable(setOf("demo_mode"), developerBuild = false))
        assertTrue(ExperimentalAccess.demoAvailable(emptySet(), developerBuild = true))
    }

    @Test fun `demo mode is on only when chosen and still available`() {
        assertTrue(ExperimentalAccess.demoActive(chosen = true, available = true))
        assertFalse(ExperimentalAccess.demoActive(chosen = true, available = false))   // access removed: switched off
        assertFalse(ExperimentalAccess.demoActive(chosen = false, available = true))
        assertFalse(ExperimentalAccess.demoActive(chosen = false, available = false))
    }

    @Test fun `a request needs a short reason and a real description`() {
        assertTrue(ExperimentalAccess.requestValid("Testing", "I want to try the simulated matches."))
        assertFalse(ExperimentalAccess.requestValid("ab", "I want to try the simulated matches."))          // reason too short
        assertFalse(ExperimentalAccess.requestValid("Testing", "too short"))                                // description too short
        assertFalse(ExperimentalAccess.requestValid("   ", "I want to try the simulated matches."))         // blanks do not count
        assertFalse(ExperimentalAccess.requestValid("x".repeat(101), "I want to try the simulated matches."))
        assertFalse(ExperimentalAccess.requestValid("Testing", "y".repeat(1001)))
        assertTrue(ExperimentalAccess.requestValid("  Testing  ", "  " + "z".repeat(10) + "  "))            // trimmed before counting
    }
}
