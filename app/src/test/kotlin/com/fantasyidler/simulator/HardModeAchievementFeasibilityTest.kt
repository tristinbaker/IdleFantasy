package com.fantasyidler.simulator

import com.fantasyidler.data.json.BossData
import com.fantasyidler.data.json.DungeonData
import com.fantasyidler.data.json.EnemyData
import com.fantasyidler.data.model.HardMode
import com.fantasyidler.repository.HiddenAchievements
import kotlinx.serialization.json.Json
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * The Hard Mode hidden achievements must stay earnable as Hard content gets retuned: each runs
 * the real shipped data with a fully Tempered (III) endgame character in the style the content
 * favors, and needs at least one success.
 */
class HardModeAchievementFeasibilityTest {
    private val json = Json { ignoreUnknownKeys = true }
    private fun asset(name: String): File =
        listOf("src/main/assets/data/$name", "app/src/main/assets/data/$name").map(::File).first { it.exists() }
    private val dungeons: Map<String, DungeonData> by lazy {
        asset("dungeons_hard").listFiles()!!.map { json.decodeFromString<DungeonData>(it.readText()) }.associateBy { it.name }
    }
    private val enemies: Map<String, EnemyData> by lazy { json.decodeFromString(asset("enemies_hard.json").readText()) }
    private val bosses: Map<String, BossData> by lazy { json.decodeFromString(asset("raid_bosses_awakened.json").readText()) }

    private data class Ref(val style: String, val atk: Int, val str: Int, val def: Int, val speed: Double)
    private val refs = mapOf(
        "melee"  to Ref("strength", 259, 300, 1535, 2.4),
        "ranged" to Ref("ranged", 285, 133, 1524, 1.8),
        "magic"  to Ref("magic", 349, 60, 1543, 1.5),
    )
    private val m = 1.3

    private fun run(key: String, style: String, seed: Int, food: Boolean = true) = refs.getValue(style).let { r ->
        CombatSimulator.simulateDungeon(
            dungeon = HardMode.forStart(dungeons.getValue(key), 0), enemies = enemies,
            playerAttack = 99, playerStrength = 99, playerDefence = 99 + (r.def * m).roundToInt(), playerHp = 99,
            weaponAttackBonus = (r.atk * m).roundToInt(), weaponStrengthBonus = if (r.style == "strength") (r.str * m).roundToInt() else 0,
            combatStyle = r.style, playerRanged = 99, playerMagic = 99,
            rangedGearStrengthBonus = if (r.style == "ranged") (r.str * m).roundToInt() else 0,
            spellMaxHit = if (r.style == "magic") 44 + (r.str * m).roundToInt() else 0,
            availableArrows = if (r.style == "ranged") mapOf("runite_arrow" to 5000) else emptyMap(),
            arrowStrengthBonuses = ArrowStats.STRENGTH_BONUS, attackSpeedSec = r.speed,
            equippedFood = if (food) mapOf("lavafin" to 300) else emptyMap(), foodHealValues = mapOf("lavafin" to 26),
            random = Random(seed),
        ).frames
    }
    private fun cleared(key: String, frames: List<com.fantasyidler.data.model.SessionFrame>) =
        frames.none { it.died } && frames.sumOf { it.kills } >= dungeons.getValue(key).clearKills

    @Test fun `Iron Stomach - some Hard rung can be cleared on little food`() {
        val any = HardMode.LADDER.any { key -> refs.keys.any { style -> (1..120).any { s ->
            run(key, style, s).let { cleared(key, it) && it.sumOf { f -> f.foodConsumed.values.sum() } <= HiddenAchievements.IRON_STOMACH_MAX_FOOD }
        } } }
        assertTrue("no Hard clear ever ate ${HiddenAchievements.IRON_STOMACH_MAX_FOOD} food or fewer", any)
    }

    @Test fun `Untouchable - Hard Bandit Camp can be cleared losing few items`() {
        val key = "hard_bandit_camp"
        val ok = refs.keys.any { style -> (1..200).any { s ->
            run(key, style, s).let { cleared(key, it) && it.sumOf { f -> f.stolen } <= HiddenAchievements.UNTOUCHABLE_MAX_STEALS }
        } }
        assertTrue("never cleared Bandit Camp losing ${HiddenAchievements.UNTOUCHABLE_MAX_STEALS} items or fewer", ok)
    }

    @Test fun `Rest in Pieces - Hard Undead Crypt can be cleared with no enemy rising`() {
        val key = "hard_undead_crypt"
        val ok = (1..40).any { s -> run(key, "magic", s).let { cleared(key, it) && it.none { f -> f.spawnsAfterKills.any { k -> k.endsWith("_risen") } } } }
        assertTrue("magic never cleared the Crypt without a revive", ok)
    }

    @Test fun `By a Thread - an Awakened win under 5 percent HP happens`() {
        val ok = bosses.values.any { b ->
            val r = refs.getValue(b.awakened!!.weakStyle ?: "melee")
            (0 until 400).any { i ->
                val f = CombatSimulator.simulateBoss(
                    boss = b, bossKey = b.id, playerAttack = 99, playerStrength = 99,
                    playerDefence = 99 + (r.def * 1.34).roundToInt(), playerHp = 99,
                    weaponAttackBonus = (r.atk * 1.43).roundToInt(), weaponStrBonus = if (r.style == "strength") (r.str * 1.43).roundToInt() else 0,
                    combatStyle = r.style, playerRanged = 99, playerMagic = 99,
                    rangedGearStrengthBonus = if (r.style == "ranged") (r.str * 1.43).roundToInt() else 0,
                    spellMaxHit = if (r.style == "magic") 44 + (r.str * 1.43).roundToInt() else 0,
                    availableArrows = if (r.style == "ranged") mapOf("runite_arrow" to 5000) else emptyMap(),
                    arrowStrengthBonuses = ArrowStats.STRENGTH_BONUS, attackSpeedSec = r.speed,
                    equippedFood = mapOf("lavafin" to 300), foodHealValues = mapOf("lavafin" to 26), random = Random(i),
                )
                val last = f.last()
                last.kills == 1 && last.hpAfter > 0 && last.hpAfter < last.maxHp * HiddenAchievements.BY_A_THREAD_HP_FRACTION
            }
        }
        assertTrue("no Awakened win ever ended under 5% HP", ok)
    }
}
