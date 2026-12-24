package com.fantasyidler.ui.viewmodel

import com.fantasyidler.util.withAppLocale

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fantasyidler.R
import com.fantasyidler.data.model.OwnedPet
import com.fantasyidler.data.model.PlayerFlags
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
        val worn: Map<String, String?> = try { json.decodeFromString(player.equipped) } catch (_: Exception) { emptyMap() }
        val state = AchievementState(
            levels          = levels,
            pets            = pets,
            flags           = flags,
            equipped        = worn,
            completedQuests = questProgress.count { it.completed && gameData.quests.keys.contains(it.questId) },
            enchantMult     = boostRepo.enchantStrengthMult(flags),
            gameData        = gameData,
            hard            = com.fantasyidler.data.model.FeatureState.read(json, player.featureState,
                com.fantasyidler.data.model.FeatureKeys.HARD_MODE, com.fantasyidler.data.model.HardModeState.serializer(), com.fantasyidler.data.model.HardModeState()),
        )

        val groups = linkedMapOf<String, List<Achievement>>()
        AchievementRules.ALL.groupBy { it.group }.forEach { (group, defs) ->
            groups[group] = defs.map { ach(it.id, it.nameRes, it.descRes, it.emoji, AchievementRules.isUnlocked(it, state)) }
        }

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
