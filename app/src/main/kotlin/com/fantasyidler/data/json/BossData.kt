package com.fantasyidler.data.json

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class BossData(
    val id: String,
    @SerialName("display_name") val displayName: String,
    val emoji: String,
    val description: String,
    @SerialName("combat_level_required") val combatLevelRequired: Int,
    @SerialName("duration_minutes") val durationMinutes: Int,
    val hp: Int,
    @SerialName("combat_stats") val combatStats: BossCombatStats,
    @SerialName("defensive_stats") val defensiveStats: BossDefensiveStats,
    @SerialName("xp_rewards") val xpRewards: Map<String, Int>,
    @SerialName("common_loot") val commonLoot: BossCommonLoot,
    @SerialName("rare_drops") val rareDrops: List<BossRareDrop>,
    val pet: BossPet? = null,
    val tags: List<String> = emptyList(),
    /** Seasonal Events: non-null if this boss should only appear while the matching event is active. */
    @SerialName("event_key") val eventKey: String? = null,
    /** True for bosses only unlocked by completing the Grand Monument (Eternal Flame lit). */
    @SerialName("requires_monument") val requiresMonument: Boolean = false,
    /** True for bosses only unlocked once the town Dock has been built (Construction 90). */
    @SerialName("requires_dock") val requiresDock: Boolean = false,
    /** Main story boss: listed only once the player's story reaches its chapter (MainStory). */
    @SerialName("requires_story") val requiresStory: Boolean = false,
    /** Bosses that require a minimum total level to unlock. 0 = no total-level gate. */
    @SerialName("total_level_required") val totalLevelRequired: Int = 0,
    /** Raid-tier boss: tuned to be unbeatable solo, fought with hired mercenaries. */
    val raid: Boolean = false,
    /** Hard Mode Awakened boss mechanics; null on every normal boss. */
    val awakened: AwakenedMechanics? = null,
)

/** Awakened boss rules, applied by CombatSimulator.simulateBoss. Zero or empty turns a rule off. */
@Serializable
data class AwakenedMechanics(
    /** From this minute (1-based) on, boss damage grows by [enrageStep] of its max hit per minute. */
    @SerialName("enrage_minute") val enrageMinute: Int = 0,
    @SerialName("enrage_step") val enrageStep: Double = 0.0,
    /** Every this many minutes a minion with [addHp] spawns; it heals the boss [addHealPerTick]
     *  a tick and takes the player's hits until it dies. */
    @SerialName("add_every_minutes") val addEveryMinutes: Int = 0,
    @SerialName("add_hp") val addHp: Int = 0,
    @SerialName("add_heal_per_tick") val addHealPerTick: Int = 0,
    /** Every this many boss attacks is an unavoidable hit of [burstMult] times its max hit. */
    @SerialName("burst_every_attacks") val burstEveryAttacks: Int = 0,
    @SerialName("burst_mult") val burstMult: Double = 0.0,
    /** HP thresholds where the boss starts resisting a style family; latest reached wins. */
    val phases: List<AwakenedPhase> = emptyList(),
    /** Style family ("melee", "ranged", "magic") whose hits deal [weakMult] times damage. */
    @SerialName("weak_style") val weakStyle: String? = null,
    @SerialName("weak_mult") val weakMult: Double = 1.0,
)

@Serializable
data class AwakenedPhase(
    /** Applies once boss HP is at or below this percent of its max. */
    @SerialName("below_hp_pct") val belowHpPct: Int,
    /** "melee", "ranged" or "magic". */
    @SerialName("resist_style") val resistStyle: String,
    /** Boss defense multiplier against that style family. */
    @SerialName("resist_mult") val resistMult: Double = 2.0,
)

@Serializable
data class BossCombatStats(
    @SerialName("attack_level")  val attackLevel:   Int = 1,
    @SerialName("strength_level") val strengthLevel: Int = 1,
    @SerialName("defense_level") val defenseLevel:  Int = 1,
    @SerialName("attack_bonus")  val attackBonus:   Int = 0,
    @SerialName("strength_bonus") val strengthBonus: Int = 0,
)

@Serializable
data class BossDefensiveStats(
    @SerialName("attack_defense")   val attackDefense:   Int = 0,
    @SerialName("strength_defense") val strengthDefense: Int = 0,
    @SerialName("ranged_defense")   val rangedDefense:   Int = 0,
    @SerialName("magic_defense")    val magicDefense:    Int = 0,
)

@Serializable
data class BossCommonLoot(
    @SerialName("coins_min") val coinsMin: Int,
    @SerialName("coins_max") val coinsMax: Int,
    val items: Map<String, BossLootRange>,
)

@Serializable
data class BossLootRange(
    val min: Int,
    val max: Int,
)

@Serializable
data class BossRareDrop(
    val item: String,
    val chance: Double,
)

@Serializable
data class BossPet(
    val id: String,
    @SerialName("display_name") val displayName: String,
    val emoji: String,
    val chance: Double,
)
