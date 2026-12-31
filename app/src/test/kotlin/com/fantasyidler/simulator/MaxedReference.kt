package com.fantasyidler.simulator

import com.fantasyidler.data.json.EquipmentData
import com.fantasyidler.data.model.EnchantEffect
import com.fantasyidler.data.model.EnchantLine
import com.fantasyidler.data.model.Enchanting
import com.fantasyidler.data.model.Tempering
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.roundToInt

/**
 * The fully maxed endgame character Hard Mode is tuned against, built from the real data and
 * the game's own Tempering and enchant math (2.4.1 recalibration):
 * • best normal gear per style (Guardian armor, the best jewelry and weapon for the style; a
 *   two-handed weapon gives up the shield), everything Tempered to [tier]
 * • every piece carries a maxed Legendary Empowered line plus a maxed second line (Power on
 *   weapons, Defense on armor), both at the full Mastery +30%
 * • levels 99 + 23 (prestige combat_stat_flat) + 10 (Overload), Double Hit 15% and Second
 *   Chance for melee, 300 lavafin
 * [awakened] swaps in that style's Awakened weapon (the Awakened gear target).
 */
object MaxedReference {
    const val LEVEL = 99 + 23 + 10
    const val DOUBLE_HIT = 0.15
    const val FOOD_KEY = "lavafin"
    const val FOOD_HEAL = 26
    val FOOD = mapOf(FOOD_KEY to 300)
    val HEAL = mapOf(FOOD_KEY to FOOD_HEAL)
    /** Blood Wave, the strongest spell a maxed mage casts. */
    const val SPELL_BASE = 44

    data class Character(val style: String, val atk: Int, val str: Int, val def: Int, val speed: Double)

    private val guardian = listOf("guardian_helm", "guardian_platebody", "guardian_platelegs", "guardian_boots", "tower_cape", "amulet_of_the_void")
    private val loadouts = mapOf(
        "strength" to Triple("void_reaver", "awakened_void_reaver", "ring_of_flame"),
        "ranged"   to Triple("elven_longbow", "awakened_dragonbone_longbow", "ring_of_the_seas"),
        "magic"    to Triple("trident_of_the_seas", "awakened_trident_of_the_seas", "kraken_tentacle"),
    )

    private val equipment: Map<String, EquipmentData> by lazy {
        val f = listOf("src/main/assets/data/equipment.json", "app/src/main/assets/data/equipment.json").map(::File).first { it.exists() }
        Json { ignoreUnknownKeys = true }.decodeFromString(f.readText())
    }

    private val mastery = 1.3
    private fun line(effect: EnchantEffect, value: Int) = EnchantLine(effect.key, "legendary", (value * mastery).roundToInt(), 1f)
    private val weaponLines = listOf(line(EnchantEffect.EMPOWERED, 40), line(EnchantEffect.POWER, 22))
    private val armorLines = listOf(line(EnchantEffect.EMPOWERED, 40), line(EnchantEffect.DEFENSE, 22))

    fun character(
        style: String, tier: Int = 0, awakened: Boolean = false,
        rangedScale: Double = Enchanting.EMPOWERED_RANGED_DAMAGE_SCALE, magicScale: Double = Enchanting.EMPOWERED_MAGIC_DAMAGE_SCALE,
        temperRangedScale: Double = Enchanting.TEMPER_RANGED_DAMAGE_SCALE, temperMagicScale: Double = Enchanting.TEMPER_MAGIC_DAMAGE_SCALE,
    ): Character {
        fun up(item: EquipmentData, lines: List<EnchantLine>) =
            Enchanting.applyToItem(Tempering.applyToItem(item, tier, temperRangedScale, temperMagicScale), lines, rangedScale, magicScale)
        val (weaponKey, awakenedKey, ring) = loadouts.getValue(style)
        val weapon = up(equipment.getValue(if (awakened) awakenedKey else weaponKey), weaponLines)
        val armorKeys = guardian + ring + if (weapon.twoHanded) emptyList() else listOf("guardian_shield")
        val armor = armorKeys.map { up(equipment.getValue(it), armorLines) }
        val all = armor + weapon
        val atk = all.sumOf { it.attackBonus + when (style) { "ranged" -> it.rangedAttackBonus ?: 0; "magic" -> it.magicAttackBonus ?: 0; else -> 0 } }
        val str = all.sumOf { when (style) { "ranged" -> it.rangedStrengthBonus ?: 0; "magic" -> it.magicDamageBonus ?: 0; else -> it.strengthBonus } }
        return Character(style, atk, str, all.sumOf { it.defenseBonus }, weapon.attackSpeed ?: CombatSimulator.BASE_ATTACK_SPEED_SEC)
    }

