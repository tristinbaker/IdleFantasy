package com.fantasyidler.simulator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Craft pets roll once per minute of session time, so session size can't be gamed. */
class CraftPetRollsTest {

    @Test
    fun `rolls follow session time`() {
        assertEquals(1, CraftPetRolls.rolls(1))
        assertEquals(60, CraftPetRolls.rolls(60))
        assertEquals(600, CraftPetRolls.rolls(600))
        assertEquals(30, CraftPetRolls.rolls(60, efficiency = 2f))
        assertEquals(1, CraftPetRolls.rolls(1, efficiency = 3f))
    }

    @Test
    fun `a one item craft can't out-roll a full session`() {
        val random = Random(42)
        val sessions = 20_000
        val oneItemHits = (1..sessions).count { CraftPetRolls.hits(CraftPetRolls.rolls(1), random = random).isNotEmpty() }
        val fullHits = (1..sessions).count { CraftPetRolls.hits(CraftPetRolls.rolls(60), random = random).isNotEmpty() }
        // About 0.1% for one item against about 5.8% for a full session.
        assertTrue("one-item crafts dropped $oneItemHits pets in $sessions", oneItemHits < sessions * 0.003)
        assertTrue("full sessions dropped $fullHits pets in $sessions", fullHits > sessions * 0.04)
    }
}
