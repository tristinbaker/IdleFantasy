package com.fantasyidler.data.json

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Town Sieges (2.2.0), from data/siege.json: who attacks at each threat level, the warlords
 * leading every 5th threat, what each defense tier does, and what supplies are worth.
 * Display text lives in strings.xml (siege_faction_<id>_name, siege_warlord_<id>_name).
 */
@Serializable
data class SiegeData(
    /** Hours between a warband being sighted and reaching the walls. */
    @SerialName("arrival_hours") val arrivalHours: Int = 8,
    /** Warbands from the lowest threat up; each covers threat levels from its [SiegeFaction.threatMin]. */
    val factions: List<SiegeFaction>,
    val warlords: Map<String, SiegeWarlord>,
    /** Per tier (index 0 = tier 1) of each defense. */
    val walls: List<SiegeWallTier>,
    @SerialName("archer_tower") val archerTower: List<SiegeTowerTier>,
    @SerialName("mage_tower") val mageTower: List<SiegeTowerTier>,
    @SerialName("oil_cauldron") val oilCauldron: List<SiegeCauldronTier>,
    @SerialName("spike_pit") val spikePit: List<SiegePitTier>,
    /** Index 0 is the town watch you start with; 1..3 are the Barracks tiers. */
    val barracks: List<SiegeBarracksTier>,
    /** Max burn damage per log the Oil Cauldron can pour (mainland logs only). */
    @SerialName("cauldron_logs") val cauldronLogs: Map<String, Int>,
    /** Max damage per spike trap. */
    val spikes: Map<String, Int>,
    /** Wall HP one repair item restores before the Construction bonus. */
    val repairs: Map<String, Int>,
    /** A defender's meal heals this many times the food's usual heal (garrison HP runs on the player's x10 scale). */
    @SerialName("food_heal_mult") val foodHealMult: Int = 1,
    /** Most items of food one defender eats between waves. */
    @SerialName("meals_per_break") val mealsPerBreak: Int = Int.MAX_VALUE,
    /** Pet drop from warlords. */
    @SerialName("warlord_pet") val warlordPet: String,
    @SerialName("warlord_pet_chance") val warlordPetChance: Double,
)

@Serializable
data class SiegeFaction(
    val id: String,
    val emoji: String,
    @SerialName("threat_min") val threatMin: Int,
    /** Enemy keys from enemies.json, with their real stats and drop tables. */
    val enemies: List<String>,
    val warlord: String,
    /** How much stronger its soldiers get per threat level above [threatMin]; null = the default. */
    @SerialName("scale_per_threat") val scalePerThreat: Double? = null,
)

@Serializable
data class SiegeWarlord(
    val emoji: String,
    val hp: Int,
    val attack: Int,
    @SerialName("max_hit") val maxHit: Int,
    @SerialName("melee_defense") val meleeDefense: Int,
    @SerialName("ranged_defense") val rangedDefense: Int,
    @SerialName("magic_defense") val magicDefense: Int,
    /** Rolled once when the warlord falls. */
    val drops: List<DropEntry> = emptyList(),
)

@Serializable
data class SiegeWallTier(
    val hp: Int,
    /** Repair items the crews can use between waves. */
    @SerialName("repairs_per_break") val repairsPerBreak: Int,
)

/** Archer or Mage Tower: attacks per round and a flat accuracy bonus on top of your level. */
@Serializable
data class SiegeTowerTier(
    val attacks: Int,
    @SerialName("accuracy_bonus") val accuracyBonus: Int,
    /** Archer Tower only: added to the arrow's strength, like gear. */
    @SerialName("strength_bonus") val strengthBonus: Int = 0,
    /** Most shots the tower fires in one siege: arrows for the Archer Tower, casts for the Mage
     *  Tower (runes stocked = casts x the spell's rune cost, so pricier spells don't run dry sooner). */
    @SerialName("supply_cap") val supplyCap: Int = Int.MAX_VALUE,
)

@Serializable
data class SiegeCauldronTier(
    @SerialName("logs_per_pour") val logsPerPour: Int,
    /** Multiplies the log's burn damage. */
    @SerialName("damage_mult") val damageMult: Double,
    /** Most logs the cauldron stocks for one siege. */
    @SerialName("supply_cap") val supplyCap: Int = Int.MAX_VALUE,
)

@Serializable
data class SiegePitTier(
    /** Spike traps the pit holds each wave. */
    val traps: Int,
)

@Serializable
data class SiegeBarracksTier(
    /** Defenders at the gate: mercenaries, the guard pet, then town guards fill the rest. */
    val slots: Int,
    @SerialName("guard_attack") val guardAttack: Int,
    @SerialName("guard_max_hit") val guardMaxHit: Int,
    @SerialName("guard_defense") val guardDefense: Int,
    @SerialName("guard_hp") val guardHp: Int,
    /** Most food the garrison takes into one siege. */
    @SerialName("food_cap") val foodCap: Int = Int.MAX_VALUE,
)
