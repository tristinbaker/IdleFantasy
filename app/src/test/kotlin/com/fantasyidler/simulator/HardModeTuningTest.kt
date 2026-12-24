package com.fantasyidler.simulator

import com.fantasyidler.data.json.DungeonData
import com.fantasyidler.data.json.EnemyData
import com.fantasyidler.data.model.HardMode
import kotlinx.serialization.json.Json
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Locks the Hard Mode ladder's tuning (pass-3 calibration, 2026-12-23) against the real
 * shipped data. A clear is surviving plus the kill quota. Per rung, with the Tempering a
 * player is expected to have on arrival: the best of melee, ranged and magic clears 40 to 80%
 * of runs, and one more Tempering tier lifts the best style to at least 75%. Retuning the
 * data or the simulator has to keep these true (regenerate with gen_hard_data.py).
 */
class HardModeTuningTest {
    private val json = Json { ignoreUnknownKeys = true }
    private fun asset(name: String): File =
        listOf("src/main/assets/data/$name", "app/src/main/assets/data/$name").map(::File).first { it.exists() }
    private val dungeons: Map<String, DungeonData> by lazy {
        asset("dungeons_hard").listFiles()!!.map { json.decodeFromString<DungeonData>(it.readText()) }.associateBy { it.name }
    }
    private val enemies: Map<String, EnemyData> by lazy { json.decodeFromString(asset("enemies_hard.json").readText()) }

    private data class Ref(val style: String, val atk: Int, val str: Int, val def: Int, val speed: Double)
    private val refs = listOf(
        Ref("strength", 259, 300, 1535, 2.4),
        Ref("ranged", 285, 133, 1524, 1.8),
        Ref("magic", 349, 60, 1543, 1.5),
    )
    private val n = 100

    private fun clearRate(key: String, r: Ref, m: Double): Double {
        val d = HardMode.forStart(dungeons.getValue(key), 0)
        return (0 until n).count { i ->
            val f = CombatSimulator.simulateDungeon(
                dungeon = d, enemies = enemies,
                playerAttack = 99, playerStrength = 99, playerDefence = 99 + (r.def * m).roundToInt(), playerHp = 99,
                weaponAttackBonus = (r.atk * m).roundToInt(), weaponStrengthBonus = if (r.style == "strength") (r.str * m).roundToInt() else 0,
                combatStyle = r.style, playerRanged = 99, playerMagic = 99,
                rangedGearStrengthBonus = if (r.style == "ranged") (r.str * m).roundToInt() else 0,
                spellMaxHit = if (r.style == "magic") 44 + (r.str * m).roundToInt() else 0,
                availableArrows = if (r.style == "ranged") mapOf("runite_arrow" to 5000) else emptyMap(),
                arrowStrengthBonuses = ArrowStats.STRENGTH_BONUS, attackSpeedSec = r.speed,
                equippedFood = mapOf("lavafin" to 300), foodHealValues = mapOf("lavafin" to 26), random = Random(1000 + i),
            ).frames
            f.none { it.died } && f.sumOf { it.kills } >= d.clearKills
        } / n.toDouble()
    }

    @Test fun `every rung clears about 60 percent on arrival and Tempering lifts it`() {
        val report = StringBuilder()
        var ok = true
        for ((i, key) in HardMode.LADDER.withIndex()) {
            val tier = ((i / 4) * 12 + (i % 4) * 3) / 12.0
            val m = 1 + 0.1 * tier
            val arrival = refs.maxOf { clearRate(key, it, m) }
            val nextTier = refs.maxOf { clearRate(key, it, m + 0.1) }
            report.append("$key arrival ${"%.2f".format(arrival)} +1 tier ${"%.2f".format(nextTier)}\n")
            if (arrival !in 0.40..0.80 || nextTier < 0.75) ok = false
        }
        assertTrue("Hard ladder out of tune:\n$report", ok)
    }
}
