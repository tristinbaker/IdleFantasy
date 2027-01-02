package com.fantasyidler.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Issue #2325: Best available broke power ties by data order, not the order the picker lists. */
class SiegeBestSupplyTest {

    private val repairs = mapOf("maple_plank" to 50, "yew_plank" to 70, "carved_stone" to 30, "stone_block" to 70)

    @Test fun `a power tie goes to the stack owned most`() {
        assertEquals("stone_block", bestSiegeSupply(repairs, mapOf("yew_plank" to 241, "stone_block" to 1_210)))
        assertEquals("yew_plank", bestSiegeSupply(repairs, mapOf("yew_plank" to 1_210, "stone_block" to 241)))
    }

    @Test fun `higher power still beats a bigger stack`() {
        assertEquals("yew_plank", bestSiegeSupply(repairs, mapOf("maple_plank" to 5_000, "yew_plank" to 1)))
    }

    @Test fun `stacks below minOwned are skipped`() {
        assertEquals("maple_plank", bestSiegeSupply(repairs, mapOf("maple_plank" to 10, "stone_block" to 2), minOwned = 3))
        assertNull(bestSiegeSupply(repairs, mapOf("stone_block" to 2), minOwned = 3))
    }
}