    val STYLES = listOf("strength", "ranged", "magic")

    /** A maxed character partway between whole Tempering tiers (stats lerped). */
    fun atTier(style: String, tier: Double): Character {
        val whole = tier.toInt().coerceIn(0, 3)
        val lo = character(style, whole)
        val hi = character(style, (whole + 1).coerceAtMost(3))
        val f = (tier - whole).coerceIn(0.0, 1.0)
        fun l(a: Int, b: Int) = (a + (b - a) * f).roundToInt()
        return lo.copy(atk = l(lo.atk, hi.atk), str = l(lo.str, hi.str), def = l(lo.def, hi.def))
    }

    /** The Tempering tier a player is expected to have on reaching ladder rung [index]. */
    fun arrivalTier(index: Int): Double = (index / 4) + (index % 4) * 0.25

    fun runDungeon(c: Character, dungeon: com.fantasyidler.data.json.DungeonData, enemies: Map<String, com.fantasyidler.data.json.EnemyData>,
                   seed: Int, food: Map<String, Int> = FOOD) = CombatSimulator.simulateDungeon(
        dungeon = dungeon, enemies = enemies,
        playerAttack = LEVEL, playerStrength = LEVEL, playerDefence = LEVEL + c.def, playerHp = 99,
        weaponAttackBonus = c.atk, weaponStrengthBonus = if (c.style == "strength") c.str else 0,
        combatStyle = c.style, playerRanged = LEVEL, playerMagic = LEVEL,
        rangedGearStrengthBonus = if (c.style == "ranged") c.str else 0,
        spellMaxHit = if (c.style == "magic") SPELL_BASE + c.str else 0,
        availableArrows = if (c.style == "ranged") mapOf("runite_arrow" to 5000) else emptyMap(),
        arrowStrengthBonuses = ArrowStats.STRENGTH_BONUS, attackSpeedSec = c.speed,
        doubleHitChance = if (c.style == "strength") DOUBLE_HIT else 0.0, secondChance = c.style == "strength",
        equippedFood = food, foodHealValues = HEAL, random = kotlin.random.Random(seed),
    ).frames

    fun runBoss(c: Character, boss: com.fantasyidler.data.json.BossData, seed: Int, eatThresholdPct: Int = 50) = CombatSimulator.simulateBoss(
        boss = boss, bossKey = boss.id,
        playerAttack = LEVEL, playerStrength = LEVEL, playerDefence = LEVEL + c.def, playerHp = 99,
        weaponAttackBonus = c.atk, weaponStrBonus = if (c.style == "strength") c.str else 0,
        combatStyle = c.style, playerRanged = LEVEL, playerMagic = LEVEL,
        rangedGearStrengthBonus = if (c.style == "ranged") c.str else 0,
        spellMaxHit = if (c.style == "magic") SPELL_BASE + c.str else 0,
        availableArrows = if (c.style == "ranged") mapOf("runite_arrow" to 5000) else emptyMap(),
        arrowStrengthBonuses = ArrowStats.STRENGTH_BONUS, attackSpeedSec = c.speed,
        doubleHitChance = if (c.style == "strength") DOUBLE_HIT else 0.0, secondChance = c.style == "strength",
        equippedFood = FOOD, foodHealValues = HEAL, eatThresholdPct = eatThresholdPct, random = kotlin.random.Random(seed),
    )
}
