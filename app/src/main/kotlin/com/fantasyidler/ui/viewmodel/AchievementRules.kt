package com.fantasyidler.ui.viewmodel

import com.fantasyidler.R
import com.fantasyidler.data.json.PrestigeNodeData
import com.fantasyidler.data.model.EnchantQuality
import com.fantasyidler.data.model.EnchantTier
import com.fantasyidler.data.model.EquipSlot
import com.fantasyidler.data.model.HardMode
import com.fantasyidler.data.model.HardModeState
import com.fantasyidler.data.model.Tempering
import com.fantasyidler.data.model.OwnedPet
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.data.model.Skills
import com.fantasyidler.repository.GameDataRepository
import com.fantasyidler.simulator.PetBattle
import com.fantasyidler.simulator.PrestigeBoosts

/**
 * Inputs for the regular achievement checks. Derived values are lazy so each one is only worked
 * out if an achievement that needs it is still locked.
 */
class AchievementState(
    val levels: Map<String, Int>,
    val pets: List<OwnedPet>,
    val flags: PlayerFlags,
    val equipped: Map<String, String?>,
    val completedQuests: Int,
    val enchantMult: Double,
    val gameData: GameDataRepository,
    /** Hard Mode progress (from Player.featureState). */
    val hard: HardModeState = HardModeState(),
) {
    val totalLevel by lazy { totalLevelFrom(levels) }
    val combatLevel by lazy { combatLevelFrom(levels) }
    val prestige: Map<String, Int> get() = flags.skillPrestige
    val petLevels by lazy { pets.map { PetBattle.level(it.xp) } }
    val enchantLines by lazy { flags.enchantments.values.flatten() }

    private val race by lazy { PrestigeBoosts.playerRace(flags) }
    private fun raceNodes(nodes: List<PrestigeNodeData>) =
        nodes.filter { PrestigeBoosts.isNodeAvailableToRace(it, race) }
    private fun allOwned(skill: String, nodes: List<PrestigeNodeData>): Boolean {
        val owned = flags.prestigeNodes[skill].orEmpty().toSet()
        return nodes.isNotEmpty() && nodes.all { it.id in owned }
    }
    val anyPathComplete by lazy {
        gameData.prestigeTrees.any { (skill, tree) ->
            tree.paths.filterNot { it.auto }.any { allOwned(skill, raceNodes(it.nodes)) }
        }
    }
    val anyTreeMaxed by lazy {
        gameData.prestigeTrees.any { (skill, tree) ->
            val autoDone = tree.paths.filter { it.auto }
                .all { (flags.skillPrestige[skill] ?: 0) >= it.nodes.size }
            autoDone && allOwned(skill, raceNodes(tree.paths.filterNot { it.auto }.flatMap { it.nodes }))
        }
    }

    // The siege defenses are optional, so the town's own buildings are what count here.
    val townKeys by lazy { gameData.townBuildings.filterValues { !it.isDefense }.keys }
    fun townTier(key: String) = flags.townBuildingTiers[key] ?: 0
    fun townMax(key: String) = gameData.townBuildings[key]?.tiers?.size ?: 0
}

data class AchievementDefinition(
    val id: String,
    val group: String,
    val nameRes: Int,
    val descRes: Int,
    val emoji: String,
    val isEarned: (AchievementState) -> Boolean,
)

/**
 * The regular (counted) achievements. Once earned they're saved into
 * [PlayerFlags.hiddenAchievements] alongside the hidden ones (the ids never overlap, pinned by
 * AchievementRulesTest), so new content, a prestige reset or unequipping gear never takes one away.
 */
object AchievementRules {

    private fun def(id: String, group: String, nameRes: Int, descRes: Int, emoji: String, isEarned: (AchievementState) -> Boolean) =
        AchievementDefinition(id, group, nameRes, descRes, emoji, isEarned)

    private val ARMOR_SET = listOf(EquipSlot.HEAD, EquipSlot.BODY, EquipSlot.LEGS, EquipSlot.BOOTS)

