package com.fantasyidler.simulator

import com.fantasyidler.ui.screen.skills.craftsForItems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rune and batch-craft pickers count items; these turn a goal into the fewest crafts. */
class RuneYieldTest {

    @Test fun ashRaisesRunesPerCraftSoFewerCraftsAreNeeded() {
        // Level 1, no ash: one rune per essence.
        assertEquals(40, RuneYield.craftsFor(40, 0L, 5.0, ashBonus = 0, maxCrafts = 1_000))
        // Redwood ash: 1 + 7 = 8 runes per essence, 40 runes in 5 crafts and one ash.
        val crafts = RuneYield.craftsFor(40, 0L, 5.0, RuneYield.ashBonus("redwood_ashes"), maxCrafts = 1_000)
        assertEquals(5, crafts)
        assertEquals(1, RuneYield.ashNeeded(crafts))
    }

    @Test fun roundsUpWhenTheGoalIsntAMultiple() {
        // Level 50 with oak ash: 2 + 2 = 4 per craft, so 10 runes needs 3 crafts (12 runes).
        val xp = XpTable.xpForLevel(50)
        assertEquals(3, RuneYield.craftsFor(10, xp, 1.0, RuneYield.ashBonus("oak_ashes"), maxCrafts = 1_000))
        assertEquals(12, RuneYield.runesFor(3, xp, 1.0, RuneYield.ashBonus("oak_ashes")))
    }

    @Test fun countsLevelUpsDuringTheSessionButNeverFallsShort() {
        // Just under 50: the rate goes from 1 to 2 runes per craft partway through.
        val xp = XpTable.xpForLevel(50) - 1
        val target = 500
        val crafts = RuneYield.craftsFor(target, xp, 10.0, ashBonus = 0, maxCrafts = 10_000)
        assertTrue(crafts < target)
        assertTrue(RuneYield.runesFor(crafts, xp, 10.0, 0) >= target)
        assertTrue(RuneYield.runesFor(crafts - 1, xp, 10.0, 0) < target)
    }

    @Test fun workersKeepTheirStartingRate() {
        val xp = XpTable.xpForLevel(50) - 1
        assertEquals(500, RuneYield.craftsFor(500, xp, 10.0, ashBonus = 0, maxCrafts = 10_000, levelUps = false))
        assertEquals(500, RuneYield.runesFor(500, xp, 10.0, 0, levelUps = false))
    }

    @Test fun capsAtTheEssenceAvailable() {
        assertEquals(20, RuneYield.craftsFor(1_000, 0L, 5.0, ashBonus = 0, maxCrafts = 20))
    }

    @Test fun matchesTheOneEssenceAtATimeLoop() {
        fun slowYield(crafts: Int, startXp: Long, xpPerRune: Double, ashBonus: Int): RuneYield.Yield {
            var xp = startXp
            var runes = 0L
            repeat(crafts) {
                val mult = RuneYield.levelMultiplier(XpTable.levelForXp(xp)) + ashBonus
                runes += mult
                xp += (xpPerRune * mult).toInt()
            }
            return RuneYield.Yield(runes, xp - startXp)
        }
        for (startLevel in listOf(1, 49, 50, 74, 75, 99)) {
            val xp = XpTable.xpForLevel(startLevel)
            for (ash in listOf(0, 3, 7)) for (crafts in listOf(1, 59, 1_000, 200_000)) {
                assertEquals(slowYield(crafts, xp, 5.0, ash), RuneYield.yieldFor(crafts, xp, 5.0, ash))
            }
        }
    }

    @Test fun tensOfMillionsOfEssenceStayFast() {
        // Issue #2268: 30M essence froze the Runecrafting sheet.
        val essence = 30_000_000
        val start = System.nanoTime()
        val maxRunes = RuneYield.runesFor(essence, 0L, 20.0, RuneYield.ashBonus("redwood_ashes"))
        val crafts = RuneYield.craftsFor(maxRunes, 0L, 20.0, RuneYield.ashBonus("redwood_ashes"), essence)
        val y = RuneYield.yieldFor(essence, 0L, 20.0, RuneYield.ashBonus("redwood_ashes"))
        assertTrue(System.nanoTime() - start < 1_000_000_000L)
        assertEquals(essence, crafts)
        assertEquals(maxRunes.toLong(), y.runes)
        assertTrue(y.xp > Int.MAX_VALUE)
    }

    @Test fun batchRecipesRoundUpToWholeCrafts() {
        assertEquals(1, craftsForItems(1, 15))
        assertEquals(1, craftsForItems(15, 15))
        assertEquals(2, craftsForItems(16, 15))
        assertEquals(7, craftsForItems(7, 1))
    }
}
