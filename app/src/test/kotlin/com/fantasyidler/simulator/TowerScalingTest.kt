package com.fantasyidler.simulator

import com.fantasyidler.data.json.DungeonData
import com.fantasyidler.data.json.EnemyData
import com.fantasyidler.data.json.EquipmentData
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/**
 * Keeps the late Tower climb tuned: past floor 250 only enemy accuracy grows, so defense
 * decides how far gear gets. Runs the shipped data with a maxed, fully boosted player
 * (99s, 44-heal food, ~28 minute sessions) in melee:
 * unenchanted Elder fails before 900, double Empowered Guardian gear still mostly
 * survives the summit, and floors up to 250 are untouched.
 */
class TowerScalingTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun dataFile(name: String): File =
        listOf("src/main/assets/data/$name", "app/src/main/assets/data/$name")
            .map(::File).firstOrNull { it.exists() } ?: error("Could not locate asset $name")

    private val enemies: Map<String, EnemyData> by lazy { json.decodeFromString(dataFile("enemies.json").readText()) }
    private val equipment: Map<String, EquipmentData> by lazy { json.decodeFromString(dataFile("equipment.json").readText()) }

    private val guardian = listOf("guardian_helm", "guardian_platebody", "guardian_platelegs", "guardian_boots",
        "guardian_shield", "amulet_of_the_void", "ring_of_flame", "tower_cape", "void_reaver")
    private val elder = listOf("elder_helm", "elder_platebody", "elder_platelegs", "elder_boots",
        "elder_shield", "elder_amulet", "elder_signet_ring", "elder_cape", "void_reaver")

    /** Share of [runs] sessions on [floor] survived in [gear], with every bonus scaled by [enchantMult]. */
    private fun survival(gear: List<String>, enchantMult: Double, floor: Int, runs: Int): Double {
        val items = gear.map { equipment.getValue(it) }
        fun sum(f: (EquipmentData) -> Int) = items.sumOf { (f(it) * enchantMult).toInt() }
        val dungeon = DungeonData(name = "tower_floor_$floor", displayName = "", description = "",
            recommendedLevel = 200, encounterRate = 0.65, enemySpawns = TowerScaling.tierFor(floor))
        val scaled = TowerScaling.scaledEnemies(floor, enemies)
        return (1..runs).count { seed ->
            CombatSimulator.simulateDungeon(
                dungeon = dungeon, enemies = scaled,
                playerAttack = 99, playerStrength = 99, playerDefence = 99 + sum { it.defenseBonus }, playerHp = 99,
                weaponAttackBonus = sum { it.attackBonus }, weaponStrengthBonus = sum { it.strengthBonus },
                combatStyle = "strength", agilityLevel = 99, floorReductionMin = 10.0, chronosMultiplier = 0.94f,
                equippedFood = mapOf("food" to 300), foodHealValues = mapOf("food" to 44),
                random = Random(seed * 7919 + floor),
            ).frames.none { it.died }
        }.toDouble() / runs
    }

    @Test
    fun `scaling up to floor 250 is unchanged`() {
        assertEquals(1f, TowerScaling.lateAttackMult(250))
        assertEquals(1.0, TowerScaling.rewardMult(250), 0.0)
        // Past 250 hp holds; only attack keeps growing.
        val at250 = TowerScaling.scaledEnemies(250, enemies).getValue("void_archon")
        val at600 = TowerScaling.scaledEnemies(600, enemies).getValue("void_archon")
        assertEquals(at250.hp, at600.hp)
        assertTrue(at600.combatStats.attackBonus > at250.combatStats.attackBonus)
    }

    @Test
    fun `unenchanted Elder gear can't hold floor 900`() {
        val rate = survival(elder, 1.0, 900, 60)
        assertTrue("Elder survived floor 900 in $rate of runs", rate <= 0.10)
    }

    @Test
    fun `double Empowered gear holds floor 900 and mostly survives the summit`() {
        val at900 = survival(guardian, 1.8, 900, 60)
        assertTrue("double Empowered survived floor 900 in $at900 of runs", at900 >= 0.90)
        val atSummit = survival(guardian, 1.8, TowerScaling.SUMMIT_FLOOR, 100)
        assertTrue("double Empowered survived the summit in $atSummit of runs", atSummit in 0.70..0.97)
    }
}
