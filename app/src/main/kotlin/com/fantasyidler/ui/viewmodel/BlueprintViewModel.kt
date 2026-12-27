package com.fantasyidler.ui.viewmodel

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fantasyidler.R
import com.fantasyidler.data.json.FishData
import com.fantasyidler.data.json.OreData
import com.fantasyidler.data.json.TreeData
import com.fantasyidler.data.model.Blueprint
import com.fantasyidler.data.model.ElderContent
import com.fantasyidler.data.model.BlueprintIssue
import com.fantasyidler.data.model.BlueprintRun
import com.fantasyidler.data.model.BlueprintStep
import com.fantasyidler.data.model.Blueprints
import com.fantasyidler.data.model.Player
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.data.model.Skills
import com.fantasyidler.repository.BlueprintPreview
import com.fantasyidler.repository.BlueprintRepository
import com.fantasyidler.repository.BoostRepository
import com.fantasyidler.repository.GameDataRepository
import com.fantasyidler.repository.PlayerRepository
import com.fantasyidler.repository.QueueRunResult
import com.fantasyidler.repository.QueuedSessionStarter
import com.fantasyidler.repository.WorkerQueuedSessionStarter
import com.fantasyidler.util.formatCoins
import com.fantasyidler.util.withAppLocale
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import javax.inject.Inject

/** One pickable activity for a blueprint step: what it makes and the level it needs. */
data class BlueprintActivity(val activityKey: String, val output: String, val levelRequired: Int)

data class BlueprintsUiState(
    val isLoading: Boolean = true,
    /** Null = the player's own runs; 1 or 2 = that worker's. */
    val workerSlot: Int? = null,
    val hasWorker: Boolean = false,
    val coins: Long = 0L,
    val onElderIsle: Boolean = false,
    val blueprints: List<Blueprint> = emptyList(),
    val levels: Map<String, Int> = emptyMap(),
    val activeRun: BlueprintRun? = null,
    /** Runs that are done and wait for a collect (from Home). */
    val finishedRunNames: List<String> = emptyList(),
    val snackbarMessage: String? = null,
    internal val player: Player? = null,
)