    /** Display order, grouped. */
    val ALL: List<AchievementDefinition> = listOf(
        def("total_50",   "Levelling", R.string.achievement_total_50_name,   R.string.achievement_total_50_desc,   "⚔️") { it.totalLevel >= 50 },
        def("total_100",  "Levelling", R.string.achievement_total_100_name,  R.string.achievement_total_100_desc,  "🗺️") { it.totalLevel >= 100 },
        def("total_250",  "Levelling", R.string.achievement_total_250_name,  R.string.achievement_total_250_desc,  "📈") { it.totalLevel >= 250 },
        def("total_500",  "Levelling", R.string.achievement_total_500_name,  R.string.achievement_total_500_desc,  "🏅") { it.totalLevel >= 500 },
        def("total_750",  "Levelling", R.string.achievement_total_750_name,  R.string.achievement_total_750_desc,  "🥇") { it.totalLevel >= 750 },
        def("total_1000", "Levelling", R.string.achievement_total_1000_name, R.string.achievement_total_1000_desc, "🌟") { it.totalLevel >= 1000 },
        def("total_1500", "Levelling", R.string.achievement_total_1500_name, R.string.achievement_total_1500_desc, "👑") { it.totalLevel >= 1500 },
        def("skill_99",   "Levelling", R.string.achievement_skill_99_name,   R.string.achievement_skill_99_desc,   "💯") { s -> s.levels.values.any { it >= 99 } || s.prestige.values.any { it >= 1 } },
        def("all_99",     "Levelling", R.string.achievement_all_99_name,     R.string.achievement_all_99_desc,     "🏆") { s -> Skills.ALL.all { (s.levels[it] ?: 1) >= 99 } },

        def("combat_10",  "Combat", R.string.achievement_combat_10_name,  R.string.achievement_combat_10_desc,  "🗡️") { it.combatLevel >= 10 },
        def("combat_30",  "Combat", R.string.achievement_combat_30_name,  R.string.achievement_combat_30_desc,  "⚔️") { it.combatLevel >= 30 },
        def("combat_50",  "Combat", R.string.achievement_combat_50_name,  R.string.achievement_combat_50_desc,  "🛡️") { it.combatLevel >= 50 },
        def("combat_75",  "Combat", R.string.achievement_combat_75_name,  R.string.achievement_combat_75_desc,  "💀") { it.combatLevel >= 75 },
        def("combat_99",  "Combat", R.string.achievement_combat_99_name,  R.string.achievement_combat_99_desc,  "👹") { it.combatLevel >= 99 },
        def("combat_113", "Combat", R.string.achievement_combat_113_name, R.string.achievement_combat_113_desc, "🏆") { it.combatLevel >= 113 },

        def("quest_1",   "Quests", R.string.achievement_quest_1_name,   R.string.achievement_quest_1_desc,   "📜") { it.completedQuests >= 1 },
        def("quest_5",   "Quests", R.string.achievement_quest_5_name,   R.string.achievement_quest_5_desc,   "📜") { it.completedQuests >= 5 },
        def("quest_25",  "Quests", R.string.achievement_quest_25_name,  R.string.achievement_quest_25_desc,  "📚") { it.completedQuests >= 25 },
        def("quest_50",  "Quests", R.string.achievement_quest_50_name,  R.string.achievement_quest_50_desc,  "🏅") { it.completedQuests >= 50 },
        def("quest_all", "Quests", R.string.achievement_quest_all_name, R.string.achievement_quest_all_desc, "🏆") { it.completedQuests >= it.gameData.quests.size },

        def("pet_first", "Collection", R.string.achievement_pet_first_name, R.string.achievement_pet_first_desc, "🐾") { it.pets.isNotEmpty() },
        def("pet_all",   "Collection", R.string.achievement_pet_all_name,   R.string.achievement_pet_all_desc,   "🦁") { it.pets.size >= it.gameData.pets.size },

        def("prestige_first",         "Prestige", R.string.achievement_prestige_first_name,         R.string.achievement_prestige_first_desc,         "⭐") { s -> s.prestige.values.any { it >= 1 } },
        def("prestige_node_first",    "Prestige", R.string.achievement_prestige_node_first_name,    R.string.achievement_prestige_node_first_desc,    "🌱") { s -> s.flags.prestigeNodes.values.any { it.isNotEmpty() } },
        def("prestige_path_complete", "Prestige", R.string.achievement_prestige_path_complete_name, R.string.achievement_prestige_path_complete_desc, "🏁") { it.anyPathComplete },
        def("prestige_all_1",         "Prestige", R.string.achievement_prestige_all_1_name,         R.string.achievement_prestige_all_1_desc,         "⭐⭐") { s -> Skills.ALL.all { (s.prestige[it] ?: 0) >= 1 } },
        def("prestige_tree_one",      "Prestige", R.string.achievement_prestige_tree_one_name,      R.string.achievement_prestige_tree_one_desc,      "🌟") { it.anyTreeMaxed },
        def("prestige_all_3",         "Prestige", R.string.achievement_prestige_all_3_name,         R.string.achievement_prestige_all_3_desc,         "👑") { s -> Skills.ALL.all { (s.prestige[it] ?: 0) >= 3 } },

        def("town_first_upgrade", "Town", R.string.achievement_town_first_upgrade_name, R.string.achievement_town_first_upgrade_desc, "🏗️") { s -> s.townKeys.any { s.townTier(it) >= 1 } },
        def("town_all_tier1",     "Town", R.string.achievement_town_all_tier1_name,     R.string.achievement_town_all_tier1_desc,     "🏘️") { s -> s.townKeys.all { s.townTier(it) >= 1 } },
        def("town_one_maxed",     "Town", R.string.achievement_town_one_maxed_name,     R.string.achievement_town_one_maxed_desc,     "🏰") { s -> s.townKeys.any { s.townTier(it) >= s.townMax(it) } },
        def("town_all_maxed",     "Town", R.string.achievement_town_all_maxed_name,     R.string.achievement_town_all_maxed_desc,     "👑") { s -> s.townKeys.all { s.townTier(it) >= s.townMax(it) } },

        def("arena_first_win",  "Arena", R.string.achievement_arena_first_win_name,  R.string.achievement_arena_first_win_desc,  "🏟️") { it.flags.petArenaWins >= 1 },
        def("arena_evolution",  "Arena", R.string.achievement_arena_evolution_name,  R.string.achievement_arena_evolution_desc,  "✨") { s -> s.petLevels.any { it >= PetBattle.STAGE_2_LEVEL } },
        def("arena_pet_99",     "Arena", R.string.achievement_arena_pet_99_name,     R.string.achievement_arena_pet_99_desc,     "💞") { s -> s.petLevels.any { it >= PetBattle.MAX_LEVEL } },
        def("arena_all_badges", "Arena", R.string.achievement_arena_all_badges_name, R.string.achievement_arena_all_badges_desc, "🏅") { s ->
            s.gameData.petArena.trainers.isNotEmpty() && s.gameData.petArena.trainers.all { it.id in s.flags.petBadges }
        },
        def("arena_ultimate",   "Arena", R.string.achievement_arena_ultimate_name,   R.string.achievement_arena_ultimate_desc,   "🐲") { it.flags.petUltimateWins > 0 },
        def("arena_ascend",     "Arena", R.string.achievement_arena_ascend_name,     R.string.achievement_arena_ascend_desc,     "⭐") { s -> s.pets.any { it.ascension > 0 } },
        def("arena_ascend_max", "Arena", R.string.achievement_arena_ascend_max_name, R.string.achievement_arena_ascend_max_desc, "🌟") { s ->
            s.pets.any { p -> s.gameData.pets[p.id]?.let { PetBattle.maxAscension(it) }?.let { max -> max > 0 && p.ascension >= max } == true }
        },

        def("siege_first",     "Sieges", R.string.achievement_siege_first_name,     R.string.achievement_siege_first_desc,     "🏰") { it.flags.siegeWins >= 1 },
        def("siege_steady",    "Sieges", R.string.achievement_siege_steady_name,    R.string.achievement_siege_steady_desc,    "🧱") { it.flags.siegeSteadyHolds >= 1 },
        def("siege_warlord",   "Sieges", R.string.achievement_siege_warlord_name,   R.string.achievement_siege_warlord_desc,   "⚔️") { it.flags.siegeWarlordsSlain >= 1 },
        def("siege_threat_25", "Sieges", R.string.achievement_siege_threat_25_name, R.string.achievement_siege_threat_25_desc, "🛡️") { it.flags.siegeBestThreat >= 25 },
        def("siege_threat_50", "Sieges", R.string.achievement_siege_threat_50_name, R.string.achievement_siege_threat_50_desc, "👑") { it.flags.siegeBestThreat >= 50 },
        def("siege_guardian",  "Sieges", R.string.achievement_siege_guardian_name,  R.string.achievement_siege_guardian_desc,  "⚜️") { it.flags.siegeGuardianEarned },

        def("tower_first_floor",    "Tower", R.string.achievement_tower_first_floor_name,    R.string.achievement_tower_first_floor_desc,    "🗼") { it.flags.towerBestFloor >= 1 },
        def("tower_floor_10",       "Tower", R.string.achievement_tower_floor_10_name,       R.string.achievement_tower_floor_10_desc,       "🗼") { it.flags.towerBestFloor >= 10 },
        def("tower_floor_50",       "Tower", R.string.achievement_tower_floor_50_name,       R.string.achievement_tower_floor_50_desc,       "🗼") { it.flags.towerBestFloor >= 50 },
        def("tower_floor_100",      "Tower", R.string.achievement_tower_floor_100_name,      R.string.achievement_tower_floor_100_desc,      "🏆") { it.flags.towerBestFloor >= 100 },
        def("tower_floor_250",      "Tower", R.string.achievement_tower_floor_250_name,      R.string.achievement_tower_floor_250_desc,      "👑") { it.flags.towerBestFloor >= 250 },
        def("tower_all_milestones", "Tower", R.string.achievement_tower_all_milestones_name, R.string.achievement_tower_all_milestones_desc, "🌟") { it.flags.towerMilestonesClaimed.size >= 25 },

        def("enchant_first",       "Enchanting", R.string.achievement_enchant_first_name,       R.string.achievement_enchant_first_desc,       "✨") { it.enchantLines.isNotEmpty() },
        def("enchant_perfect",     "Enchanting", R.string.achievement_enchant_perfect_name,     R.string.achievement_enchant_perfect_desc,     "💫") { s ->
            // Either grading, so the label fix never takes the achievement away from an old roll.
            s.enchantLines.any { EnchantQuality.of(it.quality) == EnchantQuality.PERFECT || EnchantQuality.of(it, s.enchantMult) == EnchantQuality.PERFECT }
        },
        def("enchant_full_armor",  "Enchanting", R.string.achievement_enchant_full_armor_name,  R.string.achievement_enchant_full_armor_desc,  "🛡️") { s ->
            ARMOR_SET.all { slot -> s.equipped[slot]?.let { s.flags.enchantments[it].isNullOrEmpty().not() } == true }
        },
        def("enchant_legendary",   "Enchanting", R.string.achievement_enchant_legendary_name,   R.string.achievement_enchant_legendary_desc,   "🌟") { s -> s.enchantLines.any { it.tier == EnchantTier.LEGENDARY.key } },
        def("enchant_second_line", "Enchanting", R.string.achievement_enchant_second_line_name, R.string.achievement_enchant_second_line_desc, "🔱") { s -> s.flags.enchantments.values.any { it.size >= 2 } },
        def("enchant_99",          "Enchanting", R.string.achievement_enchant_99_name,          R.string.achievement_enchant_99_desc,          "📜") { s ->
            (s.levels[Skills.ENCHANTING] ?: 1) >= 99 || (s.prestige[Skills.ENCHANTING] ?: 0) >= 1
        },
        def("trials_first_mark",  TRIALS_GROUP, R.string.achievement_trials_first_mark_name,  R.string.achievement_trials_first_mark_desc,  "🏅") { it.hard.marks.isNotEmpty() },
        def("trials_unbroken",    TRIALS_GROUP, R.string.achievement_trials_unbroken_name,    R.string.achievement_trials_unbroken_desc,    "🏆") { it.hard.marks.size >= HardMode.LADDER.size },
        def("trials_tempered",    TRIALS_GROUP, R.string.achievement_trials_tempered_name,    R.string.achievement_trials_tempered_desc,    "⚒️") { s -> s.hard.tempers.values.any { it >= Tempering.MAX_TIER } },
        def("trials_forged_anew", TRIALS_GROUP, R.string.achievement_trials_forged_anew_name, R.string.achievement_trials_forged_anew_desc, "🔨") { s ->
            s.hard.tempers.values.count { it >= Tempering.MAX_TIER } >= TRIALS_FULL_SET
        },
        def("trials_awakened",    TRIALS_GROUP, R.string.achievement_trials_awakened_name,    R.string.achievement_trials_awakened_desc,    "🌅") { it.hard.awakened.isNotEmpty() },
        def("trials_awakened_godslayer", TRIALS_GROUP, R.string.achievement_trials_awakened_godslayer_name, R.string.achievement_trials_awakened_godslayer_desc, "👑") { s ->
            HardMode.AWAKENED.all { (s.flags.enemyKills[it.awakenedKey] ?: 0) > 0 }
        },
        def("trials_voidbreaker", TRIALS_GROUP, R.string.achievement_trials_voidbreaker_name, R.string.achievement_trials_voidbreaker_desc, "🌌") { s ->
            (s.flags.enemyKills["awakened_void_sovereign"] ?: 0) > 0
        },
        def("trials_set_in_stone", TRIALS_GROUP, R.string.achievement_trials_set_in_stone_name, R.string.achievement_trials_set_in_stone_desc, "💎") { it.hard.sockets.size >= TRIALS_FULL_SET },
    )

    const val TRIALS_GROUP = "Trials"
    /** A full Tempered set: 8 armor slots plus the 4 weapon slots (Signet excluded). */
    const val TRIALS_FULL_SET = 12

    val IDS: Set<String> = ALL.map { it.id }.toSet()

    /** Earned if saved earlier or met by the current state. */
    fun isUnlocked(def: AchievementDefinition, state: AchievementState): Boolean =
        def.id in state.flags.hiddenAchievements || def.isEarned(state)

    /** Ids the current state newly earns (not yet saved). */
    fun newlyEarned(state: AchievementState): Set<String> =
        ALL.filter { it.id !in state.flags.hiddenAchievements && it.isEarned(state) }.mapTo(mutableSetOf()) { it.id }
}
