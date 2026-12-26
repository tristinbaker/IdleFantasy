package com.fantasyidler.ui.viewmodel

import com.fantasyidler.simulator.PetBattle
import com.fantasyidler.util.withAppLocale

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fantasyidler.data.json.AgilityCourseData
import com.fantasyidler.data.json.BoneData
import com.fantasyidler.data.json.FishData
import com.fantasyidler.data.json.LogData
import com.fantasyidler.data.json.OreData
import com.fantasyidler.data.json.RuneData
import com.fantasyidler.data.json.ThievingNpcData
import com.fantasyidler.data.json.TreeData
import com.fantasyidler.data.model.EquipSlot
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.data.model.QueuedAction
import com.fantasyidler.data.model.SessionFrame
import com.fantasyidler.data.model.SkillSession
import com.fantasyidler.data.model.Skills
import com.fantasyidler.repository.BoostRepository
import com.fantasyidler.repository.ChurchRepository
import com.fantasyidler.repository.blessingPrayerCapeMult
import com.fantasyidler.repository.FarmingRepository
import com.fantasyidler.repository.GameDataRepository
import com.fantasyidler.repository.GuildRepository
import com.fantasyidler.repository.PlayerRepository
import com.fantasyidler.repository.predictionXpMult
import com.fantasyidler.repository.isleXpMult
import com.fantasyidler.repository.DailyQuestRepository
import com.fantasyidler.repository.QuestRepository
import com.fantasyidler.repository.WeeklyQuestRepository
import com.fantasyidler.repository.QueuedSessionStarter
import com.fantasyidler.repository.SeasonalEventRepository
import com.fantasyidler.repository.SessionRepository
import com.fantasyidler.repository.TownRepository
import com.fantasyidler.simulator.PrestigeBoosts
import com.fantasyidler.simulator.SkillSimulator
import com.fantasyidler.simulator.ThievingSimulator
import com.fantasyidler.simulator.XpTable
import com.fantasyidler.simulator.RuneYield
import com.fantasyidler.util.toolEfficiency
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import kotlin.math.roundToInt
import kotlin.random.Random
import javax.inject.Inject
import android.content.Context
import com.fantasyidler.R
import com.fantasyidler.data.model.OwnedPet
import com.fantasyidler.data.model.QuestProgress
import com.fantasyidler.util.GameStrings
import dagger.hilt.android.qualifiers.ApplicationContext

// ---------------------------------------------------------------------------
// UI State
// ---------------------------------------------------------------------------



data class SkillsUiState(
    val skillLevels: Map<String, Int> = emptyMap(),
    val skillXp: Map<String, Long> = emptyMap(),
    val activeSession: SkillSession? = null,
    val isLoading: Boolean = true,
    /** Non-null while the activity selection bottom sheet is open. */
    val sheetSkill: SheetState? = null,
    /** Non-null while a "start session" is in progress (shows loading). */
    val startingSession: Boolean = false,
    /** One-shot event message to display as a snackbar. Consumed by the UI. */
    val snackbarMessage: String? = null,
    /** Non-null when a new pet was found; drives the pet-found dialog. Consumed by the UI. */
    val petFoundName: String? = null,
    val anySessionActive: Boolean = false,
    val queueSize: Int = 0,
    val maxQueueSize: Int = 3,
    val miningEfficiency: Float = 1.0f,
    val woodcuttingEfficiency: Float = 1.0f,
    val fishingEfficiency: Float = 1.0f,
    val farmingEfficiency: Float = 1.0f,
    val firemakingEfficiency: Float = 1.0f,
    val smithingEfficiency: Float = 1.0f,
    val agilityEfficiency: Float = 1.0f,
    val thievingEfficiency: Float = 1.0f,
    val cookingEfficiency: Float = 1.0f,
    val cropsReadyCount: Int = 0,
    val xpBonusMult: Float = 1.0f,
    /** Full per-skill XP multiplier (2x boosts, blessing, prestige xp_pct) for sheet previews. 1.0 on isle/ironman. */
    val xpMultBySkill: Map<String, Double> = emptyMap(),
    /** Active Church XP blessing percent for skill rows — 0 if none/ironman/isle. */
    val blessingXpPct: Int = 0,
    val petBoosts: Map<String, Int> = emptyMap(),
    val sessionDurationMs: Long = 0L,
    /** Actual per-log burn duration, tinderbox tier bonus applied. Keyed by log key. */
    val firemakingPerLogMs: Map<String, Long> = emptyMap(),
    /** Lockpick efficiency per thieving NPC, including the tool-tier bonus over that NPC. */
    val thievingNpcEfficiency: Map<String, Float> = emptyMap(),
    val skillPrestige: Map<String, Int> = emptyMap(),
    /** Skills at 99+ where another prestige still earns points or an XP tier. */
    val prestigeReadySkills: Set<String> = emptySet(),
    val prestigeMaxedSkills: Set<String> = emptySet(),
    val ironman: Boolean = false,
    val showPrestigeNotifications: Boolean = true,
    val inventory: Map<String, Int> = emptyMap(),
    val petBoostBySkill: Map<String, Int> = emptyMap(),
    /** Prestige flat thieving success-chance bonus for sheet previews. 0 on isle. */
    val thievingSuccessBonus: Double = 0.0,
    val activeQuests: Map<String, List<QuestIndicator>> = emptyMap(),
    /** Timed (daily/weekly/guild daily) quest indicators per skill, for the overview rows. */
    val timedQuestsBySkill: Map<String, List<QuestIndicator>> = emptyMap(),
    val queuedActivities: QueuedActivities = QueuedActivities(),
    val showSessionEndTime: Boolean = true,
    val showQuestDots: Boolean = true,
    /** Guild dailies plus daily/weekly quests for each sheet skill, keyed by skill (guild keys match skill keys). */
    val sheetQuests: Map<String, List<SheetQuestSummary>> = emptyMap(),
    val seasonalEventEmoji: String? = null,
    /** True when the player is currently on Elder Isle. Signals to the UI to swap to the
     *  elder skill pool, hide prestige / quest indicators, and hide the expeditions tab. */
    val onElderIsle: Boolean = false,
)

enum class SheetQuestSource { GUILD, DAILY, WEEKLY, SEASONAL }

data class SheetQuestSummary(
    val questId: String,
    val questName: String,
    /** Guild key for guild dailies; the quest's skill for daily/weekly quests. */
    val guild: String,
    val type: String,
    val target: String,
    val progress: Int,
    val amount: Int,
    val claimed: Boolean,
    val source: SheetQuestSource,
    /** Raw English description, used as the fallback when no localized objective exists. */
    val description: String = "",
    /** Guild dailies only: true once the guild's rank is capped, so dailies no longer advance tier progression. */
    val guildMaxed: Boolean = false,
    /** False when the player's skill level no longer meets the target activity's requirement (e.g. after prestige). */
    val meetsLevel: Boolean = true,
)

sealed class SheetState {
    data class Mining(val ores: Map<String, OreData>) : SheetState()
    data class Woodcutting(val trees: Map<String, TreeData>) : SheetState()
    data class Fishing(val fish: Map<String, FishData>) : SheetState()
    data class Agility(val courses: Map<String, AgilityCourseData>) : SheetState()
    /** availableLogs = logs the player currently has in inventory */
    data class Firemaking(val availableLogs: Map<String, LogData>, val questFills: Map<String, List<QuestFillSuggestion>> = emptyMap()) : SheetState()
    data class Runecrafting(
        val availableRunes: Map<String, RuneData>,
        val essenceQty: Int,
        val questFills: Map<String, List<QuestFillSuggestion>> = emptyMap(),
    ) : SheetState()
    /** Bones the player currently has in inventory, with their counts. */
    data class Prayer(
        val availableBones: Map<String, BoneData>,
        val inventory: Map<String, Int>,
        val questFills: List<QuestFillSuggestion> = emptyList(),
    ) : SheetState()
    /** Opens the inline craft sheet for one of the instant-craft skills. */
    data class Crafting(val skillName: String) : SheetState()
    /** NPCs available to pickpocket, filtered to player's thieving level. */
    data class Thieving(val npcs: Map<String, ThievingNpcData>) : SheetState()
    data object Mercantile : SheetState()
    data object Farming : SheetState()
    data object ComingSoon : SheetState()
}

// ---------------------------------------------------------------------------
// ViewModel
// ---------------------------------------------------------------------------

