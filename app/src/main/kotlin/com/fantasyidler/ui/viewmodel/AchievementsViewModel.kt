package com.fantasyidler.ui.viewmodel

import com.fantasyidler.data.model.EquipSlot
import com.fantasyidler.data.model.EnchantTier
import com.fantasyidler.data.model.EnchantQuality
import com.fantasyidler.util.withAppLocale

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fantasyidler.R
import com.fantasyidler.data.json.PrestigeNodeData
import com.fantasyidler.data.model.OwnedPet
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.data.model.Skills
import com.fantasyidler.repository.BoostRepository
import com.fantasyidler.repository.GameDataRepository
import com.fantasyidler.repository.PlayerRepository
import com.fantasyidler.repository.QuestRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import com.fantasyidler.simulator.PrestigeBoosts
import kotlinx.serialization.json.Json
import javax.inject.Inject

data class Achievement(
    val id: String,
    val name: String,
    val description: String,
    val emoji: String,
    val isUnlocked: Boolean,
)

data class AchievementsUiState(
    val isLoading: Boolean = true,
    val byGroup: Map<String, List<Achievement>> = emptyMap(),
    val unlockedCount: Int = 0,
    val totalCount: Int = 0,
    /** Hidden achievements: shown in their own group, never part of the counts above. */
    val hidden: List<Achievement> = emptyList(),
)

