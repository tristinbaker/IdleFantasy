package com.fantasyidler.simulator

import com.fantasyidler.data.json.BossData
import kotlinx.serialization.json.Json
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * The shipped Awakened bosses against pass-3 endgame references: the weak style wins a real
 * share with full Tempered III + Awakened gear, and untempered gear can't win. (The full
 * locked tuning test with more samples comes with Stage 4.)
 */
class AwakenedBossSanityTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val bosses: Map<String, BossData> by lazy {
        val f = listOf("src/main/assets/data/raid_bosses_awakened.json", "app/src/main/assets/data/raid_bosses_awakened.json").map(::File).first { it.exists() }
        json.decodeFromString(f.readText())
    }
    private data class Ref(val style: String, val atk: Int, val str: Int, val def: Int, val speed: Double)
    private val refs = mapOf(
        "melee" to Ref("strength", 259, 300, 1535, 2.4),
        "ranged" to Ref("ranged", 285, 133, 1524, 1.8),
        "magic" to Ref("magic", 349, 60, 1543, 1.5),
    )

    private fun winRate(boss: BossData, r: Ref, off: Double, def: Double, n: Int = 80) = (0 until n).count { i ->
        CombatSimulator.simulateBoss(
            boss = boss, bossKey = boss.id, playerAttack = 99, playerStrength = 99,
            playerDefence = 99 + (r.def * def).roundToInt(), playerHp = 99,
            weaponAttackBonus = (r.atk * off).roundToInt(), weaponStrBonus = if (r.style == "strength") (r.str * off).roundToInt() else 0,
            combatStyle = r.style, playerRanged = 99, playerMagic = 99,
            rangedGearStrengthBonus = if (r.style == "ranged") (r.str * off).roundToInt() else 0,
            spellMaxHit = if (r.style == "magic") 44 + (r.str * off).roundToInt() else 0,
            availableArrows = if (r.style == "ranged") mapOf("runite_arrow" to 5000) else emptyMap(),
            arrowStrengthBonuses = ArrowStats.STRENGTH_BONUS, attackSpeedSec = r.speed,
            equippedFood = mapOf("lavafin" to 300), foodHealValues = mapOf("lavafin" to 26), random = Random(i),
        ).last().kills == 1
    } / n.toDouble()

    @Test fun `each Awakened boss is beatable by its intended style and not untempered`() {
        for ((key, boss) in bosses) {
            val style = boss.awakened!!.weakStyle ?: "melee"
            val r = refs.getValue(style)
            val full = winRate(boss, r, off = 1.3 * 1.1, def = 1.3 * 1.03)
            val bare = winRate(boss, r, off = 1.0, def = 1.0)
            assertTrue("$key $style full-gear win $full", full in 0.2..0.9)
            assertTrue("$key $style untempered win $bare", bare < 0.1)
        }
    }
}