@HiltViewModel
class SkillsViewModel @Inject constructor(
    private val boostRepo: BoostRepository,
    @ApplicationContext private val context: Context,
    private val playerRepo: PlayerRepository,
    private val sessionRepo: SessionRepository,
    private val gameData: GameDataRepository,
    private val questRepo: QuestRepository,
    private val guildRepo: GuildRepository,
    private val farmingRepo: FarmingRepository,
    private val queuedSessionStarter: QueuedSessionStarter,
    private val blueprintRepo: com.fantasyidler.repository.BlueprintRepository,
    private val dailyQuestRepo: DailyQuestRepository,
    private val weeklyQuestRepo: WeeklyQuestRepository,
    private val seasonalEventRepo: SeasonalEventRepository,
    private val townRepo: TownRepository,
    private val json: Json,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SkillsUiState())

    val uiState: StateFlow<SkillsUiState> = combine(
        playerRepo.playerFlow,
        sessionRepo.activeSessionFlow,
        _uiState,
        farmingRepo.observePatches(),
        questRepo.observeProgress(),
    ) { player, session, extra, patches, questProgress ->
        val nonCombatSession = session?.takeIf { it.skillName != "combat" }
        val now = System.currentTimeMillis()
        val cropsReady = patches.count { it.remainingMs(gameData.crops, now) <= 0 }
        if (player == null) {
            extra.copy(isLoading = true, activeSession = nonCombatSession, anySessionActive = session != null, cropsReadyCount = cropsReady)
        } else {
            val mainlandLevels: Map<String, Int>  = json.decodeFromString(player.skillLevels)
            val mainlandXp:     Map<String, Long> = json.decodeFromString(player.skillXp)
            val equipped: Map<String, String?> = json.decodeFromString(player.equipped)
            val inv:      Map<String, Int>     = json.decodeFromString(player.inventory)
            val flags = try { json.decodeFromString<PlayerFlags>(player.flags) } catch (_: Exception) { PlayerFlags() }
            // On isle: swap the skill pool the whole tab reads from. Elder skills default
            // to level 1 / 0 XP when absent from the elder map.
            val levels: Map<String, Int> = if (flags.onElderIsle) {
                // Build a fresh map from mainland keys but sourced from the elder pool so
                // downstream lookups by ANY skill key (including combat skills that don't
                // appear in ElderSkills.ALL) still resolve to the elder value, defaulting to 1.
                buildMap {
                    for ((k, _) in mainlandLevels) put(k, flags.elderSkillLevels[k] ?: 1)
                }
            } else mainlandLevels
            val xp: Map<String, Long> = if (flags.onElderIsle) {
                buildMap {
                    for ((k, _) in mainlandXp) put(k, flags.elderSkillXp[k] ?: 0L)
                }
            } else mainlandXp
            val activeQuests = if (flags.onElderIsle) emptyMap() else computeActiveQuests(questProgress, flags, inv)
            val activeEvent = seasonalEventRepo.activeEvent()
            val seasonalEmoji = if (flags.showSeasonalEvents && activeEvent != null && "bounty" in activeEvent.pillars) activeEvent.iconEmoji else null
            val capeMult = blessingPrayerCapeMult(flags, equipped, inv.keys, gameData)
            extra.copy(
                isLoading             = false,
                skillLevels           = levels,
                skillXp               = xp,
                activeSession         = nonCombatSession,
                anySessionActive      = session != null,
                queueSize             = flags.sessionQueue.size,
                maxQueueSize          = playerRepo.maxQueueSize(flags),
                miningEfficiency      = if (flags.onElderIsle) 1.0f else gameData.toolEfficiency(equipped[EquipSlot.PICKAXE],     EquipSlot.PICKAXE,     0, skillLevels = levels, heirloomXp = flags.heirloomXp) * boostRepo.toolEffMultiplier(Skills.MINING, flags, levels[Skills.MINING] ?: 1),
                woodcuttingEfficiency = if (flags.onElderIsle) 1.0f else gameData.toolEfficiency(equipped[EquipSlot.AXE],         EquipSlot.AXE,         0, skillLevels = levels, heirloomXp = flags.heirloomXp) * boostRepo.toolEffMultiplier(Skills.WOODCUTTING, flags, levels[Skills.WOODCUTTING] ?: 1),
                fishingEfficiency     = if (flags.onElderIsle) 1.0f else gameData.toolEfficiency(equipped[EquipSlot.FISHING_ROD], EquipSlot.FISHING_ROD, 0, skillLevels = levels, heirloomXp = flags.heirloomXp) * boostRepo.toolEffMultiplier(Skills.FISHING, flags, levels[Skills.FISHING] ?: 1),
                farmingEfficiency     = if (flags.onElderIsle) 1.0f else gameData.toolEfficiency(equipped[EquipSlot.HOE],         EquipSlot.HOE,         0, skillLevels = levels, heirloomXp = flags.heirloomXp),
                firemakingEfficiency  = if (flags.onElderIsle) 1.0f else gameData.toolEfficiency(equipped[EquipSlot.TINDERBOX],      EquipSlot.TINDERBOX,      0, skillLevels = levels, heirloomXp = flags.heirloomXp),
                smithingEfficiency    = if (flags.onElderIsle) 1.0f else gameData.toolEfficiency(equipped[EquipSlot.HAMMER],         EquipSlot.HAMMER,         0, skillLevels = levels, heirloomXp = flags.heirloomXp),
                agilityEfficiency     = if (flags.onElderIsle) 1.0f else gameData.toolEfficiency(equipped[EquipSlot.GRAPPLING_HOOK], EquipSlot.GRAPPLING_HOOK, 0, skillLevels = levels, heirloomXp = flags.heirloomXp),
                thievingEfficiency    = if (flags.onElderIsle) 1.0f else gameData.toolEfficiency(equipped[EquipSlot.LOCKPICK],       EquipSlot.LOCKPICK,       0, skillLevels = levels, heirloomXp = flags.heirloomXp),
                cookingEfficiency     = if (flags.onElderIsle) 1.0f else gameData.toolEfficiency(equipped[EquipSlot.FRYING_PAN],     EquipSlot.FRYING_PAN,     0, skillLevels = levels, heirloomXp = flags.heirloomXp),
                xpBonusMult           = if (flags.ironman || flags.onElderIsle) 1.0f
                                        else (if (flags.xpBoostExpiresAt > System.currentTimeMillis()) 2.0f else 1.0f) * ChurchRepository.xpMultiplier(flags, capeMult, gameData.blessings) * sigilXpMult(flags.embeddedSigils).toFloat(),
                // Isle rows show the isle payout rate: elder level scaling times Sapphires.
                xpMultBySkill         = Skills.ALL.associateWith { skill ->
                    if (flags.onElderIsle) isleXpMult(flags.elderSkillLevels[skill] ?: 1, flags.embeddedSigils)
                    else predictionXpMult(flags.ironman, false, boostRepo.xpMultiplier(skill, flags, capeMult) * sigilXpMult(flags.embeddedSigils))
                },
                blessingXpPct         = blessingXpPercent(flags.ironman, flags.onElderIsle, ChurchRepository.xpMultiplier(flags, capeMult, gameData.blessings)),
                petBoosts             = listOf(Skills.MINING, Skills.WOODCUTTING, Skills.FISHING, Skills.AGILITY)
                    .associateWith { if (flags.onElderIsle) 0 else petBoostFor(player.pets, it, flags.ironman) },
                sessionDurationMs     = if (flags.onElderIsle)
                    SkillSimulator.elderSessionDurationMs(flags.elderSkillLevels[Skills.AGILITY] ?: 1)
                    else SkillSimulator.sessionDurationMs(levels[Skills.AGILITY] ?: 1, boostRepo.sessionFloorReductionMin(flags), townRepo.playerSessionDurationMultiplier(flags)),
                firemakingPerLogMs    = gameData.logs.mapValues { (_, log) ->
                    val toolEff = gameData.toolEfficiency(equipped[EquipSlot.TINDERBOX], EquipSlot.TINDERBOX, log.levelRequired, skillLevels = levels, heirloomXp = flags.heirloomXp)
                    (SkillSimulator.sessionDurationMs(levels[Skills.AGILITY] ?: 1, boostRepo.sessionFloorReductionMin(flags), townRepo.playerSessionDurationMultiplier(flags)) / 60L / toolEff).toLong()
                },
                thievingNpcEfficiency = gameData.thievingNpcs.mapValues { (_, npc) ->
                    if (flags.onElderIsle) 1.0f
                    else gameData.toolEfficiency(equipped[EquipSlot.LOCKPICK], EquipSlot.LOCKPICK, npc.levelRequired, skillLevels = levels, heirloomXp = flags.heirloomXp)
                },
                skillPrestige         = if (flags.onElderIsle) emptyMap() else flags.skillPrestige,
                prestigeReadySkills   = if (flags.onElderIsle) emptySet() else Skills.ALL.filterTo(mutableSetOf()) {
                    (levels[it] ?: 1) >= 99 && PrestigeBoosts.prestigeHasReward(gameData.prestigeTrees, flags, it)
                },
                prestigeMaxedSkills   = if (flags.onElderIsle) emptySet() else Skills.ALL.filterTo(mutableSetOf()) {
                    !PrestigeBoosts.prestigeHasReward(gameData.prestigeTrees, flags, it)
                },
                ironman               = flags.ironman,
                showPrestigeNotifications = flags.showPrestigeNotifications,
                inventory             = inv,
                cropsReadyCount       = cropsReady,
                petBoostBySkill       = if (flags.onElderIsle) emptyMap() else (Skills.GATHERING + Skills.CRAFTING_SKILLS + Skills.SUPPORT + listOf(Skills.AGILITY, Skills.SLAYER))
                    .associateWith { key -> petBoostFor(player.pets, key, flags.ironman) }
                    .filterValues { it > 0 },
                thievingSuccessBonus  = if (flags.onElderIsle) 0.0 else boostRepo.thievingSuccessBonus(flags),
                activeQuests          = activeQuests,
                queuedActivities      = QueuedActivities.from(flags, session),
                timedQuestsBySkill    = if (flags.onElderIsle) emptyMap() else activeQuests.entries
                    .groupBy({ it.key.substringBefore(':') }, { it.value })
                    .mapValues { (_, lists) ->
                        lists.flatten()
                            .filter {
                                it.category == QuestCategory.DAILY || it.category == QuestCategory.WEEKLY ||
                                it.category == QuestCategory.SEASONAL || it.category == QuestCategory.GUILD_DAILY
                            }
                            // "any"-target quests add one indicator per matching activity
                            // (e.g. every buriable bone), so collapse back to one per quest.
                            .groupBy { it.questId }
                            .map { (_, group) -> group.first().copy(isCompletable = group.any { it.isCompletable }) }
                    }
                    .filterValues { it.isNotEmpty() },
                showSessionEndTime    = flags.showSessionEndTime,
                showQuestDots         = flags.showQuestDots && !flags.onElderIsle,
                sheetQuests           = if (flags.onElderIsle) emptyMap() else computeSheetQuests(questProgress, flags, levels, inv),
                seasonalEventEmoji    = if (flags.onElderIsle) null else seasonalEmoji,
                onElderIsle           = flags.onElderIsle,
            )
        }
    }.flowOn(Dispatchers.Default)
     .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SkillsUiState())

    // ------------------------------------------------------------------
    // Activity selection sheet
    // ------------------------------------------------------------------

    fun onSkillTapped(skillKey: String) {
        // Allow the sheet to open even with an active session — the user can queue from the sheet.
        // The authoritative queue/block check happens inside startSession.
        val session = _uiState.value.activeSession

        val state = uiState.value
        val onIsle = state.onElderIsle
        val miningLevel   = state.skillLevels[Skills.MINING]      ?: 1
        val wcLevel       = state.skillLevels[Skills.WOODCUTTING]  ?: 1
        val fishingLevel  = state.skillLevels[Skills.FISHING]      ?: 1
        val agilityLevel  = state.skillLevels[Skills.AGILITY]      ?: 1
        val fmLevel       = state.skillLevels[Skills.FIREMAKING]   ?: 1
        val inventory     = state.skillLevels // placeholder — inventory resolved below

        // Isle sheets show only elder items; mainland sheets show only mainland items
        // (elder ores/logs/fish never appear in mainland sheets even though the JSON is shared).
        fun <V> Map<String, V>.filterByIsle(elderSet: Set<String>): Map<String, V> =
            filter { (key, _) -> if (onIsle) key in elderSet else key !in elderSet }

        val sheet: SheetState = when (skillKey) {
            Skills.MINING -> SheetState.Mining(
                ores = gameData.ores
                    .filter { (_, ore) -> ore.levelRequired <= miningLevel }
                    .filterByIsle(com.fantasyidler.data.model.ElderContent.ORES)
            )
            Skills.WOODCUTTING -> SheetState.Woodcutting(
                trees = gameData.trees
                    .filter { (_, tree) -> tree.levelRequired <= wcLevel }
                    .filterByIsle(com.fantasyidler.data.model.ElderContent.TREES)
            )
            Skills.FISHING -> SheetState.Fishing(
                fish = gameData.fish
                    .filter { (_, f) -> f.levelRequired <= fishingLevel }
                    .filterByIsle(com.fantasyidler.data.model.ElderContent.FISH)
            )
            Skills.AGILITY -> SheetState.Agility(
                courses = gameData.agilityCourses
                    .filter { (_, c) -> c.levelRequired <= agilityLevel }
                    .filterByIsle(com.fantasyidler.data.model.ElderContent.AGILITY_COURSES)
            )
            Skills.FIREMAKING -> {
                // Only show logs the player has in inventory
                viewModelScope.launch {
                    val player = playerRepo.getOrCreatePlayer()
                    val inv: Map<String, Int> = json.decodeFromString(player.inventory)
                    val flags = try { json.decodeFromString<PlayerFlags>(player.flags) } catch (_: Exception) { PlayerFlags() }
                    val questProgress = questRepo.observeProgress().first().associateBy { it.questId }
                    // Level-gated only: logs the player has run out of stay visible (dimmed,
                    // "0 in inventory") instead of vanishing — a disappearing row reads like
                    // the log type became unburnable (issue #1358).
                    val availableLogs = gameData.logs
                        .filter { (_, log) -> log.levelRequired <= fmLevel }
                        .filter { (key, _) -> if (onIsle) key in com.fantasyidler.data.model.ElderContent.LOGS else key !in com.fantasyidler.data.model.ElderContent.LOGS }
                    val logToAsh = mapOf(
                        "log" to "ashes", "oak_log" to "oak_ashes", "willow_log" to "willow_ashes",
                        "maple_log" to "maple_ashes", "yew_log" to "yew_ashes",
                        "magic_log" to "magic_ashes", "redwood_log" to "redwood_ashes",
                    )
                    val questFills = availableLogs.keys.associateWith { logKey ->
                        computeItemFills(logToAsh[logKey] ?: "ashes", questProgress, flags)
                    }
                    _uiState.update { it.copy(sheetSkill = SheetState.Firemaking(availableLogs, questFills)) }
                }
                return
            }
            Skills.RUNECRAFTING -> {
                viewModelScope.launch {
                    val player = playerRepo.getOrCreatePlayer()
                    val inv: Map<String, Int> = json.decodeFromString(player.inventory)
                    val flags = try { json.decodeFromString<PlayerFlags>(player.flags) } catch (_: Exception) { PlayerFlags() }
                    val reservedEssence = flags.sessionQueue
                        .filter { it.skillName == Skills.RUNECRAFTING }
                        .sumOf { action -> (gameData.runes[action.activityKey]?.essenceCost ?: 0) * action.qty }
                    val essenceQty = ((inv["rune_essence"] ?: 0) - reservedEssence).coerceAtLeast(0)
                    val rcLevel = state.skillLevels[Skills.RUNECRAFTING] ?: 1
                    val available = gameData.runes
                        .filter { (_, rune) -> rune.levelRequired <= rcLevel }
                        .filter { (key, _) -> !onIsle || key in com.fantasyidler.data.model.ElderContent.RUNES }
                    val questProgress2 = questRepo.observeProgress().first().associateBy { it.questId }
                    val questFills = available.keys.associateWith { runeKey ->
                        computeItemFills(runeKey, questProgress2, flags)
                    }
                    _uiState.update { it.copy(sheetSkill = SheetState.Runecrafting(available, essenceQty, questFills)) }
                }
                return
            }
            Skills.PRAYER -> {
                viewModelScope.launch {
                    val player = playerRepo.getOrCreatePlayer()
                    val inv: Map<String, Int> = json.decodeFromString(player.inventory)
                    val flags = try { json.decodeFromString<PlayerFlags>(player.flags) } catch (_: Exception) { PlayerFlags() }
                    val reserved = reservedQty(flags.sessionQueue, Skills.PRAYER)
                    val effectiveCounts = inv.mapValues { (k, v) -> v - (reserved[k] ?: 0) }
                    val available = gameData.bones
                        .filter { (key, _) -> (effectiveCounts[key] ?: 0) > 0 }
                        .entries.sortedBy { it.value.xpPerBone }
                        .associate { it.key to it.value }
                    val questProgress = questRepo.observeProgress().first().associateBy { it.questId }
                    val questFills = computePrayerFills(questProgress, flags)
                    _uiState.update {
                        it.copy(sheetSkill = SheetState.Prayer(available, effectiveCounts.filterKeys { k -> k in gameData.bones }, questFills))
                    }
                }
                return
            }
            Skills.SMITHING,
            Skills.COOKING,
            Skills.FLETCHING,
            Skills.CRAFTING,
            Skills.HERBLORE,
            Skills.CONSTRUCTION -> SheetState.Crafting(skillKey)
            Skills.THIEVING -> {
                val thievingLevel = state.skillLevels[Skills.THIEVING] ?: 1
                SheetState.Thieving(
                    npcs = gameData.thievingNpcs.filter { (_, npc) -> npc.levelRequired <= thievingLevel }
                )
            }
            Skills.MERCANTILE -> SheetState.Mercantile
            Skills.FARMING    -> SheetState.Farming
            else             -> SheetState.ComingSoon
        }
        _uiState.update { it.copy(sheetSkill = sheet) }
    }

    fun dismissSheet() = _uiState.update { it.copy(sheetSkill = null) }

    /**
     * Every activity [skill] unlocks on the current side of the sea, as (kind, key, level).
     * Kind tells the sheet header how to name the key: "item", "agility" or "npc".
     * Crafting skills read their recipes from CraftingViewModel instead.
     */
    fun unlockLadder(skill: String): List<Triple<String, String, Int>> {
        val onIsle = uiState.value.onElderIsle
        fun keep(key: String, elderSet: Set<String>) = if (onIsle) key in elderSet else key !in elderSet
        val E = com.fantasyidler.data.model.ElderContent
        return when (skill) {
            Skills.MINING       -> gameData.ores.filter { keep(it.key, E.ORES) }.map { Triple("item", it.key, it.value.levelRequired) }
            Skills.WOODCUTTING  -> gameData.trees.filter { keep(it.key, E.TREES) }.map { Triple("item", it.value.logName, it.value.levelRequired) }
            Skills.FISHING      -> gameData.fish.filter { keep(it.key, E.FISH) }.map { Triple("item", it.key, it.value.levelRequired) }
            Skills.AGILITY      -> gameData.agilityCourses.filter { keep(it.key, E.AGILITY_COURSES) }.map { Triple("agility", it.key, it.value.levelRequired) }
            Skills.FIREMAKING   -> gameData.logs.filter { keep(it.key, E.LOGS) }.map { Triple("item", it.key, it.value.levelRequired) }
            Skills.RUNECRAFTING -> if (onIsle) emptyList() else gameData.runes.map { Triple("item", it.key, it.value.levelRequired) }
            Skills.THIEVING     -> if (onIsle) emptyList() else gameData.thievingNpcs.map { Triple("npc", it.key, it.value.levelRequired) }
            else                -> emptyList()
        }
    }

    // ------------------------------------------------------------------
    // Session start
    // ------------------------------------------------------------------

    fun startMiningSession(oreKey: String) = startSession(Skills.MINING, oreKey) {
        val oreData = gameData.ores[oreKey]
            ?: throw IllegalArgumentException("Unknown ore: $oreKey")
        val player  = playerRepo.getOrCreatePlayer()
        val mainlandLevels: Map<String, Int>  = json.decodeFromString(player.skillLevels)
        val mainlandXp:     Map<String, Long> = json.decodeFromString(player.skillXp)
        val equipped: Map<String, String?> = json.decodeFromString(player.equipped)
        val flags: PlayerFlags = json.decodeFromString(player.flags)
        val (petKey, petChance) = petDropParams(Skills.MINING)
        // Isle sessions source both level and startXp from the elder pool, and neutralise
        // mainland bonuses (agility, floor, chronos, pet, heirloom, tool efficiency, gem
        // roll). This makes both the frame projection and the wall-clock isle-accurate.
        val levels = if (flags.onElderIsle) mainlandLevels.mapValues { flags.elderSkillLevels[it.key] ?: 1 } else mainlandLevels
        val xpMap  = if (flags.onElderIsle) mainlandXp.mapValues { flags.elderSkillXp[it.key] ?: 0L } else mainlandXp
        SkillSimulator.simulateMining(
            oreKey           = oreKey,
            oreData          = oreData,
            gems             = gameData.gems,
            startXp          = xpMap[Skills.MINING] ?: 0L,
            agilityLevel     = if (flags.onElderIsle) 1 else levels[Skills.AGILITY] ?: 1,
            floorReductionMin  = if (flags.onElderIsle) 0.0 else boostRepo.sessionFloorReductionMin(flags),
            petBoostPct      = if (flags.onElderIsle) 0 else boostRepo.boostedPetPct(Skills.MINING, flags, petBoostFor(player.pets, Skills.MINING, flags.ironman)),
            toolEfficiency   = if (flags.onElderIsle) 1.0f else gameData.toolEfficiency(equipped[EquipSlot.PICKAXE], EquipSlot.PICKAXE, oreData.levelRequired, skillLevels = mainlandLevels, heirloomXp = flags.heirloomXp) * boostRepo.toolEffMultiplier(Skills.MINING, flags, mainlandLevels[Skills.MINING] ?: 1),
            petDropKey       = if (flags.onElderIsle) null else petKey,
            petDropChance    = if (flags.onElderIsle) 0.0 else petChance,
            chronosMultiplier = if (flags.onElderIsle) 1.0f else townRepo.playerSessionDurationMultiplier(flags),
            gemChanceMult    = if (flags.onElderIsle) 1.0 else boostRepo.bonusRollMultiplier(Skills.MINING, flags).toDouble(),
        )
    }

    fun startWoodcuttingSession(treeKey: String) = startSession(Skills.WOODCUTTING, treeKey) {
        val treeData = gameData.trees[treeKey]
            ?: throw IllegalArgumentException("Unknown tree: $treeKey")
        val player  = playerRepo.getOrCreatePlayer()
        val mainlandLevels: Map<String, Int>  = json.decodeFromString(player.skillLevels)
        val mainlandXp:     Map<String, Long> = json.decodeFromString(player.skillXp)
        val equipped: Map<String, String?> = json.decodeFromString(player.equipped)
        val flags: PlayerFlags = json.decodeFromString(player.flags)
        val (petKey, petChance) = petDropParams(Skills.WOODCUTTING)
        val levels = if (flags.onElderIsle) mainlandLevels.mapValues { flags.elderSkillLevels[it.key] ?: 1 } else mainlandLevels
        val xpMap  = if (flags.onElderIsle) mainlandXp.mapValues { flags.elderSkillXp[it.key] ?: 0L } else mainlandXp
        SkillSimulator.simulateWoodcutting(
            treeData         = treeData,
            startXp          = xpMap[Skills.WOODCUTTING] ?: 0L,
            agilityLevel     = if (flags.onElderIsle) 1 else levels[Skills.AGILITY] ?: 1,
            floorReductionMin  = if (flags.onElderIsle) 0.0 else boostRepo.sessionFloorReductionMin(flags),
            petBoostPct      = if (flags.onElderIsle) 0 else boostRepo.boostedPetPct(Skills.WOODCUTTING, flags, petBoostFor(player.pets, Skills.WOODCUTTING, flags.ironman)),
            toolEfficiency   = if (flags.onElderIsle) 1.0f else gameData.toolEfficiency(equipped[EquipSlot.AXE], EquipSlot.AXE, treeData.levelRequired, skillLevels = mainlandLevels, heirloomXp = flags.heirloomXp) * boostRepo.toolEffMultiplier(Skills.WOODCUTTING, flags, mainlandLevels[Skills.WOODCUTTING] ?: 1),
            petDropKey       = if (flags.onElderIsle) null else petKey,
            petDropChance    = if (flags.onElderIsle) 0.0 else petChance,
            chronosMultiplier = if (flags.onElderIsle) 1.0f else townRepo.playerSessionDurationMultiplier(flags),
        )
    }

    fun startAgilitySession(courseKey: String, count: Int = 1) = startSession(Skills.AGILITY, courseKey, count) {
        val courseData = gameData.agilityCourses[courseKey]
            ?: throw IllegalArgumentException("Unknown course: $courseKey")
        val player  = playerRepo.getOrCreatePlayer()
        val mainlandLevels: Map<String, Int> = json.decodeFromString(player.skillLevels)
        val mainlandXp:     Map<String, Long> = json.decodeFromString(player.skillXp)
        val flags: PlayerFlags = json.decodeFromString(player.flags)
        val equipped: Map<String, String?> = json.decodeFromString(player.equipped)
        val (petKey, petChance) = petDropParams(Skills.AGILITY)
        val levels = if (flags.onElderIsle) mainlandLevels.mapValues { flags.elderSkillLevels[it.key] ?: 1 } else mainlandLevels
        val xpMap  = if (flags.onElderIsle) mainlandXp.mapValues { flags.elderSkillXp[it.key] ?: 0L } else mainlandXp
        SkillSimulator.simulateAgility(
            courseData      = courseData,
            startXp         = xpMap[Skills.AGILITY] ?: 0L,
            agilityLevel    = levels[Skills.AGILITY] ?: 1,
            floorReductionMin = if (flags.onElderIsle) 0.0 else boostRepo.sessionFloorReductionMin(flags),
            petBoostPct     = if (flags.onElderIsle) 0 else boostRepo.boostedPetPct(Skills.AGILITY, flags, petBoostFor(player.pets, Skills.AGILITY, flags.ironman)),
            toolEfficiency  = if (flags.onElderIsle) 1.0f else gameData.toolEfficiency(equipped[EquipSlot.GRAPPLING_HOOK], EquipSlot.GRAPPLING_HOOK, courseData.levelRequired, skillLevels = mainlandLevels, heirloomXp = flags.heirloomXp),
            petDropKey      = if (flags.onElderIsle) null else petKey,
            petDropChance   = if (flags.onElderIsle) 0.0 else petChance,
            chronosMultiplier = if (flags.onElderIsle) 1.0f else townRepo.playerSessionDurationMultiplier(flags),
        )
    }

    fun startFiremakingSession(logKey: String, qty: Int) {
        viewModelScope.launch {
            val player = playerRepo.getOrCreatePlayer()
            val inv: Map<String, Int> = json.decodeFromString(player.inventory)
            val available = inv[logKey] ?: 0
            if (available <= 0) {
                _uiState.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.skill_no_logs)) }
                return@launch
            }
            val actualQty = qty.coerceIn(1, available)
            val levels: Map<String, Int> = json.decodeFromString(player.skillLevels)
            val agility = levels[Skills.AGILITY] ?: 1
            val flags = try { json.decodeFromString<PlayerFlags>(player.flags) } catch (_: Exception) { PlayerFlags() }
            val equipped: Map<String, String?> = json.decodeFromString(player.equipped)
            val logData = gameData.logs[logKey]
            val toolEff = gameData.toolEfficiency(equipped[EquipSlot.TINDERBOX], EquipSlot.TINDERBOX, logData?.levelRequired ?: 0, skillLevels = levels, heirloomXp = flags.heirloomXp)
            val perLogMs = (SkillSimulator.sessionDurationMs(agility, boostRepo.sessionFloorReductionMin(flags), townRepo.playerSessionDurationMultiplier(flags)) / 60L / toolEff).toLong()
            val logXp = logData?.xpPerLog?.toLong() ?: 0L
            val xpQueueMult = predictionXpMult(flags.ironman, flags.onElderIsle, (if (flags.xpBoostExpiresAt > System.currentTimeMillis()) 2.0 else 1.0) * ChurchRepository.xpMultiplier(flags, blessingPrayerCapeMult(player, flags, gameData), gameData.blessings))
            val prestigeMult = if (flags.onElderIsle) 1.0 else 1.0 + boostRepo.prestigeXpPct(Skills.FIREMAKING, flags) / 100.0
            val sigilMult = if (flags.onElderIsle) 1.0 else sigilXpMult(flags.embeddedSigils)
            val action = QueuedAction(
                skillName           = Skills.FIREMAKING,
                activityKey         = logKey,
                skillDisplayName    = "Firemaking",
                qty                 = actualQty,
                estimatedXpGain     = batchQueueEstimate(actualQty.toLong() * logXp * toolEff.toDouble(), xpQueueMult, prestigeMult, sigilMult),
                estimatedDurationMs = actualQty.toLong() * perLogMs,
                xpBoostMultAtQueue  = xpQueueMult * prestigeMult,
                consumedMaterials   = mapOf(logKey to actualQty),
            )

            if (sessionRepo.getActiveSession() != null) {
                val enqueued = playerRepo.enqueueAction(action)
                if (enqueued) playerRepo.consumeItems(mapOf(logKey to actualQty))
                if (enqueued) queuedSessionStarter.startNextQueued()
                _uiState.update {
                    it.copy(
                        snackbarMessage = if (enqueued) context.withAppLocale().getString(R.string.slayer_queue_added, "Firemaking") else context.withAppLocale().getString(R.string.slayer_queue_full),
                    )
                }
                return@launch
            }

            playerRepo.consumeItems(mapOf(logKey to actualQty))
            _uiState.update { it.copy(startingSession = true) }
            try {
                playerRepo.enqueueAction(action)
                queuedSessionStarter.startNextQueued()
            } catch (e: Exception) {
                _uiState.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.skill_session_start_failed, e.message ?: "")) }
            } finally {
                _uiState.update { it.copy(startingSession = false) }
            }
        }
    }

    fun startRunecraftingSession(runeKey: String, qty: Int, catalystKey: String? = null) {
        viewModelScope.launch {
            val runeData = gameData.runes[runeKey] ?: return@launch
            val player   = playerRepo.getOrCreatePlayer()
            val inv: Map<String, Int> = json.decodeFromString(player.inventory)
            val availableEssence = inv["rune_essence"] ?: 0
            if (availableEssence < runeData.essenceCost * qty) {
                _uiState.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.skill_not_enough_rune_essence)) }
                return@launch
            }
            if (catalystKey != null && (inv[catalystKey] ?: 0) < (qty + 9) / 10) {
                _uiState.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.skill_not_enough_materials)) }
                return@launch
            }

            if (sessionRepo.getActiveSession() != null) {
                val actDisplay = GameStrings.itemName(context, runeKey)
                val levels     = json.decodeFromString<Map<String, Int>>(player.skillLevels)
                val agility    = levels[Skills.AGILITY]      ?: 1
                val rcLevel    = levels[Skills.RUNECRAFTING]  ?: 1
                val rcFlags = try { json.decodeFromString<PlayerFlags>(player.flags) } catch (_: Exception) { PlayerFlags() }
                val perItemMs  = SkillSimulator.sessionDurationMs(agility, boostRepo.sessionFloorReductionMin(rcFlags), townRepo.playerSessionDurationMultiplier(rcFlags)) / 60
                val ashBon     = catalystKey?.let { ashRuneBonusForKey(it) } ?: 0
                val mult       = when { rcLevel >= 75 -> 3; rcLevel >= 50 -> 2; else -> 1 } + ashBon
                val xpQueueMult = predictionXpMult(rcFlags.ironman, rcFlags.onElderIsle, (if (rcFlags.xpBoostExpiresAt > System.currentTimeMillis()) 2.0 else 1.0) * ChurchRepository.xpMultiplier(rcFlags, blessingPrayerCapeMult(player, rcFlags, gameData), gameData.blessings))
                val prestigeMult = if (rcFlags.onElderIsle) 1.0 else 1.0 + boostRepo.prestigeXpPct(Skills.RUNECRAFTING, rcFlags) / 100.0
                val sigilMult = if (rcFlags.onElderIsle) 1.0 else sigilXpMult(rcFlags.embeddedSigils)
                val ashCost = if (catalystKey != null) (qty + 9) / 10 else 0
                val saveChance = townRepo.secondaryMaterialSaveChance(rcFlags)
                val consumedAshCost = if (catalystKey != null) applyQtyPreservation(ashCost, saveChance) else 0
                val enqueued = playerRepo.enqueueAction(
                    QueuedAction(
                        skillName           = Skills.RUNECRAFTING,
                        activityKey         = runeKey,
                        skillDisplayName    = "Runecrafting",
                        qty                 = qty,
                        estimatedXpGain     = batchQueueEstimate((qty.toLong() * (runeData.xpPerRune * mult).toLong()).toDouble(), xpQueueMult, prestigeMult, sigilMult),
                        estimatedDurationMs = qty.toLong() * perItemMs,
                        xpBoostMultAtQueue  = xpQueueMult * prestigeMult,
                        catalystKey         = catalystKey,
                        catalystQty         = consumedAshCost,
                        consumedMaterials   = mapOf("rune_essence" to runeData.essenceCost * qty),
                    )
                )
                if (enqueued) {
                    playerRepo.consumeItems(mapOf("rune_essence" to runeData.essenceCost * qty))
                    if (catalystKey != null && consumedAshCost > 0) {
                        playerRepo.consumeItems(mapOf(catalystKey to consumedAshCost))
                    }
                    queuedSessionStarter.startNextQueued()
                }
                _uiState.update {
                    it.copy(
                        snackbarMessage = if (enqueued) context.withAppLocale().getString(R.string.skill_added_to_queue_activity, GameStrings.skillName(context, Skills.RUNECRAFTING), actDisplay) else context.withAppLocale().getString(R.string.slayer_queue_full),
                    )
                }
                return@launch
            }

            _uiState.update { it.copy(startingSession = true) }
            try {
                val xpMap:   Map<String, Long> = json.decodeFromString(player.skillXp)
                val levels:  Map<String, Int>  = json.decodeFromString(player.skillLevels)
                val agilityLevel = levels[Skills.AGILITY] ?: 1
                val rcActFlags = try { json.decodeFromString<PlayerFlags>(player.flags) } catch (_: Exception) { PlayerFlags() }

                // One frame per minute bucket rather than per essence keeps the row under
                // Android's 2 MB CursorWindow limit, and splitting the run keeps each frame's
                // Int xpGain from overflowing on tens of millions of essence (issue #2268).
                val ashBonus = catalystKey?.let { ashRuneBonusForKey(it) } ?: 0
                val startXp = xpMap[Skills.RUNECRAFTING] ?: 0L
                val frameCount = minOf(qty, 60)
                var currentXp = startXp
                val frames = (0 until frameCount).map { bucket ->
                    val itemsInBucket = ((bucket.toLong() + 1) * qty / frameCount - bucket.toLong() * qty / frameCount).toInt()
                    val levelBefore = XpTable.levelForXp(currentXp)
                    val bucketYield = RuneYield.yieldFor(itemsInBucket, currentXp, runeData.xpPerRune, ashBonus)
                    val xpBefore = currentXp
                    currentXp += bucketYield.xp
                    val levelAfter = XpTable.levelForXp(currentXp)
                    SessionFrame(
                        minute      = bucket + 1,
                        xpGain      = bucketYield.xp.toInt(),
                        xpBefore    = xpBefore,
                        xpAfter     = currentXp,
                        levelBefore = levelBefore,
                        levelAfter  = levelAfter,
                        items       = mapOf(runeKey to bucketYield.runes.toInt()),
                        leveledUp   = levelAfter > levelBefore,
                        kills       = itemsInBucket,
                    )
                }

                val perEssenceMs = SkillSimulator.sessionDurationMs(agilityLevel, boostRepo.sessionFloorReductionMin(rcActFlags), townRepo.playerSessionDurationMultiplier(rcActFlags)) / 60
                val framesJson   = json.encodeToString(
                    json.serializersModule.serializer<List<SessionFrame>>(),
                    frames,
                )
                val essenceCost = runeData.essenceCost * qty
                playerRepo.consumeItems(mapOf("rune_essence" to essenceCost))
                val ashCost = if (catalystKey != null) (qty + 9) / 10 else 0
                val saveChance = townRepo.secondaryMaterialSaveChance(rcActFlags)
                val consumedAshCost = if (catalystKey != null) applyQtyPreservation(ashCost, saveChance) else 0
                if (catalystKey != null && consumedAshCost > 0) {
                    playerRepo.consumeItems(mapOf(catalystKey to consumedAshCost))
                }
                val consumedMatsJson = json.encodeToString(
                    json.serializersModule.serializer<Map<String, Int>>(),
                    mapOf("rune_essence" to essenceCost),
                )
                sessionRepo.startSession(
                    skillName        = Skills.RUNECRAFTING,
                    activityKey      = runeKey,
                    frames           = framesJson,
                    durationMs       = qty.toLong() * perEssenceMs,
                    skillDisplayName = "Runecrafting",
                    catalystKey      = catalystKey,
                    catalystQty      = consumedAshCost,
                    consumedMaterials = consumedMatsJson,
                )
            } catch (e: Exception) {
                _uiState.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.skill_session_start_failed, e.message ?: "")) }
            } finally {
                _uiState.update { it.copy(startingSession = false) }
            }
        }
    }

    fun startPrayerSession(boneKey: String, qty: Int) {
        viewModelScope.launch {
            val bone   = gameData.bones[boneKey] ?: return@launch
            val player = playerRepo.getOrCreatePlayer()
            val inv: Map<String, Int> = json.decodeFromString(player.inventory)
            val available = inv[boneKey] ?: 0
            if (available < qty) {
                _uiState.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.skill_not_enough_item, bone.displayName)) }
                return@launch
            }

            if (sessionRepo.getActiveSession() != null) {
                val agility   = (json.decodeFromString<Map<String, Int>>(player.skillLevels))[Skills.AGILITY] ?: 1
                val prayerFlags = try { json.decodeFromString<PlayerFlags>(player.flags) } catch (_: Exception) { PlayerFlags() }
                val perBoneMs = SkillSimulator.sessionDurationMs(agility, boostRepo.sessionFloorReductionMin(prayerFlags), townRepo.playerSessionDurationMultiplier(prayerFlags)) / 60
                val xpQueueMult = predictionXpMult(prayerFlags.ironman, prayerFlags.onElderIsle, (if (prayerFlags.xpBoostExpiresAt > System.currentTimeMillis()) 2.0 else 1.0) * ChurchRepository.xpMultiplier(prayerFlags, blessingPrayerCapeMult(player, prayerFlags, gameData), gameData.blessings))
                val prestigeMult = if (prayerFlags.onElderIsle) 1.0 else 1.0 + boostRepo.prestigeXpPct(Skills.PRAYER, prayerFlags) / 100.0
                val sigilMult = if (prayerFlags.onElderIsle) 1.0 else sigilXpMult(prayerFlags.embeddedSigils)
                val enqueued = playerRepo.enqueueAction(
                    QueuedAction(
                        skillName           = Skills.PRAYER,
                        activityKey         = boneKey,
                        skillDisplayName    = "Prayer",
                        qty                 = qty,
                        estimatedXpGain     = batchQueueEstimate((qty.toLong() * bone.xpPerBone.toLong()).toDouble(), xpQueueMult, prestigeMult, sigilMult),
                        estimatedDurationMs = qty.toLong() * perBoneMs,
                        xpBoostMultAtQueue  = xpQueueMult * prestigeMult,
                        consumedMaterials   = mapOf(boneKey to qty),
                    )
                )
                if (enqueued) playerRepo.consumeItems(mapOf(boneKey to qty))
                if (enqueued) queuedSessionStarter.startNextQueued()
                _uiState.update {
                    it.copy(
                        snackbarMessage = if (enqueued) context.withAppLocale().getString(R.string.skill_added_to_queue_activity, GameStrings.skillName(context, Skills.PRAYER), GameStrings.itemName(context, boneKey)) else context.withAppLocale().getString(R.string.slayer_queue_full),
                    )
                }
                return@launch
            }

            _uiState.update { it.copy(startingSession = true) }
            try {
                val xpMap:   Map<String, Long> = json.decodeFromString(player.skillXp)
                val levels:  Map<String, Int>  = json.decodeFromString(player.skillLevels)
                val currentXp  = xpMap[Skills.PRAYER] ?: 0L
                val levelBefore = XpTable.levelForXp(currentXp)
                val totalXpGain = (qty * bone.xpPerBone).toInt()
                val xpAfter     = currentXp + totalXpGain
                val levelAfter  = XpTable.levelForXp(xpAfter)
                val frames = listOf(
                    SessionFrame(
                        minute      = 1,
                        xpGain      = totalXpGain,
                        xpBefore    = currentXp,
                        xpAfter     = xpAfter,
                        levelBefore = levelBefore,
                        levelAfter  = levelAfter,
                        items       = emptyMap(),
                        leveledUp   = levelAfter > levelBefore,
                        kills       = qty, // total bones buried (for quest tracking + consumption)
                    )
                )

                val agilityLevel = levels[Skills.AGILITY] ?: 1
                val prayerActFlags = try { json.decodeFromString<PlayerFlags>(player.flags) } catch (_: Exception) { PlayerFlags() }
                val perBoneMs    = SkillSimulator.sessionDurationMs(agilityLevel, boostRepo.sessionFloorReductionMin(prayerActFlags), townRepo.playerSessionDurationMultiplier(prayerActFlags)) / 60
                val framesJson   = json.encodeToString(
                    json.serializersModule.serializer<List<SessionFrame>>(),
                    frames,
                )
                playerRepo.consumeItems(mapOf(boneKey to qty))
                val consumedMatsJson = json.encodeToString(
                    json.serializersModule.serializer<Map<String, Int>>(),
                    mapOf(boneKey to qty),
                )
                sessionRepo.startSession(
                    skillName         = Skills.PRAYER,
                    activityKey       = boneKey,
                    frames            = framesJson,
                    durationMs        = qty.toLong() * perBoneMs,
                    skillDisplayName  = "Prayer",
                    consumedMaterials = consumedMatsJson,
                )
            } catch (e: Exception) {
                _uiState.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.skill_session_start_failed, e.message ?: "")) }
            } finally {
                _uiState.update { it.copy(startingSession = false) }
            }
        }
    }

    fun startFishingSession(fishKey: String) = startSession(Skills.FISHING, activityKey = fishKey) {
        val fishData = gameData.fish[fishKey]
            ?: throw IllegalArgumentException("Unknown fish: $fishKey")
        val player  = playerRepo.getOrCreatePlayer()
        val mainlandLevels: Map<String, Int>  = json.decodeFromString(player.skillLevels)
        val mainlandXp:     Map<String, Long> = json.decodeFromString(player.skillXp)
        val equipped: Map<String, String?> = json.decodeFromString(player.equipped)
        val flags: PlayerFlags = json.decodeFromString(player.flags)
        val (petKey, petChance) = petDropParams(Skills.FISHING)
        val levels = if (flags.onElderIsle) mainlandLevels.mapValues { flags.elderSkillLevels[it.key] ?: 1 } else mainlandLevels
        val xpMap  = if (flags.onElderIsle) mainlandXp.mapValues { flags.elderSkillXp[it.key] ?: 0L } else mainlandXp
        SkillSimulator.simulateFishing(
            fishKey          = fishKey,
            fishData         = fishData,
            startXp          = xpMap[Skills.FISHING] ?: 0L,
            agilityLevel     = if (flags.onElderIsle) 1 else levels[Skills.AGILITY] ?: 1,
            floorReductionMin  = if (flags.onElderIsle) 0.0 else boostRepo.sessionFloorReductionMin(flags),
            petBoostPct      = if (flags.onElderIsle) 0 else boostRepo.boostedPetPct(Skills.FISHING, flags, petBoostFor(player.pets, Skills.FISHING, flags.ironman)),
            rodEfficiency    = if (flags.onElderIsle) 1.0f else gameData.toolEfficiency(equipped[EquipSlot.FISHING_ROD], EquipSlot.FISHING_ROD, fishData.levelRequired, skillLevels = mainlandLevels, heirloomXp = flags.heirloomXp) * boostRepo.toolEffMultiplier(Skills.FISHING, flags, mainlandLevels[Skills.FISHING] ?: 1),
            petDropKey       = if (flags.onElderIsle) null else petKey,
            petDropChance    = if (flags.onElderIsle) 0.0 else petChance,
            fishingSkillData = gameData.fishingSkillData,
            chronosMultiplier = if (flags.onElderIsle) 1.0f else townRepo.playerSessionDurationMultiplier(flags),
        )
    }

    fun startThievingSession(npcKey: String) {
        val npc = gameData.thievingNpcs[npcKey] ?: return
        val (petKey, petChance) = petDropParams(Skills.THIEVING)
        viewModelScope.launch {
            if (sessionRepo.getActiveSession() != null) {
                val player = playerRepo.getOrCreatePlayer()
                val agility = (json.decodeFromString<Map<String, Int>>(player.skillLevels))[Skills.AGILITY] ?: 1
                val thievingFlags = try { json.decodeFromString<PlayerFlags>(player.flags) } catch (_: Exception) { PlayerFlags() }
                val levels = json.decodeFromString<Map<String, Int>>(player.skillLevels)
                val thievingLevel = levels[Skills.THIEVING] ?: 1
                val equipped: Map<String, String?> = json.decodeFromString(player.equipped)
                val lockpickEff = gameData.toolEfficiency(equipped[EquipSlot.LOCKPICK], EquipSlot.LOCKPICK, npc.levelRequired, skillLevels = levels, heirloomXp = thievingFlags.heirloomXp)
                val petBoostPct = petBoostFor(player.pets, Skills.THIEVING, thievingFlags.ironman)
                val expectedXp = ThievingSimulator.expectedSessionXp(npc, thievingLevel, lockpickEff, boostRepo.thievingSuccessBonus(thievingFlags), petBoostPct)
                val xpQueueMult = predictionXpMult(thievingFlags.ironman, thievingFlags.onElderIsle, (if (thievingFlags.xpBoostExpiresAt > System.currentTimeMillis()) 2.0 else 1.0) * ChurchRepository.xpMultiplier(thievingFlags, blessingPrayerCapeMult(player, thievingFlags, gameData), gameData.blessings))
                val prestigeMult = 1.0 + boostRepo.prestigeXpPct(Skills.THIEVING, thievingFlags) / 100.0
                val sigilMult = if (thievingFlags.onElderIsle) 1.0 else sigilXpMult(thievingFlags.embeddedSigils)
                val estimatedXpGain = batchQueueEstimate(expectedXp, xpQueueMult, prestigeMult, sigilMult)

                val enqueued = playerRepo.enqueueAction(
                    QueuedAction(
                        skillName           = Skills.THIEVING,
                        activityKey         = npcKey,
                        skillDisplayName    = "Thieving",
                        estimatedXpGain     = estimatedXpGain,
                        estimatedDurationMs = SkillSimulator.sessionDurationMs(agility, boostRepo.sessionFloorReductionMin(thievingFlags), townRepo.playerSessionDurationMultiplier(thievingFlags)),
                        // Must record every multiplier baked into the estimate (prestige included),
                        // or the Home screen's live rescale double-counts prestige (issue #1790).
                        xpBoostMultAtQueue  = xpQueueMult * prestigeMult,
                    )
                )
                if (enqueued) queuedSessionStarter.startNextQueued()
                _uiState.update {
                    it.copy(
                        snackbarMessage = if (enqueued)
                            context.withAppLocale().getString(R.string.skill_added_to_queue_activity, GameStrings.skillName(context, Skills.THIEVING), GameStrings.thievingNpcName(context, npcKey))
                        else
                            context.withAppLocale().getString(R.string.slayer_queue_full),
                    )
                }
                return@launch
            }
            _uiState.update { it.copy(startingSession = true) }
            try {
                val player = playerRepo.getOrCreatePlayer()
                val levels: Map<String, Int> = json.decodeFromString(player.skillLevels)
                val xpMap: Map<String, Long> = json.decodeFromString(player.skillXp)
                val flags: PlayerFlags = json.decodeFromString(player.flags)
                val equipped: Map<String, String?> = json.decodeFromString(player.equipped)
                val result = ThievingSimulator.simulate(
                    npcKey          = npcKey,
                    npc             = npc,
                    startXp         = xpMap[Skills.THIEVING] ?: 0L,
                    thievingLevel   = levels[Skills.THIEVING] ?: 1,
                    agilityLevel    = levels[Skills.AGILITY] ?: 1,
                    floorReductionMin = boostRepo.sessionFloorReductionMin(flags),
                    petBoostPct     = boostRepo.boostedPetPct(Skills.THIEVING, flags, petBoostFor(player.pets, Skills.THIEVING, flags.ironman)),
                    petDropKey      = petKey,
                    petDropChance   = petChance,
                    toolEfficiency  = gameData.toolEfficiency(equipped[EquipSlot.LOCKPICK], EquipSlot.LOCKPICK, npc.levelRequired, skillLevels = levels, heirloomXp = flags.heirloomXp),
                    chronosMultiplier = townRepo.playerSessionDurationMultiplier(flags),
                    successBonus = boostRepo.thievingSuccessBonus(flags),
                )
                val framesJson = json.encodeToString(
                    json.serializersModule.serializer<List<SessionFrame>>(),
                    result.frames,
                )
                sessionRepo.startSession(
                    skillName        = Skills.THIEVING,
                    activityKey      = npcKey,
                    frames           = framesJson,
                    durationMs       = result.durationMs,
                    skillDisplayName = "Thieving",
                )
                _uiState.update {
                    it.copy(
                        snackbarMessage = context.withAppLocale().getString(
                            R.string.skill_added_to_queue_activity,
                            GameStrings.skillName(context, Skills.THIEVING),
                            GameStrings.thievingNpcName(context, npcKey),
                        ),
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.skill_session_start_failed, e.message ?: "")) }
            } finally {
                _uiState.update { it.copy(startingSession = false) }
            }
        }
    }

    private fun startSession(
        skillName: String,
        activityKey: String,
        count: Int = 1,
        simulate: suspend () -> SkillSimulator.Result,
    ) {
        viewModelScope.launch {
            // One sequential coroutine handles the whole count: a live start when no
            // session is running, then queued copies for the rest. Callers must not
            // loop over startSession instead -- concurrent launches would race the
            // getActiveSession check and start several live sessions.
            var toQueue = count
            var startedLive = false
            if (sessionRepo.getActiveSession() == null) {
                _uiState.update { it.copy(startingSession = true) }
                try {
                    val result = simulate()
                    val framesJson = json.encodeToString(
                        json.serializersModule.serializer<List<SessionFrame>>(),
                        result.frames,
                    )
                    // Isle sessions ignore the simulator's mainland-derived duration and route
                    // collection into the elder pool. Also true for the very first session in
                    // a fresh state (this path bypasses QueuedSessionStarter for the live start).
                    val liveFlags: PlayerFlags = try { json.decodeFromString(playerRepo.getOrCreatePlayer().flags) } catch (_: Exception) { PlayerFlags() }
                    val liveDurationMs = if (liveFlags.onElderIsle)
                        SkillSimulator.elderSessionDurationMs(liveFlags.elderSkillLevels[Skills.AGILITY] ?: 1)
                        else result.durationMs
                    sessionRepo.startSession(
                        skillName        = skillName,
                        activityKey      = activityKey,
                        frames           = framesJson,
                        durationMs       = liveDurationMs,
                        skillDisplayName = skillName.replaceFirstChar { it.uppercase() },
                        isElderSession   = liveFlags.onElderIsle,
                    )
                    toQueue -= 1
                    startedLive = true
                } catch (e: Exception) {
                    _uiState.update {
                        it.copy(snackbarMessage = context.withAppLocale().getString(R.string.skill_session_start_failed, e.message ?: ""))
                    }
                    return@launch
                } finally {
                    _uiState.update { it.copy(startingSession = false) }
                }
            }

            val displayName  = GameStrings.skillName(context, skillName)
            val actDisplay   = GameStrings.activityName(context, skillName, activityKey)

            if (toQueue <= 0) {
                if (startedLive) {
                    _uiState.update {
                        it.copy(
                            snackbarMessage = if (activityKey.isNotEmpty())
                                context.withAppLocale().getString(R.string.skill_added_to_queue_activity, displayName, actDisplay)
                            else
                                context.withAppLocale().getString(R.string.slayer_queue_added, displayName),
                        )
                    }
                }
                return@launch
            }

            val player       = playerRepo.getOrCreatePlayer()
            val allLevels: Map<String, Int> = json.decodeFromString(player.skillLevels)
            val gatherFlags = try { json.decodeFromString<PlayerFlags>(player.flags) } catch (_: Exception) { PlayerFlags() }
            val isIsle = gatherFlags.onElderIsle
            val gatherLevels = if (isIsle) allLevels.mapValues { gatherFlags.elderSkillLevels[it.key] ?: 1 } else allLevels
            val agility      = gatherLevels[Skills.AGILITY] ?: 1
            val xpQueueMult = if (gatherFlags.ironman || isIsle) 1.0 else (if (gatherFlags.xpBoostExpiresAt > System.currentTimeMillis()) 2.0 else 1.0) * ChurchRepository.xpMultiplier(gatherFlags, blessingPrayerCapeMult(player, gatherFlags, gameData), gameData.blessings)
            val prestigeMult = if (isIsle) 1.0 else 1.0 + boostRepo.prestigeXpPct(skillName, gatherFlags) / 100.0
            val equipped: Map<String, String?> = json.decodeFromString(player.equipped)
            val petBoostPct = if (isIsle) 0 else petBoostFor(player.pets, skillName, gatherFlags.ironman)
            val rawXp = when (skillName) {
                Skills.MINING      -> SkillSimulator.estimateGatheringXp(
                    gameData.ores[activityKey]?.xpPerOre ?: 0,
                    if (isIsle) 1.0f else gameData.toolEfficiency(equipped[EquipSlot.PICKAXE], EquipSlot.PICKAXE, skillLevels = gatherLevels, heirloomXp = gatherFlags.heirloomXp),
                )
                Skills.WOODCUTTING -> SkillSimulator.estimateGatheringXp(
                    gameData.trees[activityKey]?.xpPerLog ?: 0,
                    if (isIsle) 1.0f else gameData.toolEfficiency(equipped[EquipSlot.AXE], EquipSlot.AXE, skillLevels = gatherLevels, heirloomXp = gatherFlags.heirloomXp),
                )
                Skills.FISHING     -> SkillSimulator.estimateGatheringXp(
                    gameData.fish[activityKey]?.xpPerCatch ?: 0,
                    if (isIsle) 1.0f else gameData.toolEfficiency(equipped[EquipSlot.FISHING_ROD], EquipSlot.FISHING_ROD, skillLevels = gatherLevels, heirloomXp = gatherFlags.heirloomXp),
                )
                Skills.AGILITY     -> {
                    val course = gameData.agilityCourses[activityKey]
                    SkillSimulator.estimateAgilityXp(
                        course?.xpPerSuccess ?: 0, course?.levelRequired ?: 1, agility,
                        if (isIsle) 1.0f else gameData.toolEfficiency(equipped[EquipSlot.GRAPPLING_HOOK], EquipSlot.GRAPPLING_HOOK, skillLevels = gatherLevels, heirloomXp = gatherFlags.heirloomXp),
                    )
                }
                else               -> 0L
            }
            val petBoostedXp = if (petBoostPct > 0) (rawXp * (1.0 + petBoostPct / 100.0)).toLong() else rawXp
            // Isle payout applies elder level scaling and Sapphires in place of mainland boosts.
            val sigilMult = if (isIsle) isleXpMult(gatherLevels[skillName] ?: 1, gatherFlags.embeddedSigils) else sigilXpMult(gatherFlags.embeddedSigils)
            val estimatedXpGain = (petBoostedXp * xpQueueMult * prestigeMult * sigilMult).toLong()
            val floorReductionMin = if (isIsle) 0.0 else boostRepo.sessionFloorReductionMin(gatherFlags)
            val chronosMult     = if (isIsle) 1.0f else townRepo.playerSessionDurationMultiplier(gatherFlags)
            var enqueuedAny = false
            for (i in 0 until toQueue) {
                val enqueued = playerRepo.enqueueAction(
                    QueuedAction(
                        skillName           = skillName,
                        activityKey         = activityKey,
                        skillDisplayName    = displayName,
                        estimatedXpGain     = estimatedXpGain,
                        estimatedDurationMs = if (isIsle) SkillSimulator.elderSessionDurationMs(agility) else SkillSimulator.sessionDurationMs(agility, floorReductionMin, chronosMult),
                        xpBoostMultAtQueue  = xpQueueMult * prestigeMult,
                        isElderSession      = isIsle,
                    )
                )
                if (!enqueued) break
                enqueuedAny = true
            }

            if (enqueuedAny) queuedSessionStarter.startNextQueued()
            _uiState.update {
                it.copy(
                    snackbarMessage = if (enqueuedAny) {
                        if (activityKey.isNotEmpty())
                            context.withAppLocale().getString(R.string.skill_added_to_queue_activity, displayName, actDisplay)
                        else
                            context.withAppLocale().getString(R.string.slayer_queue_added, displayName)
                    } else {
                        context.withAppLocale().getString(R.string.slayer_queue_full)
                    },
                )
            }
        }
    }

    // ------------------------------------------------------------------
    // Session collection + abandon
    // ------------------------------------------------------------------

    fun abandonSession() {
        viewModelScope.launch {
            val session = sessionRepo.getActiveSession() ?: return@launch
            blueprintRepo.runWithStep(session.sessionId)?.let { run ->
                blueprintRepo.cancel(run.id)
                queuedSessionStarter.startNextQueued()
                return@launch
            }
            val frames: List<SessionFrame> = json.decodeFromString(session.frames)
            if (session.skillName == Skills.MERCANTILE) {
                val coinCost = gameData.tradeRoutes.firstOrNull { it.id == session.activityKey }?.coinCost?.toLong() ?: 0L
                if (coinCost > 0) playerRepo.addCoins(coinCost)
            } else {
                playerSessionMaterials(session.skillName, session.activityKey, frames.sumOf { it.kills }, gameData)
                    ?.let { playerRepo.addItems(it) }
            }
            if (session.catalystKey != null && session.catalystQty > 0) {
                playerRepo.addItem(session.catalystKey, session.catalystQty)
            }
            sessionRepo.abandonSession(session.sessionId)
            queuedSessionStarter.startNextQueued()
        }
    }

    fun debugFinishSession() {
        viewModelScope.launch {
            queuedSessionStarter.debugFinishActiveSessionWithRepeats()
        }
    }

    fun snackbarConsumed() = _uiState.update { it.copy(snackbarMessage = null) }
    fun petDialogConsumed() = _uiState.update { it.copy(petFoundName = null) }

    fun bossDurationMinutes(activityKey: String): Int? = gameData.combatBoss(activityKey)?.durationMinutes

    fun prestigeSkill(skillName: String) {
        viewModelScope.launch {
            // The active session is deliberately left running: it completes normally and pays
            // out loot without XP (the eligibility check at collection zeroes it). Only queued
            // actions are evicted — they haven't started and can't start at level 1.
            val evicted = playerRepo.evictQueueForSkill(skillName)
            for (action in evicted) {
                if (action.coinRefund > 0) playerRepo.addCoins(action.coinRefund)
                playerSessionMaterials(action.skillName, action.activityKey, action.qty, gameData)
                    ?.let { playerRepo.addItems(it) }
                if (action.catalystKey != null && action.catalystQty > 0) {
                    playerRepo.addItem(action.catalystKey, action.catalystQty)
                }
            }
            playerRepo.prestigeSkill(skillName)
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Sums qty already committed to the queue for each activityKey under [skillName]. */
    private fun reservedQty(queue: List<QueuedAction>, skillName: String): Map<String, Int> =
        queue.filter { it.skillName == skillName }
             .groupingBy { it.activityKey }
             .fold(0) { acc, a -> acc + a.qty }

    /** Returns (petId, dropChancePerFrame) for gathering skill pets (1/1000 per frame). */
    private fun petDropParams(skillKey: String): Pair<String?, Double> {
        val pet = gameData.pets.values.firstOrNull { it.boostedSkill == skillKey } ?: return null to 0.0
        return pet.id to (1.0 / 1000.0)
    }

    /**
     * Looks up the pet XP boost percentage for [skillKey].
     * Pets store their boosted_skill as a JSON string; we decode inline.
     */
    private fun ashRuneBonusForKey(ashKey: String): Int = when (ashKey) {
        "ashes"         -> 1
        "oak_ashes"     -> 2
        "willow_ashes"  -> 3
        "maple_ashes"   -> 4
        "yew_ashes"     -> 5
        "magic_ashes"   -> 6
        "redwood_ashes" -> 7
        else            -> 0
    }

    private fun computeItemFills(
        itemKey: String,
        questProgress: Map<String, QuestProgress>,
        flags: PlayerFlags,
    ): List<QuestFillSuggestion> {
        val fills = mutableListOf<QuestFillSuggestion>()

        for ((id, quest) in gameData.quests) {
            if (quest.type != "craft") continue
            if (quest.target != itemKey) continue
            val prog = questProgress[id]
            if (prog?.completed == true) continue
            val remaining = quest.amount - (prog?.progress ?: 0)
            if (remaining <= 0) continue
            val prereqDone = quest.requiresPrevious == null ||
                    questProgress[quest.requiresPrevious]?.completed == true
            if (prereqDone) fills += QuestFillSuggestion(GameStrings.questName(context, id, quest.name), remaining)
        }

        val completedIds = questProgress.entries.filter { it.value.completed }.map { it.key }.toSet()
        for ((id, quest) in gameData.guildQuests) {
            if (quest.type != "craft") continue
            if (quest.target != itemKey) continue
            val prog = questProgress[id]
            if (prog?.completed == true) continue
            if (guildRepo.guildLevel(quest.guild, flags.guildDailyTierCounts, completedIds) < quest.guildLevelRequired) continue
            val effectiveAmount = guildRepo.effectiveQuestAmountFromFlags(quest, flags)
            val remaining = effectiveAmount - (prog?.progress ?: 0)
            if (remaining > 0) fills += QuestFillSuggestion(GameStrings.questName(context, id, quest.name), remaining)
        }

        for (daily in dailyQuestRepo.getActiveDailyQuests(flags)) {
            if (daily.claimed) continue
            if (daily.template.type != "craft") continue
            if (daily.template.target != itemKey) continue
            val remaining = daily.template.amount - daily.progress
            if (remaining > 0) fills += QuestFillSuggestion(context.withAppLocale().getString(R.string.quest_fill_daily), remaining)
        }

        for (weekly in weeklyQuestRepo.getActiveWeeklyQuests(flags)) {
            if (weekly.claimed) continue
            if (weekly.template.type != "craft") continue
            if (weekly.template.target != itemKey) continue
            val remaining = weekly.template.amount - weekly.progress
            if (remaining > 0) fills += QuestFillSuggestion(context.withAppLocale().getString(R.string.quest_fill_weekly), remaining)
        }

        val guildPool = gameData.guildDailyPool.associateBy { it.id }
        val activeGuildIds = flags.guildDailyIds.filter { it !in flags.guildDailyClaimed }
        for (id in activeGuildIds) {
            val template = guildPool[id] ?: continue
            if (template.type != "craft") continue
            if (template.target != itemKey) continue
            val progress = flags.guildDailyProgress[id] ?: 0
            val remaining = template.amount - progress
            if (remaining > 0) fills += QuestFillSuggestion(context.withAppLocale().getString(R.string.quest_fill_guild), remaining)
        }

        // Seasonal Event Bounty Board, mirroring CraftingViewModel.computeQuestFills:
        // without it the rune and log sheets showed no chip for craft bounties (issue #1732).
        seasonalEventRepo.activeEvent()?.let { event ->
            for (bounty in seasonalEventRepo.getActiveBounties(flags)) {
                val task = bounty.task
                if (task.type != "craft" || task.target != itemKey) continue
                val remaining = task.amount - bounty.progress
                if (remaining > 0)
                    fills += QuestFillSuggestion(GameStrings.seasonalEventName(context, event.id, event.displayName), remaining)
            }
        }

        return fills.sortedBy { it.qty }
    }

    private fun computePrayerFills(
        questProgress: Map<String, QuestProgress>,
        flags: PlayerFlags,
    ): List<QuestFillSuggestion> {
        val fills = mutableListOf<QuestFillSuggestion>()

        for ((id, quest) in gameData.quests) {
            if (quest.type != "prayer") continue
            val prog = questProgress[id]
            if (prog?.completed == true) continue
            val remaining = quest.amount - (prog?.progress ?: 0)
            if (remaining <= 0) continue
            val prereqDone = quest.requiresPrevious == null ||
                    questProgress[quest.requiresPrevious]?.completed == true
            if (prereqDone) fills += QuestFillSuggestion(GameStrings.questName(context, id, quest.name), remaining)
        }

        val completedIds = questProgress.entries.filter { it.value.completed }.map { it.key }.toSet()
        for ((id, quest) in gameData.guildQuests) {
            if (quest.type != "prayer") continue
            val prog = questProgress[id]
            if (prog?.completed == true) continue
            if (guildRepo.guildLevel(quest.guild, flags.guildDailyTierCounts, completedIds) < quest.guildLevelRequired) continue
            val effectiveAmount = guildRepo.effectiveQuestAmountFromFlags(quest, flags)
            val remaining = effectiveAmount - (prog?.progress ?: 0)
            if (remaining > 0) fills += QuestFillSuggestion(GameStrings.questName(context, id, quest.name), remaining)
        }

        for (daily in dailyQuestRepo.getActiveDailyQuests(flags)) {
            if (daily.claimed) continue
            if (daily.template.type != "prayer") continue
            val remaining = daily.template.amount - daily.progress
            if (remaining > 0) fills += QuestFillSuggestion(context.withAppLocale().getString(R.string.quest_fill_daily), remaining)
        }

        for (weekly in weeklyQuestRepo.getActiveWeeklyQuests(flags)) {
            if (weekly.claimed) continue
            if (weekly.template.type != "prayer") continue
            val remaining = weekly.template.amount - weekly.progress
            if (remaining > 0) fills += QuestFillSuggestion(context.withAppLocale().getString(R.string.quest_fill_weekly), remaining)
        }

        val guildPool = gameData.guildDailyPool.associateBy { it.id }
        val activeGuildIds = flags.guildDailyIds.filter { it !in flags.guildDailyClaimed }
        for (id in activeGuildIds) {
            val template = guildPool[id] ?: continue
            if (template.type != "prayer") continue
            val progress = flags.guildDailyProgress[id] ?: 0
            val remaining = template.amount - progress
            if (remaining > 0) fills += QuestFillSuggestion(context.withAppLocale().getString(R.string.quest_fill_guild), remaining)
        }

        return fills.sortedBy { it.qty }
    }

    /** Guilds whose key doubles as a Skills-screen skill key (combat guilds are keyed by style, not skill). */
    private val skillGuilds = listOf(
        Skills.MINING, Skills.FISHING, Skills.WOODCUTTING, Skills.FARMING, Skills.THIEVING,
        Skills.FIREMAKING, Skills.AGILITY, Skills.SMITHING, Skills.COOKING, Skills.FLETCHING,
        Skills.CRAFTING, Skills.RUNECRAFTING, Skills.HERBLORE, Skills.CONSTRUCTION,
        Skills.ENCHANTING, Skills.PRAYER, Skills.MERCANTILE, Skills.SLAYER,
    )

    private fun computeSheetQuests(
        questProgress: List<QuestProgress>,
        flags: PlayerFlags,
        skillLevels: Map<String, Int>,
        inventory: Map<String, Int> = emptyMap(),
    ): Map<String, List<SheetQuestSummary>> {
        fun meetsLevel(type: String, skill: String, target: String): Boolean =
            (skillLevels[skill] ?: 1) >= sheetQuestLevelRequired(type, skill, target)
        val completedIds = questProgress.filter { it.completed }.map { it.questId }.toSet()
        val result = mutableMapOf<String, MutableList<SheetQuestSummary>>()
        for (guild in skillGuilds) {
            // Dailies only exist for unlocked guilds, so an empty list also covers the locked case.
            val dailies = guildRepo.getGuildDailiesWithProgress(guild, flags)
            if (dailies.isEmpty()) continue
            val level = guildRepo.guildLevel(guild, flags.guildDailyTierCounts, completedIds)
            val maxed = level >= GuildRepository.DAILIES_REQUIRED_PER_TIER.size
            result.getOrPut(guild) { mutableListOf() } += dailies.map { daily ->
                SheetQuestSummary(
                    questId    = daily.template.id,
                    questName  = daily.template.name,
                    guild      = guild,
                    type       = daily.template.type,
                    target     = daily.template.target,
                    progress   = daily.progress.coerceAtMost(daily.template.amount),
                    amount     = daily.template.amount,
                    claimed    = daily.claimed,
                    source     = SheetQuestSource.GUILD,
                    guildMaxed = maxed,
                    meetsLevel = meetsLevel(daily.template.type, guild, daily.template.target),
                )
            }
        }
        for (dq in dailyQuestRepo.getActiveDailyQuests(flags)) {
            val skill = dq.template.skill
            if (skill !in skillGuilds) continue
            result.getOrPut(skill) { mutableListOf() } += SheetQuestSummary(
                questId     = dq.template.id,
                questName   = dq.template.displayName,
                guild       = skill,
                type        = dq.template.type,
                target      = dq.template.target,
                progress    = dq.progress.coerceAtMost(dq.template.amount),
                amount      = dq.template.amount,
                claimed     = dq.claimed,
                source      = SheetQuestSource.DAILY,
                description = dq.template.description,
                meetsLevel  = meetsLevel(dq.template.type, skill, dq.template.target),
            )
        }
        for (wq in weeklyQuestRepo.getActiveWeeklyQuests(flags)) {
            val skill = wq.template.skill
            if (skill !in skillGuilds) continue
            result.getOrPut(skill) { mutableListOf() } += SheetQuestSummary(
                questId     = wq.template.id,
                questName   = wq.template.displayName,
                guild       = skill,
                type        = wq.template.type,
                target      = wq.template.target,
                progress    = wq.progress.coerceAtMost(wq.template.amount),
                amount      = wq.template.amount,
                claimed     = wq.claimed,
                source      = SheetQuestSource.WEEKLY,
                description = wq.template.description,
                meetsLevel  = meetsLevel(wq.template.type, skill, wq.template.target),
            )
        }
        for (bounty in seasonalEventRepo.getActiveBounties(flags, inventory)) {
            val task = bounty.task
            val skill = task.skill ?: continue
            if (skill !in skillGuilds) continue
            result.getOrPut(skill) { mutableListOf() } += SheetQuestSummary(
                questId     = task.id,
                questName   = task.displayName,
                guild       = skill,
                type        = task.type,
                target      = task.target,
                progress    = bounty.progress,
                amount      = task.amount,
                claimed     = false,
                source      = SheetQuestSource.SEASONAL,
                description = task.hint,
                meetsLevel  = meetsLevel(task.type, skill, task.target),
            )
        }
        return result
    }

    /**
     * Queues a session working toward [daily] from the sheet's quick-add button.
     * Returns false for daily types with no direct session mapping (farming, prayer,
     * trade); craft-guild dailies are routed through CraftingViewModel instead.
     */
    fun queueDailySession(daily: SheetQuestSummary): Boolean {
        // Guild dailies can outlive the level that rolled them (prestige resets the
        // skill), so re-check the activity requirement here (issue #1563).
        val level = uiState.value.skillLevels[daily.guild] ?: 1
        if (sheetQuestLevelRequired(daily.type, daily.guild, daily.target) > level) return false
        val remaining = (daily.amount - daily.progress).coerceAtLeast(1)
        when {
            daily.type == "gather" && daily.guild == Skills.MINING      -> startMiningSession(daily.target)
            daily.type == "gather" && daily.guild == Skills.WOODCUTTING -> {
                // Woodcutting gather quests target the log item, not the tree activity.
                val treeKey = gameData.trees.entries.firstOrNull { it.value.logName == daily.target }?.key
                    ?: return false
                startWoodcuttingSession(treeKey)
            }
            daily.type == "gather" && daily.guild == Skills.FISHING     -> startFishingSession(daily.target)
            daily.type == "pickpocket"                                  -> startThievingSession(daily.target)
            daily.type == "sessions" && daily.guild == Skills.AGILITY   -> {
                // Progress only counts on the quest's own course (recordGuildSessions
                // matches target), so queue that course, not the best unlocked one.
                if (daily.target !in gameData.agilityCourses) return false
                startAgilitySession(daily.target, remaining)
            }
            daily.type == "craft" && daily.guild == Skills.RUNECRAFTING -> startRunecraftingSession(daily.target, remaining)
            daily.type == "craft" && daily.guild == Skills.FIREMAKING   -> {
                val logKey = daily.target.replace("ashes", "log")
                val owned  = uiState.value.inventory[logKey] ?: 0
                if (owned <= 0) {
                    _uiState.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.skill_not_enough_materials)) }
                    return true
                }
                startFiremakingSession(logKey, minOf(remaining, owned))
            }
            else -> return false
        }
        return true
    }

    /**
     * Level needed in [guild] for the activity the quick-add "+" maps [type]/[target] to.
     * Craft-guild recipes are gated in CraftingViewModel.queueCraftForDaily instead.
     */
    private fun sheetQuestLevelRequired(type: String, guild: String, target: String): Int = when {
        (type == "gather" || type == "turn_in") && guild == Skills.MINING      -> gameData.ores[target]?.levelRequired
        (type == "gather" || type == "turn_in") && guild == Skills.WOODCUTTING -> gameData.trees.values.firstOrNull { it.logName == target }?.levelRequired
        (type == "gather" || type == "turn_in") && guild == Skills.FISHING     -> gameData.fish[target]?.levelRequired
        (type == "gather" || type == "turn_in") && guild == Skills.FARMING     -> gameData.crops[target]?.levelRequired
        type == "pickpocket"                            -> gameData.thievingNpcs[target]?.levelRequired
        type == "sessions" && guild == Skills.AGILITY   -> gameData.agilityCourses[target]?.levelRequired
        type == "craft" && guild == Skills.RUNECRAFTING -> gameData.runes[target]?.levelRequired
        type == "craft" && guild == Skills.FIREMAKING   -> gameData.logs[target.replace("ashes", "log")]?.levelRequired
        else -> null
    } ?: 1

    private fun computeActiveQuests(
        questProgress: List<QuestProgress>,
        flags: PlayerFlags,
        inventory: Map<String, Int>,
    ): Map<String, List<QuestIndicator>> {
        val result = mutableMapOf<String, MutableList<QuestIndicator>>()
        val progressById = questProgress.associateBy { it.questId }

        val activeDailies = dailyQuestRepo.getActiveDailyQuests(flags).filter { !it.claimed }
        val activeWeeklies = weeklyQuestRepo.getActiveWeeklyQuests(flags).filter { !it.claimed }
        val guildPool = gameData.guildDailyPool.associateBy { it.id }
        val activeGuildDailyIds = flags.guildDailyIds.filter { it !in flags.guildDailyClaimed }
        val completedIds = progressById.entries.filter { it.value.completed }.map { it.key }.toSet()

        fun addIndicator(key: String, skill: String, category: QuestCategory, remaining: Int, questId: String, customEmoji: String? = null) {
            val isCompletable = when (skill) {
                Skills.RUNECRAFTING -> {
                    val rune = gameData.runes[key]
                    val cost = rune?.essenceCost ?: 1
                    val essence = inventory["rune_essence"] ?: 0
                    (essence / cost) >= remaining
                }
                Skills.FIREMAKING -> {
                    val logKey = when (key) {
                        "ashes" -> "log"
                        "oak_ashes" -> "oak_log"
                        "willow_ashes" -> "willow_log"
                        "maple_ashes" -> "maple_log"
                        "yew_ashes" -> "yew_log"
                        "magic_ashes" -> "magic_log"
                        "redwood_ashes" -> "redwood_log"
                        else -> key
                    }
                    val logs = inventory[logKey] ?: 0
                    logs >= remaining
                }
                Skills.PRAYER -> {
                    val bones = inventory[key] ?: 0
                    bones >= remaining
                }
                else -> true
            }
            // Prefixed by skill: some item keys (e.g. "ashes") are shared between skills
            // (Firemaking byproduct vs. Prayer buriable), and would otherwise leak
            // indicators across their sheets (issue #1014).
            result.getOrPut("$skill:$key") { mutableListOf() }.add(QuestIndicator(category, isCompletable, questId, customEmoji))
        }

        fun checkAndAdd(questId: String, questType: String, questSkill: String, questTarget: String, questAmount: Int, questProgressVal: Int, category: QuestCategory) {
            val remaining = questAmount - questProgressVal
            if (remaining <= 0) return

            when (questType) {
                "gather" -> {
                    addIndicator(questTarget, questSkill, category, remaining, questId)
                }
                "gather_any" -> {
                    when (questSkill) {
                        Skills.MINING -> gameData.ores.keys.forEach { addIndicator(it, questSkill, category, remaining, questId) }
                        Skills.WOODCUTTING -> gameData.trees.keys.forEach { addIndicator(it, questSkill, category, remaining, questId) }
                        Skills.FISHING -> gameData.fish.keys.forEach { addIndicator(it, questSkill, category, remaining, questId) }
                    }
                }
                "pickpocket" -> {
                    addIndicator(questTarget, questSkill, category, remaining, questId)
                }
                "pickpocket_any" -> {
                    gameData.thievingNpcs.keys.forEach { addIndicator(it, questSkill, category, remaining, questId) }
                }
                "sessions" -> {
                    if (questSkill == Skills.AGILITY) {
                        addIndicator(questTarget, questSkill, category, remaining, questId)
                    }
                }
                "burn" -> {
                    val logToAsh = mapOf(
                        "log" to "ashes", "oak_log" to "oak_ashes", "willow_log" to "willow_ashes",
                        "maple_log" to "maple_ashes", "yew_log" to "yew_ashes",
                        "magic_log" to "magic_ashes", "redwood_log" to "redwood_ashes"
                    )
                    val ashKey = logToAsh[questTarget] ?: questTarget
                    addIndicator(ashKey, questSkill, category, remaining, questId)
                }
                "burn_any" -> {
                    if (questSkill == Skills.FIREMAKING) {
                        gameData.logs.keys.forEach { logKey ->
                            val logToAsh = mapOf(
                                "log" to "ashes", "oak_log" to "oak_ashes", "willow_log" to "willow_ashes",
                                "maple_log" to "maple_ashes", "yew_log" to "yew_ashes",
                                "magic_log" to "magic_ashes", "redwood_log" to "redwood_ashes"
                            )
                            val ashKey = logToAsh[logKey] ?: logKey
                            addIndicator(ashKey, questSkill, category, remaining, questId)
                        }
                    }
                }
                "craft" -> {
                    // Only Runecrafting/Firemaking have per-activity sheets on this screen;
                    // the other crafting skills' indicators exist solely to feed the skill-row
                    // icons (timedQuestsBySkill), which no sheet key collides with (issue #1408).
                    addIndicator(questTarget, questSkill, category, remaining, questId)
                }
                "craft_any" -> {
                    if (questSkill == Skills.RUNECRAFTING) {
                        gameData.runes.keys.forEach { addIndicator(it, questSkill, category, remaining, questId) }
                    } else {
                        addIndicator(questTarget.ifBlank { "any" }, questSkill, category, remaining, questId)
                    }
                }
                "prayer" -> {
                    if (questSkill == Skills.PRAYER) {
                        // Burial progress never filters by the quest's target (recordBuried,
                        // recordGuildPrayer, applyDailyPrayer), so every bone qualifies and the
                        // indicator must match (issue #1385). Ashes give Prayer XP but never
                        // count toward prayer quests (issue #1207).
                        gameData.bones.filterValues { !it.isAsh }.keys
                            .forEach { addIndicator(it, questSkill, category, remaining, questId) }
                    }
                }
                "trade" -> {
                    if (questSkill == Skills.MERCANTILE) {
                        addIndicator(questTarget, questSkill, category, remaining, questId)
                    }
                }
                "earn_coins" -> {
                    if (questSkill == Skills.MERCANTILE) {
                        addIndicator("coins", questSkill, category, remaining, questId)
                    }
                }
                "slayer_task", "slayer_kill" -> {
                    addIndicator("any", Skills.SLAYER, category, remaining, questId)
                }
            }
        }

        for ((id, quest) in gameData.quests) {
            val prog = progressById[id]
            if (prog?.completed == true) continue
            val prereqDone = quest.requiresPrevious == null ||
                    progressById[quest.requiresPrevious]?.completed == true
            if (!prereqDone) continue

            checkAndAdd(id, quest.type, quest.skill, quest.target, quest.amount, prog?.progress ?: 0, QuestCategory.MAIN)
        }

        for ((id, quest) in gameData.guildQuests) {
            val prog = progressById[id]
            if (prog?.completed == true) continue
            if (guildRepo.guildLevel(quest.guild, flags.guildDailyTierCounts, completedIds) < quest.guildLevelRequired) continue

            val effectiveAmount = guildRepo.effectiveQuestAmountFromFlags(quest, flags)
            checkAndAdd(id, quest.type, quest.guild, quest.target, effectiveAmount, prog?.progress ?: 0, QuestCategory.GUILD)
        }

        for (daily in activeDailies) {
            checkAndAdd(daily.template.id, daily.template.type, daily.template.skill, daily.template.target, daily.template.amount, daily.progress, QuestCategory.DAILY)
        }

        for (weekly in activeWeeklies) {
            checkAndAdd(weekly.template.id, weekly.template.type, weekly.template.skill, weekly.template.target, weekly.template.amount, weekly.progress, QuestCategory.WEEKLY)
        }

        for (id in activeGuildDailyIds) {
            val template = guildPool[id] ?: continue
            val progress = flags.guildDailyProgress[id] ?: 0
            checkAndAdd(id, template.type, template.guild, template.target, template.amount, progress, QuestCategory.GUILD_DAILY)
        }

        // Seasonal Event Bounties
        if (flags.showSeasonalEvents) {
            val eventEmoji = seasonalEventRepo.activeEvent()?.iconEmoji ?: QuestCategory.SEASONAL.emoji
            for (bounty in seasonalEventRepo.getActiveBounties(flags, inventory)) {
                val task = bounty.task
                val remaining = task.amount - bounty.progress
                if (remaining <= 0) continue
                val skill = task.skill ?: continue
                when (task.type) {
                    "gather", "craft" -> {
                        addIndicator(task.target, skill, QuestCategory.SEASONAL, remaining, task.id, eventEmoji)
                    }
                    "turn_in" -> {
                        val isCompletable = (inventory[task.target] ?: 0) >= task.amount
                        result.getOrPut("$skill:${task.target}") { mutableListOf() }
                            .add(QuestIndicator(QuestCategory.SEASONAL, isCompletable, task.id, eventEmoji))
                    }
                }
            }
        }

        return result
    }

    private fun petBoostFor(petsJson: String, skillKey: String, ironman: Boolean = false): Int {
        val pets = try {
            json.decodeFromString<List<OwnedPet>>(petsJson)
        } catch (_: Exception) {
            return 0
        }
        return PetBattle.boostingPets(pets, ironman).sumOf { pet ->
            val pd = gameData.pets[pet.id]
            if (pd != null && (pd.boostedSkill == skillKey || pd.boostedSkill == "all")) PetBattle.boostPercent(pd.boostPercent, pet.xp) else 0
        }
    }

    private fun applyQtyPreservation(totalQty: Int, saveChance: Float): Int {
        if (saveChance <= 0f) return totalQty
        var toConsume = 0
        for (u in 0 until totalQty) {
            if (Random.nextFloat() >= saveChance) toConsume++
        }
        return toConsume
    }
}