@HiltViewModel
class AchievementsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playerRepo: PlayerRepository,
    private val questRepo: QuestRepository,
    private val gameData: GameDataRepository,
    private val json: Json,
    private val boostRepo: BoostRepository,
) : ViewModel() {

    val uiState: StateFlow<AchievementsUiState> = combine(
        playerRepo.playerFlow,
        questRepo.observeProgress(),
    ) { player, questProgress ->
        if (player == null) return@combine AchievementsUiState()

        val levels: Map<String, Int> = json.decodeFromString(player.skillLevels)
        val pets: List<OwnedPet> = try {
            json.decodeFromString(player.pets)
        } catch (_: Exception) { emptyList() }
        val flags: PlayerFlags = try { json.decodeFromString(player.flags) } catch (_: Exception) { PlayerFlags() }
        val completedQuests = questProgress.count { it.completed && gameData.quests.keys.contains(it.questId)  }
        val totalLevel  = totalLevelFrom(levels)
        val combatLevel = combatLevelFrom(levels)
        val prestigeMap = flags.skillPrestige

        val groups = linkedMapOf<String, List<Achievement>>()

        groups["Levelling"] = listOf(
            ach("total_50",   R.string.achievement_total_50_name,   R.string.achievement_total_50_desc,   "⚔️",  totalLevel >= 50),
            ach("total_100",  R.string.achievement_total_100_name,  R.string.achievement_total_100_desc,  "🗺️",  totalLevel >= 100),
            ach("total_250",  R.string.achievement_total_250_name,  R.string.achievement_total_250_desc,  "📈",  totalLevel >= 250),
            ach("total_500",  R.string.achievement_total_500_name,  R.string.achievement_total_500_desc,  "🏅",  totalLevel >= 500),
            ach("total_750",  R.string.achievement_total_750_name,  R.string.achievement_total_750_desc,  "🥇",  totalLevel >= 750),
            ach("total_1000", R.string.achievement_total_1000_name, R.string.achievement_total_1000_desc, "🌟",  totalLevel >= 1000),
            ach("total_1500", R.string.achievement_total_1500_name, R.string.achievement_total_1500_desc, "👑",  totalLevel >= 1500),
            ach("skill_99",   R.string.achievement_skill_99_name,   R.string.achievement_skill_99_desc,   "💯",  levels.values.any { it >= 99 } || prestigeMap.values.any { it >= 1 }),
            ach("all_99",     R.string.achievement_all_99_name,     R.string.achievement_all_99_desc,     "🏆",  Skills.ALL.all { (levels[it] ?: 1) >= 99 }),
        )

        groups["Combat"] = listOf(
            ach("combat_10", R.string.achievement_combat_10_name, R.string.achievement_combat_10_desc, "🗡️", combatLevel >= 10),
            ach("combat_30", R.string.achievement_combat_30_name, R.string.achievement_combat_30_desc, "⚔️", combatLevel >= 30),
            ach("combat_50", R.string.achievement_combat_50_name, R.string.achievement_combat_50_desc, "🛡️", combatLevel >= 50),
            ach("combat_75",  R.string.achievement_combat_75_name,  R.string.achievement_combat_75_desc,  "💀", combatLevel >= 75),
            ach("combat_99",  R.string.achievement_combat_99_name,  R.string.achievement_combat_99_desc,  "👹", combatLevel >= 99),
            ach("combat_113", R.string.achievement_combat_113_name, R.string.achievement_combat_113_desc, "🏆", combatLevel >= 113),
        )

        groups["Quests"] = listOf(
            ach("quest_1",   R.string.achievement_quest_1_name,   R.string.achievement_quest_1_desc,   "📜",  completedQuests >= 1),
            ach("quest_5",   R.string.achievement_quest_5_name,   R.string.achievement_quest_5_desc,   "📜",  completedQuests >= 5),
            ach("quest_25",  R.string.achievement_quest_25_name,  R.string.achievement_quest_25_desc,  "📚",  completedQuests >= 25),
            ach("quest_50",  R.string.achievement_quest_50_name,  R.string.achievement_quest_50_desc,  "🏅",  completedQuests >= 50),
            ach("quest_all", R.string.achievement_quest_all_name, R.string.achievement_quest_all_desc, "🏆",  completedQuests >= gameData.quests.size),
        )

        groups["Collection"] = listOf(
            ach("pet_first", R.string.achievement_pet_first_name, R.string.achievement_pet_first_desc, "🐾", pets.isNotEmpty()),
            ach("pet_all",   R.string.achievement_pet_all_name,   R.string.achievement_pet_all_desc,   "🦁", pets.size >= gameData.pets.size),
        )

        val race = PrestigeBoosts.playerRace(flags)
        fun raceNodes(nodes: List<PrestigeNodeData>) =
            nodes.filter { PrestigeBoosts.isNodeAvailableToRace(it, race) }
        fun allOwned(skill: String, nodes: List<PrestigeNodeData>): Boolean {
            val owned = flags.prestigeNodes[skill].orEmpty().toSet()
            return nodes.isNotEmpty() && nodes.all { it.id in owned }
        }
        val anyNodeOwned    = flags.prestigeNodes.values.any { it.isNotEmpty() }
        val anyPathComplete = gameData.prestigeTrees.any { (skill, tree) ->
            tree.paths.filterNot { it.auto }.any { allOwned(skill, raceNodes(it.nodes)) }
        }
        val anyTreeMaxed    = gameData.prestigeTrees.any { (skill, tree) ->
            val autoDone = tree.paths.filter { it.auto }
                .all { (flags.skillPrestige[skill] ?: 0) >= it.nodes.size }
            autoDone && allOwned(skill, raceNodes(tree.paths.filterNot { it.auto }.flatMap { it.nodes }))
        }

        groups["Prestige"] = listOf(
            ach("prestige_first",         R.string.achievement_prestige_first_name,         R.string.achievement_prestige_first_desc,         "⭐", prestigeMap.values.any { it >= 1 }),
            ach("prestige_node_first",    R.string.achievement_prestige_node_first_name,    R.string.achievement_prestige_node_first_desc,    "🌱", anyNodeOwned),
            ach("prestige_path_complete", R.string.achievement_prestige_path_complete_name, R.string.achievement_prestige_path_complete_desc, "🏁", anyPathComplete),
            ach("prestige_all_1",         R.string.achievement_prestige_all_1_name,         R.string.achievement_prestige_all_1_desc,         "⭐⭐", Skills.ALL.all { (prestigeMap[it] ?: 0) >= 1 }),
            ach("prestige_tree_one",      R.string.achievement_prestige_tree_one_name,      R.string.achievement_prestige_tree_one_desc,      "🌟", anyTreeMaxed),
            ach("prestige_all_3",         R.string.achievement_prestige_all_3_name,         R.string.achievement_prestige_all_3_desc,         "👑", Skills.ALL.all { (prestigeMap[it] ?: 0) >= 3 }),
        )

        val townTiers = flags.townBuildingTiers
        // The siege defenses are optional, so the town's own buildings are what count here.
        val allBuildingKeys = gameData.townBuildings.filterValues { !it.isDefense }.keys
        groups["Town"] = listOf(
            ach("town_first_upgrade", R.string.achievement_town_first_upgrade_name, R.string.achievement_town_first_upgrade_desc, "🏗️",
                allBuildingKeys.any { (townTiers[it] ?: 0) >= 1 }),
            ach("town_all_tier1", R.string.achievement_town_all_tier1_name, R.string.achievement_town_all_tier1_desc, "🏘️",
                allBuildingKeys.all { (townTiers[it] ?: 0) >= 1 }),
            ach("town_one_maxed", R.string.achievement_town_one_maxed_name, R.string.achievement_town_one_maxed_desc, "🏰",
                allBuildingKeys.any { (townTiers[it] ?: 0) >= (gameData.townBuildings[it]?.tiers?.size ?: 0) }),
            ach("town_all_maxed", R.string.achievement_town_all_maxed_name, R.string.achievement_town_all_maxed_desc, "👑",
                allBuildingKeys.all { (townTiers[it] ?: 0) >= (gameData.townBuildings[it]?.tiers?.size ?: 0) }),
        )

        val petLevels = pets.map { com.fantasyidler.simulator.PetBattle.level(it.xp) }
        groups["Arena"] = listOf(
            ach("arena_first_win",  R.string.achievement_arena_first_win_name,  R.string.achievement_arena_first_win_desc,  "🏟️", flags.petArenaWins >= 1),
            ach("arena_evolution",  R.string.achievement_arena_evolution_name,  R.string.achievement_arena_evolution_desc,  "✨", petLevels.any { it >= com.fantasyidler.simulator.PetBattle.STAGE_2_LEVEL }),
            ach("arena_pet_99",     R.string.achievement_arena_pet_99_name,     R.string.achievement_arena_pet_99_desc,     "💞", petLevels.any { it >= com.fantasyidler.simulator.PetBattle.MAX_LEVEL }),
            ach("arena_all_badges", R.string.achievement_arena_all_badges_name, R.string.achievement_arena_all_badges_desc, "🏅",
                gameData.petArena.trainers.isNotEmpty() && gameData.petArena.trainers.all { it.id in flags.petBadges }),
            ach("arena_ultimate",   R.string.achievement_arena_ultimate_name,   R.string.achievement_arena_ultimate_desc,   "🐲", flags.petUltimateWins > 0),
            ach("arena_ascend",     R.string.achievement_arena_ascend_name,     R.string.achievement_arena_ascend_desc,     "⭐", pets.any { it.ascension > 0 }),
            ach("arena_ascend_max", R.string.achievement_arena_ascend_max_name, R.string.achievement_arena_ascend_max_desc, "🌟",
                pets.any { p -> gameData.pets[p.id]?.let { com.fantasyidler.simulator.PetBattle.maxAscension(it) }?.let { max -> max > 0 && p.ascension >= max } == true }),
        )

        groups["Sieges"] = listOf(
            ach("siege_first",    R.string.achievement_siege_first_name,    R.string.achievement_siege_first_desc,    "🏰", flags.siegeWins >= 1),
            ach("siege_steady",   R.string.achievement_siege_steady_name,   R.string.achievement_siege_steady_desc,   "🧱", flags.siegeSteadyHolds >= 1),
            ach("siege_warlord",  R.string.achievement_siege_warlord_name,  R.string.achievement_siege_warlord_desc,  "⚔️", flags.siegeWarlordsSlain >= 1),
            ach("siege_threat_25", R.string.achievement_siege_threat_25_name, R.string.achievement_siege_threat_25_desc, "🛡️", flags.siegeBestThreat >= 25),
            ach("siege_threat_50", R.string.achievement_siege_threat_50_name, R.string.achievement_siege_threat_50_desc, "👑", flags.siegeBestThreat >= 50),
            ach("siege_guardian", R.string.achievement_siege_guardian_name, R.string.achievement_siege_guardian_desc, "⚜️", flags.siegeGuardianEarned),
        )

        groups["Tower"] = listOf(
            ach("tower_first_floor",      R.string.achievement_tower_first_floor_name,      R.string.achievement_tower_first_floor_desc,      "🗼", flags.towerBestFloor >= 1),
            ach("tower_floor_10",         R.string.achievement_tower_floor_10_name,         R.string.achievement_tower_floor_10_desc,         "🗼", flags.towerBestFloor >= 10),
            ach("tower_floor_50",         R.string.achievement_tower_floor_50_name,         R.string.achievement_tower_floor_50_desc,         "🗼", flags.towerBestFloor >= 50),
            ach("tower_floor_100",        R.string.achievement_tower_floor_100_name,        R.string.achievement_tower_floor_100_desc,        "🏆", flags.towerBestFloor >= 100),
            ach("tower_floor_250",        R.string.achievement_tower_floor_250_name,        R.string.achievement_tower_floor_250_desc,        "👑", flags.towerBestFloor >= 250),
            ach("tower_all_milestones",   R.string.achievement_tower_all_milestones_name,   R.string.achievement_tower_all_milestones_desc,   "🌟", flags.towerMilestonesClaimed.size >= 25),
        )

        // Enchants can't be removed, so what's held now is a lasting record.
        val enchantLines = flags.enchantments.values.flatten()
        val enchantMult = boostRepo.enchantStrengthMult(flags)
        val worn: Map<String, String?> = try { json.decodeFromString(player.equipped) } catch (_: Exception) { emptyMap() }
        val armorSet = listOf(EquipSlot.HEAD, EquipSlot.BODY, EquipSlot.LEGS, EquipSlot.BOOTS)
        groups["Enchanting"] = listOf(
            ach("enchant_first",       R.string.achievement_enchant_first_name,       R.string.achievement_enchant_first_desc,       "✨", enchantLines.isNotEmpty()),
            ach("enchant_perfect",     R.string.achievement_enchant_perfect_name,     R.string.achievement_enchant_perfect_desc,     "💫", enchantLines.any {
                // Either grading, so the label fix never takes the achievement away from an old roll.
                EnchantQuality.of(it.quality) == EnchantQuality.PERFECT || EnchantQuality.of(it, enchantMult) == EnchantQuality.PERFECT
            }),
            ach("enchant_full_armor",  R.string.achievement_enchant_full_armor_name,  R.string.achievement_enchant_full_armor_desc,  "🛡️", armorSet.all { slot -> worn[slot]?.let { flags.enchantments[it].isNullOrEmpty().not() } == true }),
            ach("enchant_legendary",   R.string.achievement_enchant_legendary_name,   R.string.achievement_enchant_legendary_desc,   "🌟", enchantLines.any { it.tier == EnchantTier.LEGENDARY.key }),
            ach("enchant_second_line", R.string.achievement_enchant_second_line_name, R.string.achievement_enchant_second_line_desc, "🔱", flags.enchantments.values.any { it.size >= 2 }),
            ach("enchant_99",          R.string.achievement_enchant_99_name,          R.string.achievement_enchant_99_desc,          "📜", (levels[Skills.ENCHANTING] ?: 1) >= 99 || (prestigeMap[Skills.ENCHANTING] ?: 0) >= 1),
        )

        val hidden = HiddenAchievementCatalog.ALL.map { def ->
            ach(def.id, def.nameRes, def.descRes, def.emoji, def.id in flags.hiddenAchievements)
        }

        val all = groups.values.flatten()
        AchievementsUiState(
            isLoading     = false,
            byGroup       = groups,
            unlockedCount = all.count { it.isUnlocked },
            totalCount    = all.size,
            hidden        = hidden,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AchievementsUiState())

    private fun ach(id: String, nameRes: Int, descRes: Int, emoji: String, unlocked: Boolean) =
        Achievement(id = id, name = context.withAppLocale().getString(nameRes), description = context.withAppLocale().getString(descRes), emoji = emoji, isUnlocked = unlocked)
}
