package com.fantasyidler.simulator

/**
 * Runes per essence. Player sessions (SkillsViewModel.startRunecrafting) re-check the level part
 * after every craft, so one that levels past 50 or 75 speeds up as it goes; worker sessions
 * (WorkerQueuedSessionStarter) keep the starting level's rate, so they pass [levelUps] false.
 */
object RuneYield {

    fun levelMultiplier(level: Int): Int = when {
        level >= 75 -> 3
        level >= 50 -> 2
        else        -> 1
    }

    fun ashBonus(ashKey: String?): Int = when (ashKey) {
        "ashes"         -> 1
        "oak_ashes"     -> 2
        "willow_ashes"  -> 3
        "maple_ashes"   -> 4
        "yew_ashes"     -> 5
        "magic_ashes"   -> 6
        "redwood_ashes" -> 7
        else            -> 0
    }

    /** Ash used per craft count: one per 10 essence, rounded up. */
    fun ashNeeded(crafts: Int): Int = (crafts + 9) / 10

    /** Runes made and XP gained by a run of essence crafts. */
    data class Yield(val runes: Long, val xp: Long)

    /** Runes [crafts] essence make starting from [startXp]. */
    fun runesFor(crafts: Int, startXp: Long, xpPerRune: Double, ashBonus: Int, levelUps: Boolean = true): Int =
        yieldFor(crafts, startXp, xpPerRune, ashBonus, levelUps).runes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    /**
     * Walks the run in stretches between the level 50 and 75 rate changes rather than one
     * essence at a time, so tens of millions of essence don't freeze the UI (issue #2268).
     */
    fun yieldFor(crafts: Int, startXp: Long, xpPerRune: Double, ashBonus: Int, levelUps: Boolean = true): Yield {
        var xp = startXp
        var runes = 0L
        var left = crafts.toLong()
        while (left > 0) {
            val stretch = stretchAt(xp, xpPerRune, ashBonus, levelUps)
            val n = minOf(left, stretch.crafts)
            runes += n * stretch.mult
            xp += n * stretch.gain
            left -= n
        }
        return Yield(runes, xp - startXp)
    }

    /** Fewest crafts (at most [maxCrafts]) that make at least [targetRunes] runes. */
    fun craftsFor(targetRunes: Int, startXp: Long, xpPerRune: Double, ashBonus: Int, maxCrafts: Int, levelUps: Boolean = true): Int {
        val cap = maxCrafts.toLong()
        var xp = startXp
        var runes = 0L
        var crafts = 0L
        while (runes < targetRunes && crafts < cap) {
            val stretch = stretchAt(xp, xpPerRune, ashBonus, levelUps)
            val needed = (targetRunes - runes + stretch.mult - 1) / stretch.mult
            val n = minOf(stretch.crafts, needed, cap - crafts)
            runes += n * stretch.mult
            xp += n * stretch.gain
            crafts += n
        }
        return crafts.toInt().coerceAtLeast(1)
    }

    private class Stretch(val mult: Int, val gain: Int, val crafts: Long)

    /** The rate at [xp] and how many crafts it holds before the next rate change. */
    private fun stretchAt(xp: Long, xpPerRune: Double, ashBonus: Int, levelUps: Boolean): Stretch {
        val level = XpTable.levelForXp(xp)
        val mult = levelMultiplier(level) + ashBonus
        val gain = (xpPerRune * mult).toInt()
        val nextLevel = when {
            !levelUps   -> null
            level < 50  -> 50
            level < 75  -> 75
            else        -> null
        }
        val crafts = if (nextLevel == null || gain <= 0) Long.MAX_VALUE
            else (XpTable.xpForLevel(nextLevel) - xp + gain - 1) / gain
        return Stretch(mult, gain, crafts)
    }
}
