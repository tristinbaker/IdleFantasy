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

    /** Runes [crafts] essence make starting from [startXp]. */
    fun runesFor(crafts: Int, startXp: Long, xpPerRune: Double, ashBonus: Int, levelUps: Boolean = true): Int {
        if (!levelUps) return crafts * (levelMultiplier(XpTable.levelForXp(startXp)) + ashBonus)
        var xp = startXp
        var runes = 0
        repeat(crafts) {
            val mult = levelMultiplier(XpTable.levelForXp(xp)) + ashBonus
            runes += mult
            xp += (xpPerRune * mult).toInt()
        }
        return runes
    }

    /** Fewest crafts (at most [maxCrafts]) that make at least [targetRunes] runes. */
    fun craftsFor(targetRunes: Int, startXp: Long, xpPerRune: Double, ashBonus: Int, maxCrafts: Int, levelUps: Boolean = true): Int {
        if (!levelUps) {
            val perCraft = levelMultiplier(XpTable.levelForXp(startXp)) + ashBonus
            return ((targetRunes + perCraft - 1) / perCraft).coerceIn(1, maxCrafts.coerceAtLeast(1))
        }
        var xp = startXp
        var runes = 0
        var crafts = 0
        while (runes < targetRunes && crafts < maxCrafts) {
            val mult = levelMultiplier(XpTable.levelForXp(xp)) + ashBonus
            runes += mult
            xp += (xpPerRune * mult).toInt()
            crafts++
        }
        return crafts.coerceAtLeast(1)
    }
}
