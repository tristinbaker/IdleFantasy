package com.fantasyidler.simulator

import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Pet rolls for craft sessions. Gathering rolls its pet once a minute; a craft takes 1/60 of
 * a session per item at efficiency 1 (less with a better tool), so it rolls once per minute
 * of session time it actually runs. A one-item craft used to get a full session's 60 rolls
 * and a 600-item craft only the same 60.
 */
object CraftPetRolls {
    /** Same as gathering: 1 in 1,000 per minute. */
    const val CHANCE = 1.0 / 1000.0

    /** Minutes of session time [qty] crafts take at [efficiency]: at least one roll. */
    fun rolls(qty: Int, efficiency: Float = 1f): Int =
        (qty / efficiency.coerceAtLeast(0.01f)).roundToInt().coerceAtLeast(1)

    /** 1-based roll positions that hit, so Deja Vu can read crafts like gathering minutes. */
    fun hits(rolls: Int, chance: Double = CHANCE, random: Random = Random.Default): List<Int> =
        if (chance <= 0.0) emptyList() else (1..rolls).filter { random.nextDouble() < chance }
}
