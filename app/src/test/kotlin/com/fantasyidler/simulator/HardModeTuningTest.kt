package com.fantasyidler.simulator

import com.fantasyidler.data.json.DungeonData
import com.fantasyidler.data.json.EnemyData
import com.fantasyidler.data.model.HardMode
import kotlinx.serialization.json.Json
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Locks the Hard Mode ladder's tuning (2.4.1 calibration, 2026-12-24) against the real shipped
 * data and the fully maxed [MaxedReference] character. A clear is surviving plus the kill
 * quota. Per rung, with the Tempering a player is expected to have on arrival: the best style
 * clears 45 to 90% of runs and a second style at least 40%, one more Tempering tier lifts the
 * best style to at least 75%, and a tier less leaves it under 40%. Retuning the data or the
 * simulator has to keep these true (regenerate with gen_hard_data.py).
 */
class HardModeTuningTest {
    private val json = Json { ignoreUnknownKeys = true }
    private fun asset(name: String): File =
        listOf("src/main/assets/data/$name", "app/src/main/assets/data/$name").map(::File).first { it.exists() }
    private val dungeons: Map<String, DungeonData> by lazy {
        asset("dungeons_hard").listFiles()!!.map { json.decodeFromString<DungeonData>(it.readText()) }.associateBy { it.name }
    }
    private val enemies: Map<String, EnemyData> by lazy { json.decodeFromString(asset("enemies_hard.json").readText()) }
    private val n = 100

    private fun clearRate(key: String, c: MaxedReference.Character): Double {
        val d = HardMode.forStart(dungeons.getValue(key), 0)
        return (0 until n).count { i ->
            val f = MaxedReference.runDungeon(c, d, enemies, 1000 + i)
            f.none { it.died } && f.sumOf { it.kills } >= d.clearKills
        } / n.toDouble()
    }

    @Test fun `every rung clears about 60 percent on arrival for more than one style and Tempering lifts it`() {
        val report = StringBuilder()
        var ok = true
        for ((i, key) in HardMode.LADDER.withIndex()) {
            val tier = MaxedReference.arrivalTier(i)
            val arrival = MaxedReference.STYLES.map { clearRate(key, MaxedReference.atTier(it, tier)) }.sortedDescending()
            val next = MaxedReference.STYLES.maxOf { clearRate(key, MaxedReference.atTier(it, tier + 1)) }
            val below = if (tier >= 1.0) MaxedReference.STYLES.maxOf { clearRate(key, MaxedReference.atTier(it, tier - 1)) } else 0.0
            report.append("$key arrival $arrival +1 tier $next -1 tier $below\n")
            if (arrival[0] !in 0.45..0.90 || arrival[1] < 0.40 || next < 0.75 || below >= 0.40) ok = false
        }
        assertTrue("Hard ladder out of tune:\n$report", ok)
    }
}