/** XP progress fraction (0.0–1.0) for display in XP bars. */
fun xpProgressFraction(xp: Long): Float = XpTable.progressFraction(xp)

/** Formatted level string for display. */
fun levelDisplay(xp: Long): Int = XpTable.levelForXp(xp)

/** XP needed to reach the next level, or 0 if already at max level. */
fun xpToNextLevel(xp: Long): Long = XpTable.xpToNextLevel(xp)

/** Total XP required for the next level (absolute threshold). */
fun nextLevelThreshold(xp: Long): Long = XpTable.nextLevelThreshold(xp)

/**
 * Blessing XP percent for skill rows: ironman and isle sessions run at base
 * rates (issue #1941). Mirrors the `xpBonusMult` guard.
 */
internal fun blessingXpPercent(isIronman: Boolean, isIsle: Boolean, churchMult: Float): Int =
    if (isIronman || isIsle) 0 else ((churchMult - 1) * 100).roundToInt()

/**
 * Mainland queue-estimate chain for batch skills (firemaking/prayer/runecrafting/
 * thieving, issue #2056): base * queue chain * prestige * sigils. Batch estimates
 * must bake the same sigil mult the payout applies (`PlayerRepository` sigils
 * xpMult), like gathering estimates already do. Isle stays at base rates: callers
 * pass 1.0 mults under the isle guard.
 */
internal fun batchQueueEstimate(baseXp: Double, xpQueueMult: Double, prestigeMult: Double, sigilMult: Double): Long =
    (baseXp * xpQueueMult * prestigeMult * sigilMult).toLong()

/** XP still needed to reach level 99 (the level cap), or 0 if already there. */
fun xpToMaxLevel(xp: Long): Long = (XpTable.xpForLevel(99) - xp).coerceAtLeast(0L)
