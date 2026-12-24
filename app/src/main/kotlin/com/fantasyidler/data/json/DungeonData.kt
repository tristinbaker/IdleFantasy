package com.fantasyidler.data.json

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class DungeonData(
    val name: String,
    @SerialName("display_name") val displayName: String,
    val description: String,
    @SerialName("recommended_level") val recommendedLevel: Int,
    @SerialName("encounter_rate") val encounterRate: Double,
    @SerialName("enemy_spawns") val enemySpawns: List<EnemySpawn>,
    /** When true this dungeon is only accessible via a lore unlock, not the normal level gate. */
    @SerialName("lore_unlock_only") val loreUnlockOnly: Boolean = false,
    /** Rolled once per completed dungeon run (not per kill). Uses same type as BossRareDrop. */
    @SerialName("rare_drops") val rareDrops: List<DungeonRareDrop> = emptyList(),
    /** When true the player cannot die here; HP is clamped to 1 minimum. */
    @SerialName("safe_zone") val safeZone: Boolean = false,
    /** Hint shown in the dungeon list when lore-locked; overrides the generic expedition hint string. */
    @SerialName("lore_hint") val loreHint: String? = null,
    /** Seasonal Events: non-null if this dungeon should only appear while the matching event is active. */
    @SerialName("event_key") val eventKey: String? = null,
    /** Hard Mode rule for this dungeon; null on every normal dungeon. */
    val affix: DungeonAffix? = null,
    /** Hard Mode: kills needed, on top of surviving, for a run to count as a clear. 0 = none. */
    @SerialName("clear_kills") val clearKills: Int = 0,
)

/**
 * A Hard Mode dungeon's rule, applied by CombatSimulator.simulateDungeon. What [magnitude]
 * and [period] mean depends on [type]; see [DungeonAffix.Companion] for each one.
 */
@Serializable
data class DungeonAffix(
    val type: String,
    val magnitude: Double = 0.0,
    /** Enemy attacks between triggers, for counted affixes (Ambush, Dragonfire). */
    val period: Int = 0,
    /** Hellforged only: the style family that deals no damage, set when the session starts. */
    @SerialName("immune_style") val immuneStyle: String? = null,
) {
    companion object {
        /** Each enemy attack turn rolls two hits (a pair); low enemy HP lives in the data. */
        const val STAMPEDE = "stampede"
        /** Landed melee and ranged hits are dodged with chance [magnitude]; magic always lands. */
        const val HEXFIRE = "hexfire"
        /** An enemy's first [period] attacks deal [magnitude] times damage. */
        const val AMBUSH = "ambush"
        /** Food heals [magnitude] (a fraction) less. */
        const val VENOM = "venom"
        /** Each landed enemy hit takes one item from that minute's loot with chance [magnitude]. */
        const val CUTPURSE = "cutpurse"
        /** A kill revives once as "<enemy>_risen" unless the blow was magic or overkilled by [magnitude] of its HP. */
        const val RESTLESS = "restless"
        /** Data only: high enemy melee defense. */
        const val SHIELD_WALL = "shield_wall"
        /** Enemy max hit grows by up to [magnitude] (a fraction) as its HP drops. */
        const val BLOODRAGE = "bloodrage"
        /** [magnitude] HP of burn damage per 2.4 s of fight time, whatever the weapon speed. */
        const val SCORCHED = "scorched"
        /** Every [period]th enemy attack is a breath: if it lands, a fixed hit of [magnitude] times its max hit. */
        const val DRAGONFIRE = "dragonfire"
        /** The [immuneStyle] family deals no damage. */
        const val HELLFORGED = "hellforged"
        /** Each player miss lets the ward strike the player for [magnitude] times the enemy's max hit. */
        const val WARDED = "warded"

        /** Style families for Hellforged, rotated once per game day so it's known before starting. */
        val STYLE_FAMILIES = listOf("melee", "ranged", "magic")
        fun hellforgedStyleFor(gameDay: Int): String = STYLE_FAMILIES[Math.floorMod(gameDay, STYLE_FAMILIES.size)]

        /** "attack" and "strength" (and legacy "melee") are the melee family. */
        fun styleFamily(combatStyle: String): String = when (combatStyle) {
            "ranged" -> "ranged"
            "magic"  -> "magic"
            else     -> "melee"
        }
    }
}

@Serializable
data class DungeonRareDrop(
    val item: String,
    val chance: Double,
)

@Serializable
data class EnemySpawn(
    val enemy: String,
    val weight: Int,
)