@HiltViewModel
class BlueprintViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    savedStateHandle: SavedStateHandle,
    private val playerRepo: PlayerRepository,
    private val blueprintRepo: BlueprintRepository,
    private val gameData: GameDataRepository,
    private val boostRepo: BoostRepository,
    private val queuedStarter: QueuedSessionStarter,
    private val workerStarter: WorkerQueuedSessionStarter,
    private val json: Json,
) : ViewModel() {

    private val workerSlot: Int? = savedStateHandle.get<Int>("slot")?.takeIf { it in 1..2 }
    private val owner = workerSlot?.let { Blueprints.workerRunKey(it) } ?: Blueprints.PLAYER_RUN
    private val _extra = MutableStateFlow(BlueprintsUiState(workerSlot = workerSlot))

    val uiState: StateFlow<BlueprintsUiState> = combine(playerRepo.playerFlow, _extra) { player, extra ->
        if (player == null) return@combine extra
        val flags: PlayerFlags = try { json.decodeFromString(player.flags) } catch (_: Exception) { PlayerFlags() }
        val state = blueprintRepo.state(player)
        val isElder = workerSlot == null && flags.onElderIsle
        extra.copy(
            isLoading        = false,
            hasWorker        = workerSlot == null || (if (workerSlot == 2) flags.hiredWorker2 else flags.hiredWorker) != null,
            coins            = player.coins,
            onElderIsle      = isElder,
            blueprints       = state.blueprints,
            levels           = if (isElder) flags.elderSkillLevels else json.decodeFromString(player.skillLevels),
            activeRun        = state.activeRun(owner),
            finishedRunNames = state.runs.values.filter { it.owner == owner && it.status == BlueprintRun.STATUS_FINISHED }.map { it.name },
            player           = player,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BlueprintsUiState(workerSlot = workerSlot))

    private val hiddenRecipeKeys: Set<String> by lazy { boostRepo.gatedRecipeKeys }

    /** Activities [skill] can contribute, lowest level first; prestige-locked recipes stay hidden until unlocked. */
    fun activities(skill: String): List<BlueprintActivity> {
        val player = uiState.value.player
        val unlocked = player?.let {
            val flags: PlayerFlags = try { json.decodeFromString(it.flags) } catch (_: Exception) { PlayerFlags() }
            boostRepo.unlockedRecipeKeys(flags)
        } ?: emptySet()
        val keys: Collection<String> = when (skill) {
            Skills.MINING       -> gameData.ores.keys
            Skills.WOODCUTTING  -> gameData.trees.keys
            Skills.FISHING      -> gameData.fish.keys
            Skills.SMITHING     -> gameData.smithingRecipes.keys
            Skills.COOKING      -> gameData.cookingRecipes.keys
            Skills.FLETCHING    -> gameData.fletchingRecipes.keys
            Skills.CRAFTING     -> gameData.craftingRecipes.keys
            Skills.HERBLORE     -> gameData.herbloreRecipes.keys
            Skills.CONSTRUCTION -> gameData.constructionRecipes.keys
            Skills.ENCHANTING   -> gameData.enchantingRecipes.keys
            Skills.FIREMAKING   -> gameData.logs.keys
            Skills.RUNECRAFTING -> gameData.runes.keys
            else                -> emptyList()
        }
        val levels = uiState.value.levels
        return keys
            .filter { it !in hiddenRecipeKeys || it in unlocked }
            .filter { blueprintRepo.isIsleStep(BlueprintStep(skill, it)) == uiState.value.onElderIsle }
            .mapNotNull { key ->
                blueprintRepo.specFor(BlueprintStep(skill, key), levels)?.let { BlueprintActivity(key, it.output, it.levelRequired) }
            }
            .sortedBy { it.levelRequired }
    }

    private fun <T> Map<String, T>.here(isle: Set<String>): Map<String, T> =
        filterKeys { (it in isle) == uiState.value.onElderIsle }

    /** Gathering spots for the picker, on this side of the sea only (blueprints never mix the two). */
    fun ores(): Map<String, OreData> = gameData.ores.here(ElderContent.ORES)
    fun trees(): Map<String, TreeData> = gameData.trees.here(ElderContent.TREES)
    fun fish(): Map<String, FishData> = gameData.fish.here(ElderContent.FISH)

    fun outputOf(step: BlueprintStep): String? = blueprintRepo.specFor(step, uiState.value.levels)?.output

    fun issues(draft: Blueprint): List<BlueprintIssue> = blueprintRepo.validate(draft, uiState.value.levels)

    fun preview(blueprint: Blueprint, target: Int, useStock: Boolean): BlueprintPreview? =
        uiState.value.player?.let { blueprintRepo.preview(it, blueprint, target, useStock, workerSlot) }

    fun isIsleStep(step: BlueprintStep): Boolean = blueprintRepo.isIsleStep(step)

    fun newDraft(): Blueprint = Blueprint(
        id   = blueprintRepo.newId(),
        name = context.withAppLocale().getString(R.string.blueprint_name_default, uiState.value.blueprints.size + 1),
    )

    fun shareCode(blueprint: Blueprint): String = blueprintRepo.shareCode(blueprint)

    /** An unsaved blueprint from a pasted share code, or null (with a message) if it isn't one. */
    fun importCode(code: String): Blueprint? =
        blueprintRepo.fromShareCode(code).also {
            if (it == null) snackbar(context.withAppLocale().getString(R.string.blueprint_import_invalid))
        }

    /** An unsaved duplicate of [blueprint], saved as a new one (and paid for) like any other. */
    fun copyOf(blueprint: Blueprint): Blueprint = blueprint.copy(
        id   = blueprintRepo.newId(),
        name = context.withAppLocale().getString(R.string.blueprint_copy_name, blueprint.name).take(Blueprints.MAX_NAME_LENGTH),
    )

    fun notifyShared() = snackbar(context.withAppLocale().getString(R.string.blueprint_share_copied))

    fun isSaved(id: String): Boolean = uiState.value.blueprints.any { it.id == id }

    /** Saves [draft]; calls [onSaved] when it went through. */
    fun save(draft: Blueprint, onSaved: () -> Unit) {
        viewModelScope.launch {
            if (blueprintRepo.save(draft.copy(name = draft.name.trim().ifEmpty { newDraft().name }))) {
                snackbar(context.withAppLocale().getString(R.string.blueprint_saved))
                onSaved()
            } else {
                snackbar(context.withAppLocale().getString(R.string.blueprint_not_enough_coins, Blueprints.CREATE_COST.formatCoins()))
            }
        }
    }

    fun delete(id: String) {
        viewModelScope.launch { blueprintRepo.delete(id) }
    }

    /** Pays for and queues a run; calls [onQueued] when it went through. */
    fun run(blueprint: Blueprint, target: Int, useStock: Boolean, onQueued: () -> Unit) {
        viewModelScope.launch {
            val res = context.withAppLocale()
            when (blueprintRepo.queueRun(blueprint, target, useStock, workerSlot)) {
                QueueRunResult.QUEUED -> {
                    startQueue()
                    snackbar(res.getString(R.string.blueprint_run_queued))
                    onQueued()
                }
                QueueRunResult.NO_COINS    -> snackbar(res.getString(R.string.blueprint_not_enough_coins, Blueprints.RUN_COST.formatCoins()))
                QueueRunResult.QUEUE_FULL  -> snackbar(res.getString(R.string.snackbar_queue_full))
                QueueRunResult.WRONG_PLACE -> snackbar(res.getString(R.string.blueprint_run_wrong_place))
                QueueRunResult.INVALID     -> snackbar(res.getString(R.string.blueprint_issue_fix_first))
            }
        }
    }

    fun resume(runId: String) {
        viewModelScope.launch {
            blueprintRepo.resume(runId)
            startQueue()
        }
    }

    fun cancel(runId: String) {
        viewModelScope.launch {
            blueprintRepo.cancel(runId)
            startQueue()
        }
    }

    private suspend fun startQueue() {
        if (workerSlot == null) queuedStarter.startNextQueued() else workerStarter.startNextQueued(workerSlot)
    }

    private fun snackbar(message: String) = _extra.update { it.copy(snackbarMessage = message) }

    fun snackbarConsumed() = _extra.update { it.copy(snackbarMessage = null) }
}
