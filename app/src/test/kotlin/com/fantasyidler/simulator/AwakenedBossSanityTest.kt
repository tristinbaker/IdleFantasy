package com.fantasyidler.simulator

import com.fantasyidler.data.json.BossData
import kotlinx.serialization.json.Json
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The shipped Awakened bosses against the fully maxed [MaxedReference] (2.4.1 calibration):
 * with Tempered III and the Awakened weapon, the boss's weak style (or the best style when it
 * has none) wins 30 to 80% of fights, and maxed gear that isn't Tempered never wins.
 */
class AwakenedBossSanityTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val bosses: Map<String, BossData> by lazy {
        val f = listOf("src/main/assets/data/raid_bosses_awakened.json", "app/src/main/assets/data/raid_bosses_awakened.json").map(::File).first { it.exists() }
        json.decodeFromString(f.readText())
    }

    private fun winRate(boss: BossData, c: MaxedReference.Character, n: Int = 120) =
        (0 until n).count { i -> MaxedReference.runBoss(c, boss, i).last().kills == 1 } / n.toDouble()

    @Test fun `each Awakened boss is beatable fully Tempered and not untempered`() {
        val report = StringBuilder()
        var ok = true
        for ((key, boss) in bosses) {
            val weak = boss.awakened!!.weakStyle
            val styles = weak?.let { listOf(if (it == "melee") "strength" else it) } ?: MaxedReference.STYLES
            val full = styles.maxOf { winRate(boss, MaxedReference.character(it, 3, awakened = true)) }
            val bare = MaxedReference.STYLES.maxOf { winRate(boss, MaxedReference.character(it, 0), n = 60) }
            report.append("$key full $full untempered $bare\n")
            if (full !in 0.30..0.80 || bare > 0.0) ok = false
        }
        assertTrue("Awakened bosses out of tune:\n$report", ok)
    }

    @Test fun `a survivable crushing blow never kills a player who still had food to eat`() {
        val deaths = StringBuilder()
        for ((key, boss) in bosses.filterValues { it.awakened!!.burstEveryAttacks > 0 }) {
            for (style in MaxedReference.STYLES) {
                val c = MaxedReference.character(style, 3, awakened = true)
                for (seed in 0 until 40) {
                    val frames = MaxedReference.runBoss(c, boss, seed, eatThresholdPct = 0)
                    val eaten = frames.sumOf { it.foodConsumed.values.sum() }
                    val last = frames.last()
                    // Late enrage can push a crushing blow past max HP; no amount of eating survives that.
                    val survivable = (last.enemyHits.lastOrNull() ?: 0) < frames.first().maxHp
                    if (last.died && survivable && eaten < MaxedReference.FOOD.values.sum()) deaths.append("$key $style seed $seed ate $eaten\n")
                }
            }
        }
        assertTrue("Died with food left:\n$deaths", deaths.isEmpty())
    }
}
