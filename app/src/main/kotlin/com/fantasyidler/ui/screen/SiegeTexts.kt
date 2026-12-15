package com.fantasyidler.ui.screen

import android.content.Context
import com.fantasyidler.R
import com.fantasyidler.data.json.EnemyData
import com.fantasyidler.data.json.SiegeData
import com.fantasyidler.data.json.SiegeFaction
import com.fantasyidler.repository.SiegeRepository
import com.fantasyidler.simulator.SiegeSimulator
import kotlin.math.roundToInt

/** What a siege defense does at [tier] (0 = not built), from siege.json. */
internal fun siegeDefenseText(ctx: Context, key: String, tier: Int, data: SiegeData): String = when (key) {
    SiegeRepository.WALLS -> data.walls.getOrNull(tier - 1)?.let { w ->
        ctx.getString(R.string.siege_defense_walls, siegeWallName(ctx, tier), w.hp, w.repairsPerBreak)
    } ?: ctx.getString(R.string.siege_defense_walls_none)
    SiegeRepository.BARRACKS -> data.barracks.getOrNull(tier)?.let { b ->
        ctx.getString(if (tier == 0) R.string.siege_defense_barracks_none else R.string.siege_defense_barracks, b.slots)
    } ?: ""
    SiegeRepository.ARCHER_TOWER -> data.archerTower.getOrNull(tier - 1)?.let { t ->
        ctx.getString(R.string.siege_defense_archer_tower, t.attacks, t.accuracyBonus, t.strengthBonus)
    } ?: ctx.getString(R.string.siege_defense_not_built)
    SiegeRepository.OIL_CAULDRON -> data.oilCauldron.getOrNull(tier - 1)?.let { c ->
        ctx.getString(R.string.siege_defense_oil_cauldron, c.logsPerPour, SiegeSimulator.POUR_EVERY, (c.damageMult * 100).roundToInt())
    } ?: ctx.getString(R.string.siege_defense_not_built)
    SiegeRepository.SPIKE_PIT -> data.spikePit.getOrNull(tier - 1)?.let { p ->
        ctx.getString(R.string.siege_defense_spike_pit, p.traps)
    } ?: ctx.getString(R.string.siege_defense_not_built)
    SiegeRepository.MAGE_TOWER -> data.mageTower.getOrNull(tier - 1)?.let { t ->
        ctx.getString(R.string.siege_defense_mage_tower, t.attacks, t.accuracyBonus)
    } ?: ctx.getString(R.string.siege_defense_not_built)
    else -> ""
}

internal fun siegeWallName(ctx: Context, tier: Int): String = ctx.getString(when (tier) {
    1    -> R.string.siege_wall_tier_1
    2    -> R.string.siege_wall_tier_2
    3    -> R.string.siege_wall_tier_3
    else -> R.string.siege_wall_tier_4
})

/**
 * Which kind of attack the warband's soldiers defend worst against, from their real defense
 * stats: "melee", "ranged" or "magic". The sighting shows it so the player can pick supplies.
 */
internal fun siegeWeakPoint(faction: SiegeFaction, enemies: Map<String, EnemyData>): String {
    val pool = faction.enemies.mapNotNull { enemies[it]?.defensiveStats }
    if (pool.isEmpty()) return "melee"
    val melee = pool.sumOf { maxOf(it.attackDefense, it.strengthDefense) }
    val ranged = pool.sumOf { it.rangedDefense }
    val magic = pool.sumOf { it.magicDefense }
    return when (minOf(melee, ranged, magic)) {
        ranged -> "ranged"
        magic  -> "magic"
        else   -> "melee"
    }
}

internal fun siegeStyleWord(ctx: Context, style: String): String = ctx.getString(when (style) {
    "ranged" -> R.string.siege_weak_ranged
    "magic"  -> R.string.siege_weak_magic
    else     -> R.string.siege_weak_melee
})
