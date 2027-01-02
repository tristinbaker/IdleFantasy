package com.fantasyidler.ui.viewmodel

import com.fantasyidler.data.json.TradeRouteData

import com.fantasyidler.simulator.PetBattle
import com.fantasyidler.util.withAppLocale

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fantasyidler.BuildConfig
import com.fantasyidler.R
import com.fantasyidler.data.json.BlessingData
import com.fantasyidler.data.json.PetData
import com.fantasyidler.data.json.EquipmentData
import com.fantasyidler.data.model.BlueprintStep
import com.fantasyidler.data.model.BlueprintRun
import com.fantasyidler.data.model.Blueprints
import com.fantasyidler.data.model.RepeatStopped
import com.fantasyidler.data.model.HardMode
import com.fantasyidler.data.model.DungeonRunStats
import com.fantasyidler.data.model.ElderContent
import com.fantasyidler.data.model.HiredWorker
import com.fantasyidler.data.model.OwnedPet
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.data.model.QueuedAction
import com.fantasyidler.data.model.SessionFrame
import com.fantasyidler.data.model.SkillSession
import com.fantasyidler.data.model.SigilStones
import com.fantasyidler.data.model.Skills
import com.fantasyidler.repository.BlueprintRepository
import com.fantasyidler.repository.PetArenaCollectResult
import com.fantasyidler.repository.PetArenaRepository
import com.fantasyidler.repository.SiegeCollectResult
import com.fantasyidler.repository.SiegeRepository
import com.fantasyidler.repository.BoostRepository
import com.fantasyidler.repository.ChurchRepository
import com.fantasyidler.repository.FarmingRepository
import com.fantasyidler.repository.GameDataRepository
import com.fantasyidler.repository.GuildRepository
import com.fantasyidler.repository.MonumentRepository
import com.fantasyidler.repository.PlayerRepository
import com.fantasyidler.repository.predictionXpMult
import com.fantasyidler.repository.isleFramesXp
import com.fantasyidler.simulator.PrestigeBoosts
import com.fantasyidler.repository.QuestRepository
import com.fantasyidler.repository.QueuedSessionStarter
import com.fantasyidler.repository.queuedQueueEntryDurationMs
import com.fantasyidler.repository.SeasonalEventRepository
import com.fantasyidler.repository.SessionRepository
import com.fantasyidler.repository.SlayerRepository
import com.fantasyidler.repository.SaveSlotRepository
import com.fantasyidler.repository.StoryRepository
import com.fantasyidler.repository.TitleRepository
import com.fantasyidler.repository.TownRepository
import com.fantasyidler.data.model.EquipSlot
import com.fantasyidler.data.model.Player
import com.fantasyidler.data.model.RecentSession
import com.fantasyidler.repository.WorkerQueuedSessionStarter
import com.fantasyidler.repository.resolveCapeMultiplier
import com.fantasyidler.repository.blessingPrayerCapeMult
import com.fantasyidler.simulator.SkillSimulator
import com.fantasyidler.simulator.TowerScaling
import kotlin.math.roundToInt
import com.fantasyidler.ui.screen.UNLOCK_TOLERANCE
import com.fantasyidler.util.GameStrings
import com.fantasyidler.util.craftDurationEfficiency
import com.fantasyidler.util.formatXp
import com.fantasyidler.util.singleBatchItems
import com.fantasyidler.util.toTitleCase
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import javax.inject.Inject

/** Summary of the currently active Seasonal Event, shown as a row on the Home screen. Null between events. */
data class SeasonalEventSummary(
    val id: String,
    val displayName: String,
    val tokens: Int,
    val goal: Int,
    val endMs: Long,
    val bannerIcon: String? = null,
)

private val COMBAT_CAPE_SKILLS = setOf(
    "attack", "strength", "defense", "ranged", "magic", "hp",
    "warriors", "archers", "mages",
)

/** Which combat XP stat(s) each combat/guild cape's percentage bonus applies to. */
private val CAPE_SKILL_TO_COMBAT_STATS: Map<String, Set<String>> = mapOf(
    "attack"   to setOf(Skills.ATTACK),
    "strength" to setOf(Skills.STRENGTH),
    "defense"  to setOf(Skills.DEFENSE),
    "ranged"   to setOf(Skills.RANGED),
    "magic"    to setOf(Skills.MAGIC),
    "hp"       to setOf(Skills.HITPOINTS),
    "warriors" to setOf(Skills.ATTACK, Skills.STRENGTH, Skills.DEFENSE),
    "archers"  to setOf(Skills.RANGED),
    "mages"    to setOf(Skills.MAGIC),
)

/**
 * True when a completed session is unambiguously an Elder Isle session, derived from the
 * activity key rather than the `isElderSession` DB flag. Isle activity keys (Coastal Run,
 * Mythrite Ore, elder recipes, isle dungeons, etc.) can't be reached from the mainland,
 * so the key itself is authoritative. This backstops any code path that failed to stamp
 * `session.isElderSession = true` at start time — reports of "no isle XP" in v1.15.3
 * indicate the flag can silently end up false despite the session being isle-side.
 */
private fun sessionIsIsleByActivity(session: SkillSession): Boolean {
    val key = session.activityKey
    return when (session.skillName) {
        Skills.MINING       -> key in ElderContent.ORES
        Skills.WOODCUTTING  -> key in ElderContent.TREES
        Skills.FISHING      -> key in ElderContent.FISH
        Skills.SMITHING     -> key in ElderContent.SMITHING_RECIPES
        Skills.COOKING      -> key in ElderContent.COOKING_RECIPES
        Skills.AGILITY      -> key in ElderContent.AGILITY_COURSES
        "combat"            -> key in ISLE_DUNGEON_KEYS
        "boss"              -> key in ISLE_BOSS_KEYS
        else                -> false
    }
}
private val ISLE_DUNGEON_KEYS = setOf("beach_and_cliffs", "ancient_forest", "volcano_peak", "abyssal_depths")
private val ISLE_BOSS_KEYS    = setOf("last_elder")

private fun applyCombatCapeBonus(xpPerSkill: MutableMap<String, Long>, capeSkill: String?, capeBonus: Float) {
    if (capeSkill == null || capeBonus <= 0f) return
    val boostedStats = CAPE_SKILL_TO_COMBAT_STATS[capeSkill] ?: return
    for (stat in boostedStats) {
        xpPerSkill[stat]?.let { xpPerSkill[stat] = (it * (1.0 + capeBonus)).toLong() }
    }
}

// ---------------------------------------------------------------------------
// Session summary shown in the collect dialog
// ---------------------------------------------------------------------------

/**
 * Splits a multiplied coin total into blessing and pet portions (issue #1941).
 * The summed parts always equal the displayed total.
 */
internal fun splitCoinBonus(combined: Long, blessingMult: Float, petMult: Float): Pair<Long, Long> {
    val total = (combined.toDouble() * (blessingMult * petMult)).toLong()
    val blessing = (combined.toDouble() * blessingMult).toLong() - combined
    return blessing to (total - combined - blessing)
}

/**
 * Collect dialog display math split by provenance (issue #2057).
 * `totalXp` is the stored pre-blessing amount for one skill, `isleXp` the
 * isle portion of it (0 for pure mainland). Mainland keeps boost+church; the
 * isle portion is already the granted amount (elder scaling and Sapphires
 * baked in by the payout) and takes neither boost nor church.
 * Returns (displayValue, churchBonus).
 */
internal fun collectSkillDisplayXp(
    totalXp: Long,
    isleXp: Long,
    boostFactor: Long,
    churchMult: Float,
): Pair<Long, Long> {
    val isle = isleXp.coerceIn(0L, totalXp)
    val mainland = totalXp - isle
    val mainlandBase = mainland * boostFactor
    val mainlandDisplay = (mainlandBase.toDouble() * churchMult).toLong()
    val display = mainlandDisplay + isle
    val bonus = (mainlandDisplay - mainlandBase).coerceAtLeast(0L)
    return display to bonus
}

data class SessionSummary(
    val title: String,
    /** Real time the collected sessions took, in ms. */
    val durationMs: Long = 0L,
    val died: Boolean = false,
    /** Skill name → "+X XP" label — for multi-skill sessions (combat). */
    val xpLines: List<Pair<String, String>> = emptyList(),
    /** Single XP label for single-skill sessions (gathering/crafting/prayer). */
    val totalXpLabel: String = "",
    /** Item display name → "×qty" label */
    val itemLines: List<Pair<String, String>> = emptyList(),
    val coinsGained: Long = 0L,
    /** Enemy display name → "×kills" label — combat only */
    val killLines: List<Pair<String, String>> = emptyList(),
    /** Food display name → "×qty" label — combat only */
    val foodConsumedLines: List<Pair<String, String>> = emptyList(),
    /** Arrow display name → "×qty" label — ranged combat only */
    val arrowsConsumedLines: List<Pair<String, String>> = emptyList(),
    /** Arrow display name → "+qty" label — ranged combat only */
    val arrowsReclaimedLines: List<Pair<String, String>> = emptyList(),
    /** Rune display name → "×qty" label — magic combat only */
    val runesConsumedLines: List<Pair<String, String>> = emptyList(),
    /** Rune display name → "+qty" label — magic combat only */
    val runesReclaimedLines: List<Pair<String, String>> = emptyList(),
    /** Bone type display name + count per type — prayer only */
    val boneBuriedLines: List<Pair<String, String>> = emptyList(),
    /** Whether any 2× XP boost was active during this session. */
    val boostWasActive: Boolean = false,
    /** Per-row 2x-boost factor (1, 2, or 4: purchased and prestige boosts stack) — parallel to xpLines. */
    val xpLineBoostFactors: List<Long> = emptyList(),
    /** 2x-boost factor for the single-skill totalXpLabel case. */
    val totalXpBoostFactor: Long = 1L,
    /** Per-row XP bonus from active prayer blessing — parallel to xpLines, 0 if no blessing. */
    val xpLineBonuses: List<Long> = emptyList(),
    /** Per-row total XP (after boost + blessing) as Long — parallel to xpLines, for breakdown display. */
    val xpLineValues: List<Long> = emptyList(),
    /** XP bonus for the single-skill totalXpLabel case — 0 if no blessing. */
    val totalXpLabelBonus: Long = 0L,
    /** Total XP for the single-skill totalXpLabel case as Long — for breakdown display. */
    val totalXpValue: Long = 0L,
    /** Extra coins granted by active prayer blessing — 0 if no blessing. */
    val coinBlessingBonus: Long = 0L,
    /** Extra coins granted by the Golden Goose pet — 0 if no pet bonus. */
    val coinPetBonus: Long = 0L,
    /** Expedition: highlighted lore note lines found during the session. */
    val noteLines: List<String> = emptyList(),
    /** Expedition: set when this collect triggered a new combat dungeon unlock. */
    val unlockMessage: String? = null,
    val rareItems: Set<String> = emptySet(),
)

data class HomeUiState(
    val isLoading: Boolean = true,
    /** The player's running or paused blueprint run, shown above the session card. */
    val blueprintRun: BlueprintRun? = null,
    /** True while collectSession() is processing a batch; guards against double-collecting on repeat taps. */
    val isCollecting: Boolean = false,
    val coins: Long = 0L,
    val skillLevels: Map<String, Int> = emptyMap(),
    val skillXp: Map<String, Long> = emptyMap(),
    val activeSession: SkillSession? = null,
    val pendingCollectCount: Int = 0,
    val snackbarMessage: String? = null,
    /** Non-null when a new pet was found; drives the pet-found dialog. Consumed by the UI. */
    val petFoundName: String? = null,
    val sessionSummary: SessionSummary? = null,
    val characterSetupDone: Boolean = false,
    val characterName: String = "",
    val characterRace: String = "",
    val characterSkinTone: Int = 1,
    val characterHairStyle: Int = 1,
    val characterHairColor: String = "a",
    val characterEyeStyle: Int = 1,
    val characterBeardStyle: Int = 0,
    val characterBeardColor: String = "a",
    /** Tower summit reached: the character sprite wears the crown. */
    val characterHat: String? = null,
    val showCharacterViewer: Boolean = true,
    val showStatsBar: Boolean = true,
    val showSessionEndTime: Boolean = true,
    val equippedTitle: String? = null,
    /** Resolved, localized title name (e.g. "Master Smith"), or null if none equipped. */
    val titleName: String? = null,
    val sessionQueue: List<QueuedAction> = emptyList(),
    val maxQueueSize: Int = 3,
    /** Highest Tower floor already cleared; used to preview upcoming queued floor numbers live. */
    val towerCurrentFloor: Int = 0,
    val showWhatsNew: Boolean = false,
    /** Epoch ms when the last queued task will finish; 0 if queue is empty. */
    val queueEndsAt: Long = 0L,
    val workerSession: SkillSession? = null,
    val workerSession2: SkillSession? = null,
    val workerPendingCollect1: Boolean = false,
    val workerPendingCollect2: Boolean = false,
    val hiredWorker: HiredWorker? = null,
    val hiredWorker2: HiredWorker? = null,
    val workerQueue: List<QueuedAction> = emptyList(),
    val workerQueue2: List<QueuedAction> = emptyList(),
    val workerSummary: SessionSummary? = null,
    val activeBlessingKey: String = "",
    val allBlessings: List<BlessingData> = emptyList(),
    val prayerCapeMult: Float = 1f,
    val activeBlessingRemainingMs: Long = 0L,
    /** True when the Grand Monument's once-a-day touch is unlocked and unclaimed today. */
    val monumentTouchAvailable: Boolean = false,
    val showMonumentTouchIndicator: Boolean = true,
    val xpBoostRemainingMs: Long = 0L,
    /** Skill → remaining ms for active post-prestige 48h boosts (earned, so shown for ironmen too). */
    val prestigeBoostsRemainingMs: Map<String, Long> = emptyMap(),
    val ironman: Boolean = false,
    val recentSessions: List<RecentSession> = emptyList(),
    val showRecentActivityLog: Boolean = true,
    val compactNumbers: Boolean = false,
    val showJournalButton: Boolean = true,
    /** Show the top-bar character switch button; hidden with a single character to not confuse new players. */
    val showCharacterSwitch: Boolean = false,
    val showSeasonalEvents: Boolean = true,
    val collapsibleTownGrid: Boolean = true,
    val elderIsleUnlocked: Boolean = false,
    val onElderIsle: Boolean = false,
    /** True once the Dock town-building is at tier 1+. Shows the Set Sail button on the
     *  mainland Home tab even before the Sea Serpent is defeated, so the sail-blocked
     *  message can guide the player to the boss fight. */
    val dockBuilt: Boolean = false,
    /** True until the player dismisses the first-arrival welcome splash on Elder Isle. */
    val showIsleWelcome: Boolean = false,
    /** Snapshot of the player's shared inventory. Exposed for isle Home stat chips. */
    val inventory: Map<String, Int> = emptyMap(),
    /** Per-dungeon completed-run counts. Isle Quests tab uses this for quest-chain progress. */
    val dungeonRuns: Map<String, Int> = emptyMap(),
    /** Lifetime kills per enemy/boss key. Isle Quests uses this for boss-kill quest checks. */
    val enemyKills: Map<String, Int> = emptyMap(),
    val townGridExpanded: Boolean = true,
    val playerNotes: String = "",
    val journalSheetOpen: Boolean = false,
    /** Total claimable guild quests + dailies across all guilds. Drives the badge on the town menu button. */
    val guildClaimableCount: Int = 0,
    /** The currently active Seasonal Event, or null if no event is running right now. */
    val activeSeasonalEvent: SeasonalEventSummary? = null,
    /** Total XP the active session will grant (single-skill only; 0 for combat/boss/expedition). */
    val activeSessionXpGain: Long = 0L,
    /** Batch totals of the active crafting-type session (empty for gathering/combat sessions). */
    val activeSessionAssignedItems: Map<String, Int> = emptyMap(),
    /** Style the active dungeon or boss session fights with (see [sessionCombatStyle]); null otherwise. */
    val activeSessionCombatStyle: String? = null,
    /** 1-based index of the boss fight currently running within a multi-fight repeat request. 0 = not repeating. */
    val activeBossRepeatIndex: Int = 0,
    /** Total fights requested for the current boss repeat run. */
    val activeBossRepeatTotal: Int = 0,
    /** 1-based index of the dungeon run currently running within a multi-run repeat request. 0 = not repeating. */
    val activeDungeonRepeatIndex: Int = 0,
    /** Total runs requested for the current dungeon repeat run. */
    val activeDungeonRepeatTotal: Int = 0,
    /** Total XP the first worker's active session will grant. */
    val workerSessionXpGain: Long = 0L,
    /** Total XP the second worker's active session will grant. */
    val workerSession2XpGain: Long = 0L,
    /** Total items assigned to the first worker's active batch job (crafting-style sessions only). */
    val workerSessionAssignedItems: Map<String, Int> = emptyMap(),
    /** Total items assigned to the second worker's active batch job (crafting-style sessions only). */
    val workerSession2AssignedItems: Map<String, Int> = emptyMap(),
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val boostRepo: BoostRepository,
    @ApplicationContext private val context: Context,
    private val playerRepo: PlayerRepository,
    private val sessionRepo: SessionRepository,
    private val gameData: GameDataRepository,
    private val questRepo: QuestRepository,
    private val guildRepo: GuildRepository,
    private val townRepo: TownRepository,
    private val queuedSessionStarter: QueuedSessionStarter,
    private val workerStarter: WorkerQueuedSessionStarter,
    private val blueprintRepo: BlueprintRepository,
    private val slayerRepo: SlayerRepository,
    private val monumentRepo: MonumentRepository,
    private val seasonalEventRepo: SeasonalEventRepository,
    private val titleRepo: TitleRepository,
    private val saveSlotRepo: SaveSlotRepository,
    private val storyRepo: StoryRepository,
    private val json: Json,
    private val arenaRepo: PetArenaRepository,
    private val siegeRepo: SiegeRepository,
    private val farmingRepo: FarmingRepository,
) : ViewModel() {

    private val _extra = MutableStateFlow(HomeUiState())

    // Session id to its combat style, so the frames aren't decoded on every player update.
    private var combatStyleCache: Pair<String, String?>? = null

    private fun cachedCombatStyle(session: SkillSession?): String? {
        if (session == null || (session.skillName != "combat" && session.skillName != "boss")) return null
        combatStyleCache?.takeIf { it.first == session.sessionId }?.let { return it.second }
        val style = try {
            sessionCombatStyle(json.decodeFromString<List<SessionFrame>>(session.frames), gameData.equipment)
        } catch (_: Exception) { null }
        combatStyleCache = session.sessionId to style
        return style
    }

    init {
        viewModelScope.launch { sessionRepo.recoverActiveSession(queuedSessionStarter) }
        viewModelScope.launch { sessionRepo.recoverActiveWorkerSession(1, workerStarter) }
        viewModelScope.launch { sessionRepo.recoverActiveWorkerSession(2, workerStarter) }
        viewModelScope.launch {
            sessionRepo.recoverPetArenaSession()
            arenaRepo.advanceQueue()
        }
        viewModelScope.launch {
            sessionRepo.recoverQueuelessSlotSession(SiegeRepository.SIEGE_SLOT)
            siegeRepo.tick()
        }
        viewModelScope.launch { playerRepo.awardMissingCapes() }
        viewModelScope.launch { playerRepo.migratePetsFromInventory(gameData.pets) }
        viewModelScope.launch { playerRepo.ensureCharacterCreatedAt() }
        viewModelScope.launch {
            guildRepo.migrateLegacyGuildReputation()
            // After the migration, so legacy guild rank counts toward the cape backfill.
            guildRepo.backfillMissingGuildCapes()
        }
        viewModelScope.launch { playerRepo.migrateLegacyPrestigePointsIfNeeded() }
        viewModelScope.launch { farmingRepo.fixLegacyHoeing() }
        // A newly started seasonal event re-shows the banner once, so players who hid
        // it still learn the event exists (issue #1650 follow-up).
        viewModelScope.launch {
            val event = seasonalEventRepo.activeEvent() ?: return@launch
            if (playerRepo.getFlags().seasonalBannerReshownEventId != event.id) {
                playerRepo.updateFlagsAtomically {
                    it.copy(showSeasonalEvents = true, seasonalBannerReshownEventId = event.id)
                }
            }
        }
    }

    private data class WorkerFlowData(
        val session1: SkillSession?,
        val session2: SkillSession?,
        val completedCount1: Int,
        val completedCount2: Int,
        val extra: HomeUiState,
    )

    /** The running or finished Pet Arena battle, for its Home card (null = the arena slot is idle). */
    val petArenaSession: StateFlow<PetArenaHomeUi?> = combine(
        sessionRepo.activeWorkerSessionFlow(PetArenaRepository.PET_ARENA_SLOT),
        playerRepo.playerFlow,
    ) { session, player ->
        val flags: PlayerFlags? = player?.let { p -> try { json.decodeFromString<PlayerFlags>(p.flags) } catch (_: Exception) { null } }
        val banked = flags?.petArenaBanked
        if (session == null && banked == null) return@combine null
        val frames: List<SessionFrame> = session?.let { s -> try { json.decodeFromString<List<SessionFrame>>(s.frames) } catch (_: Exception) { null } }.orEmpty()
        var running = 0
        val activityKey = session?.activityKey ?: banked?.lastKey.orEmpty()
        val zoneId = PetArenaRepository.zoneIdOf(activityKey)
        val trainerId = PetArenaRepository.trainerIdOf(activityKey)
        val ultimateId = PetArenaRepository.ultimateIdOf(activityKey)
        PetArenaHomeUi(
            sessionId    = session?.sessionId.orEmpty(),
            zoneId       = zoneId,
            trainerId    = trainerId,
            ultimateId   = ultimateId,
            emoji        = gameData.petArena.ultimate?.takeIf { it.id == ultimateId }?.emoji
                ?: gameData.petArena.trainers.firstOrNull { it.id == trainerId }?.emoji
                ?: gameData.petArena.zones.firstOrNull { it.id == zoneId }?.emoji ?: "🐾",
            startedAt    = session?.startedAt ?: 0L,
            endsAt       = session?.endsAt ?: 0L,
            completed    = session?.completed ?: true,
            winsByMinute = if (session != null) frames.map { running += it.kills; running } else listOf(banked?.wins ?: 0),
            teamEmoji    = flags?.petTeam.orEmpty().mapNotNull { gameData.pets[it]?.emoji },
            queued       = flags?.let { PetArenaRepository.queuedFights(it) } ?: 0,
            banked       = session == null,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** True when a Pet Arena battle has finished and waits to be collected (town card dot). */
    val petArenaReady: StateFlow<Boolean> = petArenaSession
        .map { it?.completed == true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** The Home arena card's countdown reached zero: mark the battle finished even if its alarm was missed. */
    fun onPetArenaExpiredLocally() {
        viewModelScope.launch { arenaRepo.completeIfExpired() }
    }

    fun collectPetArena() {
        viewModelScope.launch {
            petArenaResult.value = saveSlotRepo.collectOrNull { arenaRepo.collect() } ?: return@launch
        }
    }

    fun abandonPetArena() {
        viewModelScope.launch { arenaRepo.abandon() }
    }

    /** The coming warband or the siege under way, for its Home card (null = nothing to show). */
    val siegeHome: StateFlow<SiegeHomeUi?> = combine(
        sessionRepo.activeWorkerSessionFlow(SiegeRepository.SIEGE_SLOT),
        playerRepo.playerFlow,
    ) { session, player ->
        val flags: PlayerFlags = player?.let { p -> try { json.decodeFromString<PlayerFlags>(p.flags) } catch (_: Exception) { null } } ?: return@combine null
        val wb = flags.siegeWarband
        if (session == null && (wb == null || !SiegeRepository.active(flags))) return@combine null
        val factionId = wb?.factionId ?: session?.activityKey?.split(':')?.getOrNull(1) ?: return@combine null
        SiegeHomeUi(
            factionId = factionId,
            emoji     = gameData.siege.factions.firstOrNull { it.id == factionId }?.emoji ?: "🏰",
            threat    = wb?.threat ?: 0,
            warlord   = wb?.warlord == true,
            arrivesAt = wb?.arrivesAt ?: 0L,
            paused    = flags.onElderIsle || wb?.pausedAt != null,
            sessionId = session?.sessionId,
            endsAt    = session?.endsAt ?: 0L,
            completed = session?.completed == true,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** A collected siege waiting on its results dialog. */
    val siegeResult = MutableStateFlow<SiegeCollectResult?>(null)
    fun siegeResultConsumed() { siegeResult.value = null }
    fun collectSiege() { viewModelScope.launch { siegeResult.value = saveSlotRepo.collectOrNull { siegeRepo.collect() } } }
    /** The Home siege card's countdown ran out: start or finish the siege even if its alarm was late. */
    fun onSiegeDue() { viewModelScope.launch { siegeRepo.tick() } }

    /** A collected arena session waiting on its results dialog. */
    val petArenaResult = MutableStateFlow<PetArenaCollectResult?>(null)
    val petEmoji: Map<String, String> = gameData.pets.mapValues { it.value.emoji }
    val petData: Map<String, com.fantasyidler.data.json.PetData> = gameData.pets
    fun petArenaResultConsumed() { petArenaResult.value = null }

    /** The arena results dialog's Battle again, from Home. */
    fun battleAgainPetArena(activityKey: String) {
        petArenaResultConsumed()
        viewModelScope.launch {
            val start = arenaRepo.start(activityKey)
            val message = petArenaStartMessage(context.withAppLocale(), start, PetArenaRepository.ultimateIdOf(activityKey) != null)
            if (message != null) _extra.update { it.copy(snackbarMessage = message) }
        }
    }

    val uiState: StateFlow<HomeUiState> = combine(
        combine(playerRepo.playerFlow, sessionRepo.activeSessionFlow, sessionRepo.completedCountFlow) { a, b, c -> Triple(a, b, c) },
        combine(
            sessionRepo.activeWorkerSessionFlow(1),
            sessionRepo.activeWorkerSessionFlow(2),
            combine(sessionRepo.workerCompletedCountFlow(1), sessionRepo.workerCompletedCountFlow(2)) { c1, c2 -> Pair(c1, c2) },
            _extra,
        ) { w1, w2, counts, extra -> WorkerFlowData(w1, w2, counts.first, counts.second, extra) },
        guildRepo.observeQuestProgress(),
    ) { playerTriple, workerData, guildProgress ->
        val (player, session, completedCount) = playerTriple
        val workerSession  = workerData.session1
        val workerSession2 = workerData.session2
        val extra = workerData.extra
        if (player == null) extra.copy(
            isLoading = true, activeSession = session, pendingCollectCount = completedCount,
            workerSession = workerSession, workerSession2 = workerSession2,
            workerPendingCollect1 = workerData.completedCount1 > 0,
            workerPendingCollect2 = workerData.completedCount2 > 0,
        )
        else {
            val flags: PlayerFlags = json.decodeFromString(player.flags)
            val mainlandLevels: Map<String, Int> = json.decodeFromString(player.skillLevels)
            val mainlandXpForState: Map<String, Long> = json.decodeFromString(player.skillXp)
            // On isle: swap the whole tab's skill pool so the active-session banner projects
            // against elder XP (not mainland level 99). Off isle: pass through mainland.
            val levels: Map<String, Int> = if (flags.onElderIsle)
                mainlandLevels.mapValues { flags.elderSkillLevels[it.key] ?: 1 } else mainlandLevels
            val homeSkillXp: Map<String, Long> = if (flags.onElderIsle)
                mainlandXpForState.mapValues { flags.elderSkillXp[it.key] ?: 0L } else mainlandXpForState
            val equipped: Map<String, String?> = json.decodeFromString(player.equipped)
            val mainlandAgility = mainlandLevels[Skills.AGILITY] ?: 1
            val elderAgility = flags.elderSkillLevels[Skills.AGILITY] ?: 1
            val floorReductionMin = boostRepo.sessionFloorReductionMin(flags)
            val chronosMult     = townRepo.playerSessionDurationMultiplier(flags)
            val mainlandSessionMs = SkillSimulator.sessionDurationMs(mainlandAgility, floorReductionMin, chronosMult)
            // Isle wall-clock ignores mainland agility/floor/Chronos; elder Agility is the
            // only lever. Per-entry choice below keys on the stamped isElderSession flag
            // (like startQueuedAction), not the live isle flag (issue #2034).
            val isleSessionMs = SkillSimulator.elderSessionDurationMs(elderAgility)
            // A repeat chain only ever has its current run in the DB; the remaining runs
            // live in the repeat flags, so price them in or the queue ETA covers just the
            // current run (issue #1750). Priced like the queued-entry sum below.
            val activeChainRemainMs = session?.takeIf { !it.completed }?.let { s ->
                val chainBase = if (s.isElderSession) isleSessionMs else mainlandSessionMs
                val chainPerItem = chainBase / 60
                when {
                    s.skillName == "combat" && flags.activeDungeonRepeatSnapshot != null ->
                        (flags.activeDungeonRepeatTotal - flags.activeDungeonRepeatIndex).coerceAtLeast(0) * chainBase
                    s.skillName == "boss" && flags.activeBossRepeatSnapshot != null ->
                        (flags.activeBossRepeatTotal - flags.activeBossRepeatIndex).coerceAtLeast(0) *
                            (gameData.combatBoss(s.activityKey)?.durationMinutes?.toLong() ?: 60L) * chainPerItem
                    else -> 0L
                }
            } ?: 0L
            val queueStart   = (session?.takeIf { !it.completed }?.endsAt ?: System.currentTimeMillis()) + activeChainRemainMs
            // Recomputed live from current agility/gear rather than the frozen value stored at
            // queue time, so the countdown reacts to level-ups and tool swaps (issues #938, #940).
            // Boss fights alone use a fixed wall-clock duration unrelated to agility or gear.
            val queueEndsAt  = if (flags.sessionQueue.isEmpty()) 0L
                               else queueStart + flags.sessionQueue.sumOf {
                                   val mainlandEff = gameData.craftDurationEfficiency(it.skillName, it.activityKey, equipped, skillLevels = mainlandLevels, heirloomXp = flags.heirloomXp)
                                   queuedQueueEntryDurationMs(it, mainlandSessionMs, isleSessionMs, mainlandEff)
                               }
            val innXpMult = townRepo.workerXpMultiplier(flags)
            val capeMult = blessingPrayerCapeMult(player, flags, gameData)
            val sessionXpGain: (SkillSession?) -> Long = cardXp@{ s ->
                if (s == null || s.skillName in listOf("combat", "boss", "expedition", "farming", "tower", "carnival")) 0L
                else try {
                    val cardFrames = json.decodeFromString<List<SessionFrame>>(s.frames)
                    // Isle sessions skip every mainland multiplier but the payout still applies
                    // elder level scaling and Sapphires, so show exactly what it will grant.
                    if (s.isElderSession) return@cardXp isleFramesXp(cardFrames, s.skillName, flags.elderSkillLevels, flags.embeddedSigils)
                    val base = cardFrames.sumOf { it.xpGain.toLong() }
                    // Same multiplier chain collection applies (applySessionResults), so the
                    // card matches the eventual payout and reacts to boosts live (issue #1748).
                    // Isle sessions run at base rates (issue #1930).
                    val hasLoot = cardFrames.any { f -> f.items.keys.any { it != "coins" && it !in gameData.pets } }
                    val capeXpMult = if (!hasLoot) resolveCapeMultiplier(s.skillName, equipped[EquipSlot.CAPE]?.let { gameData.equipment[it] }, json.decodeFromString<Map<String, Int>>(player.inventory).keys, flags.townBuildingTiers, boostRepo.capeScalingBySkill(flags), gameData.equipment, flags.ironman).toDouble() else 1.0
                    val boostMult = predictionXpMult(flags.ironman, s.isElderSession, boostRepo.xpMultiplier(s.skillName, flags, capeMult) * sigilXpMult(flags.embeddedSigils))
                    val effectiveBase = (base * capeXpMult).toLong()
                    if (s.isWorkerSession) (effectiveBase * s.efficiencyMultiplier * innXpMult * boostMult).toLong()
                    else (effectiveBase * boostMult).toLong()
                } catch (_: Exception) { 0L }
            }
            val activeSessionXpGain   = sessionXpGain(session)
            val workerSessionXpGain   = sessionXpGain(workerSession)
            val workerSession2XpGain  = sessionXpGain(workerSession2)
            // Batch totals for the active crafting-type session. Direct-start crafts store the
            // whole batch in one frame, queue-started ones split it into up to 60 bucket frames,
            // so totals are summed across frames rather than using singleBatchItems(). Restricted
            // to batch skills (and pet drops filtered out) so pre-rolled gathering/combat loot and
            // pet finds are never revealed mid-session.
            val craftingBatchSkills = setOf(Skills.SMITHING, Skills.COOKING, Skills.FLETCHING, Skills.CRAFTING,
                Skills.HERBLORE, Skills.FIREMAKING, Skills.RUNECRAFTING, Skills.CONSTRUCTION, Skills.ENCHANTING)
            val activeSessionBatchTotals: Map<String, Int> = when {
                session == null -> emptyMap()
                session.skillName == Skills.PRAYER -> try {
                    val bones = json.decodeFromString<List<SessionFrame>>(session.frames).sumOf { it.kills }
                    if (bones > 0) mapOf(session.activityKey to bones) else emptyMap()
                } catch (_: Exception) { emptyMap() }
                session.skillName in craftingBatchSkills -> try {
                    val totals = mutableMapOf<String, Int>()
                    json.decodeFromString<List<SessionFrame>>(session.frames).forEach { f ->
                        f.items.forEach { (k, v) -> if (k !in gameData.pets) totals[k] = (totals[k] ?: 0) + v }
                    }
                    totals
                } catch (_: Exception) { emptyMap() }
                else -> emptyMap()
            }
            val progressMap      = guildProgress.associateBy { it.questId }
            val completedQuestIds = guildProgress.filter { it.completed }.map { it.questId }.toSet()
            val guildClaimableCount = GuildRepository.ALL_GUILDS.sumOf { guild ->
                val level = guildRepo.guildLevel(guild, flags.guildDailyTierCounts, completedQuestIds)
                val claimableQuests = gameData.guildQuests.values
                    .filter { it.guild == guild && level >= it.guildLevelRequired }
                    .count { quest ->
                        val row = progressMap[quest.id]
                        row != null && !row.completed && row.progress >= guildRepo.effectiveQuestAmountFromFlags(quest, flags)
                    }
                val dailies = guildRepo.getGuildDailiesWithProgress(guild, flags)
                claimableQuests + dailies.count { it.progress >= it.template.amount && !it.claimed }
            }
            val activeSeasonalEvent = seasonalEventRepo.activeEvent()?.let { event ->
                SeasonalEventSummary(
                    id          = event.id,
                    displayName = event.displayName,
                    tokens      = (flags.seasonalTokensByEvent[event.id] ?: 0).coerceAtMost(event.tokenGoal),
                    goal        = event.tokenGoal,
                    endMs       = event.endMs,
                    bannerIcon  = event.bannerIcon,
                )
            }
            extra.copy(
                isLoading           = false,
                blueprintRun        = blueprintRepo.state(player).activeRun(Blueprints.PLAYER_RUN),
                coins               = player.coins,
                skillLevels         = levels,
                skillXp             = homeSkillXp,
                activeSession       = session,
                pendingCollectCount = completedCount,
                characterSetupDone  = flags.characterSetupDone,
                characterName       = flags.characterName,
                characterRace       = flags.characterRace,
                characterSkinTone   = flags.characterSkinTone,
                characterHairStyle  = flags.characterHairStyle,
                characterHairColor  = flags.characterHairColor,
                characterEyeStyle   = flags.characterEyeStyle,
                characterBeardStyle = flags.characterBeardStyle,
                characterBeardColor = flags.characterBeardColor,
                characterHat        = playerRepo.wornHat(player, flags),
                showCharacterViewer = flags.showCharacterViewer,
                showStatsBar        = flags.showStatsBar,
                showSessionEndTime  = flags.showSessionEndTime,
                equippedTitle       = flags.equippedTitle,
                titleName           = titleRepo.displayName(context, flags.equippedTitle, flags),
                // Queue entries baked the boost multiplier valid at enqueue time into their
                // estimate; swap it for the live full per-skill chain (per-skill 2x boosts and
                // prestige included) so previews match the eventual payout (issues #1748, #1790).
                // Legacy entries (mult 0) are shown as stored.
                sessionQueue        = flags.sessionQueue.map { a ->
                    // Isle entries were estimated at base rates; rescaling them with live
                    // mainland boosts would reintroduce the phantom boost (issue #1930).
                    if (!a.isElderSession && a.xpBoostMultAtQueue > 0.0 && a.estimatedXpGain > 0L)
                        a.copy(estimatedXpGain = (a.estimatedXpGain * (boostRepo.xpMultiplier(a.skillName, flags, capeMult) / a.xpBoostMultAtQueue)).toLong())
                    else a
                },
                maxQueueSize        = playerRepo.maxQueueSize(flags),
                showWhatsNew        = flags.lastSeenVersionCode < BuildConfig.VERSION_CODE,
                queueEndsAt         = queueEndsAt,
                towerCurrentFloor   = flags.towerCurrentFloor,
                workerSession        = workerSession,
                workerSession2       = workerSession2,
                workerPendingCollect1 = workerData.completedCount1 > 0,
                workerPendingCollect2 = workerData.completedCount2 > 0,
                hiredWorker         = flags.hiredWorker,
                hiredWorker2        = flags.hiredWorker2,
                workerQueue         = flags.hiredWorker?.sessionQueue ?: emptyList(),
                workerQueue2        = flags.hiredWorker2?.sessionQueue ?: emptyList(),
                activeBlessingKey          = flags.activeBlessingKey,
                allBlessings               = gameData.blessings,
                prayerCapeMult             = capeMult,
                activeBlessingRemainingMs  = (flags.activeBlessingExpiresAt - System.currentTimeMillis()).coerceAtLeast(0L),
                monumentTouchAvailable     = flags.monumentTier >= 2 && !monumentRepo.touchedToday(flags),
                showMonumentTouchIndicator = flags.showMonumentTouchIndicator,
                xpBoostRemainingMs         = if (flags.ironman) 0L else (flags.xpBoostExpiresAt - System.currentTimeMillis()).coerceAtLeast(0L),
                prestigeBoostsRemainingMs  = flags.prestigeXpBoosts
                    .mapValues { (it.value - System.currentTimeMillis()).coerceAtLeast(0L) }
                    .filterValues { it > 0L },
                ironman                    = flags.ironman,
                recentSessions             = flags.recentSessions,
                showRecentActivityLog      = flags.showRecentActivityLog,
                compactNumbers             = flags.compactNumbers,
                showJournalButton          = flags.showJournalButton,
                showCharacterSwitch        = saveSlotRepo.hasMultipleCharacters(),
                showSeasonalEvents         = flags.showSeasonalEvents,
                collapsibleTownGrid        = flags.collapsibleTownGrid,
                elderIsleUnlocked          = flags.elderIsleUnlocked,
                onElderIsle                = flags.onElderIsle,
                dockBuilt                  = (flags.townBuildingTiers["dock"] ?: 0) >= 1,
                showIsleWelcome            = flags.onElderIsle && !flags.elderIsleWelcomed,
                inventory                  = try { json.decodeFromString<Map<String, Int>>(player.inventory) } catch (_: Exception) { emptyMap() },
                dungeonRuns                = flags.dungeonRuns,
                enemyKills                 = flags.enemyKills,
                townGridExpanded           = flags.townGridExpanded,
                playerNotes                = flags.playerNotes,
                guildClaimableCount        = guildClaimableCount,
                activeSeasonalEvent        = activeSeasonalEvent,
                activeSessionXpGain        = activeSessionXpGain,
                activeSessionAssignedItems = activeSessionBatchTotals,
                activeSessionCombatStyle   = cachedCombatStyle(session),
                activeBossRepeatIndex      = flags.activeBossRepeatIndex,
                activeBossRepeatTotal      = flags.activeBossRepeatTotal,
                activeDungeonRepeatIndex   = flags.activeDungeonRepeatIndex,
                activeDungeonRepeatTotal   = flags.activeDungeonRepeatTotal,
                workerSessionXpGain        = workerSessionXpGain,
                workerSession2XpGain       = workerSession2XpGain,
                workerSessionAssignedItems  = workerSession?.singleBatchItems(json) ?: emptyMap(),
                workerSession2AssignedItems = workerSession2?.singleBatchItems(json) ?: emptyMap(),
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    // ------------------------------------------------------------------
    // Session actions
    // ------------------------------------------------------------------

    /** Read-only inputs shared by the per-session collect helpers. */
    private class CollectContext(
        val flags: PlayerFlags,
        val inventory: Map<String, Int>,
        val equippedCape: EquipmentData?,
        val capeScalingBySkill: Map<String, Int>,
        val blessingCoinMult: Float,
        val petIds: Set<String>,
        val player: Player,
    )

    /** Mutable totals accumulated across one collect batch (for the summary popup). */
    private class CollectAcc {
        val combinedXpBySkill       = mutableMapOf<String, Long>()
        // Isle portion of combinedXpBySkill per skill (issue #2057). The summary
        // applies church only to the mainland remainder, so mixed batches stay correct.
        val combinedIsleXpBySkill   = mutableMapOf<String, Long>()
        val combinedItems           = mutableMapOf<String, Int>()
        val combinedKills           = mutableMapOf<String, Int>()
        val combinedFood            = mutableMapOf<String, Int>()
        val combinedArrows          = mutableMapOf<String, Int>()
        val combinedArrowsReclaimed = mutableMapOf<String, Int>()
        val combinedRunes           = mutableMapOf<String, Int>()
        val combinedRunesReclaimed  = mutableMapOf<String, Int>()
        val dailyKills              = mutableMapOf<String, Int>()
        val combinedBones           = mutableMapOf<String, Int>() // boneName -> count
        var combinedCoins           = 0L
        var anyDied                 = false
        var petFoundName: String?   = null
        val hatsFound               = mutableListOf<String>()
        val hardRuns                = mutableListOf<HardMode.RunResult>()
        var bossWon: Boolean?       = null  // set when a session is a boss fight
        var bossCoinsReduced        = false
        val bossLosses              = mutableMapOf<String, Int>() // bossKey -> lost fights
        val voidedSessionIds        = mutableSetOf<String>()
        val awardedCapes            = mutableListOf<String>()
        var expeditionNoteLines: List<String> = emptyList()
        var expeditionUnlockMessage: String?  = null
    }

    fun collectSession() {
        if (_extra.value.isCollecting) return
        _extra.update { it.copy(isCollecting = true) }
        viewModelScope.launch(Dispatchers.Default) {
          // Registered inside the coroutine so a launch cancelled before it runs cannot leak it.
          if (!saveSlotRepo.tryBeginCollect()) {
              _extra.update { it.copy(isCollecting = false, snackbarMessage = context.withAppLocale().getString(R.string.collect_blocked_switching)) }
              return@launch
          }
          try {
            // If the latest session is overdue but its alarm hasn't fired yet, finish it the
            // watchdog's way so the queue catches up from the real end (issue #2263).
            sessionRepo.completeOverdueSessions(queuedSessionStarter)

            // A step that ended but isn't banked yet belongs to its run, not this collect.
            val stepIds = blueprintRepo.activeStepIds()
            val sessions = sessionRepo.getAllCompletedSessions().filterNot { it.sessionId in stepIds }
            if (sessions.isEmpty()) return@launch

            // Refresh guild dailies before recording any session progress so that any
            // sessions collected after the 6am cutoff are written to today's daily IDs,
            // not yesterday's stale ones (which would be wiped on the next guild screen open).
            guildRepo.ensureGuildDailiesRefreshed()

            val petIds = gameData.pets.keys
            val player = playerRepo.getOrCreatePlayer()
            val flags: PlayerFlags = json.decodeFromString(player.flags)
            // Ironman characters play at pure base rates: every XP/yield/coin multiplier is inert
            // (all boostRepo prestige lookups return identity values for them).
            val capeScalingBySkill = boostRepo.capeScalingBySkill(flags)
            val equipped: Map<String, String?> = json.decodeFromString(player.equipped)
            val inventory: Map<String, Int>    = json.decodeFromString(player.inventory)
            val equippedCape = equipped[EquipSlot.CAPE]?.let { gameData.equipment[it] }
            val boostFactorFor   = { skill: String -> boostRepo.xpBoostFactor(skill, flags) }
            val blessingCapeMult = blessingPrayerCapeMult(player, flags, gameData)
            val blessingXpMult   = if (flags.ironman) 1.0f else ChurchRepository.xpMultiplier(flags, blessingCapeMult, gameData.blessings)
            val blessingChurchCoinMult = if (flags.ironman) 1.0f else ChurchRepository.coinMultiplier(flags, blessingCapeMult, gameData.blessings)
            val petCoinMult = if (flags.ironman) 1.0f else PlayerRepository.gooseCoinMultiplier(json.decodeFromString<List<OwnedPet>>(player.pets)).toFloat()
            val blessingCoinMult = blessingChurchCoinMult * petCoinMult

            val ctx = CollectContext(flags, inventory, equippedCape, capeScalingBySkill, blessingCoinMult, petIds, player)
            val acc = CollectAcc()

            val currentLevelsForVoidCheck = playerRepo.getSkillLevels()
            for (session in sessions) {
                val frames: List<SessionFrame> = json.decodeFromString(session.frames)
                // Level dropped mid-session (prestige): only the XP is forfeited — loot, coins,
                // kills, and quest progress still pay out. Zeroing happens at each branch's XP
                // application point because combat style detection needs the raw per-skill XP.
                val grantXp = isSkillSessionStillEligible(session, currentLevelsForVoidCheck, gameData)
                if (!grantXp) acc.voidedSessionIds += session.sessionId
                when (session.skillName) {
                    "tower"  -> collectTowerSession(session, frames, grantXp, ctx, acc)
                    "boss"   -> {
                        collectBossSession(session, frames, grantXp, ctx, acc)
                        if (frames.any { it.kills > 0 || it.killsByEnemy.isNotEmpty() }) {
                            playerRepo.rollBossCrown(session.activityKey)?.let { acc.hatsFound += it.id }
                        }
                    }
                    "combat" -> collectDungeonSession(session, frames, grantXp, ctx, acc)
                    "expedition" -> {
                        val result = collectExpeditionSession(
                            session = session,
                            frames = if (grantXp) frames else frames.map { it.copy(xpGain = 0, xpBySkill = emptyMap()) },
                            petIds = ctx.petIds,
                            flags = ctx.flags,
                            awardedCapes = acc.awardedCapes,
                            combinedXpBySkill = acc.combinedXpBySkill,
                            combinedItems = acc.combinedItems
                        )
                        if (result.petFoundName != null) acc.petFoundName = result.petFoundName
                        acc.expeditionNoteLines = result.noteLines
                        acc.expeditionUnlockMessage = result.unlockMessage
                    }
                    Skills.MERCANTILE -> collectMercantileSession(session, frames, grantXp, ctx, acc)
                    else -> collectGenericSkillSession(session, frames, grantXp, ctx, acc)
                }
                playerRepo.recordHiddenSessionStats(session, frames)
            }

            for (session in sessions) sessionRepo.deleteSession(session.sessionId)
            val blueprintSettled = blueprintRepo.settleCollected(sessions.mapTo(mutableSetOf()) { it.sessionId })
            acc.combinedItems.dropCounts(blueprintSettled.usedItems)
            queuedSessionStarter.startNextQueued()
            reconcileTowerQueue()
            val repeatStopped = playerRepo.takeRepeatStopped()
            if (acc.dailyKills.isNotEmpty()) playerRepo.recordDailyKills(acc.dailyKills)

            val rareItemsDisplayNames = mutableSetOf<String>()
            for (session in sessions) {
                if (session.skillName == "boss") {
                    val boss = gameData.combatBoss(session.activityKey)
                    val bossRareKeys = boss?.rareDrops?.map { it.item }?.toSet() ?: emptySet()
                    val bossPetKey = boss?.pet?.id
                    val combinedBossRareKeys = bossRareKeys + listOfNotNull(bossPetKey)
                    combinedBossRareKeys.forEach { key ->
                        rareItemsDisplayNames.add(GameStrings.itemName(context,key))
                    }
                }
                if (session.skillName == "combat") {
                    val dungeon = gameData.combatDungeon(session.activityKey)
                    dungeon?.rareDrops?.forEach {
                        rareItemsDisplayNames.add(GameStrings.itemName(context,it.item))
                    }
                    dungeon?.enemySpawns?.forEach { spawn ->
                        gameData.combatEnemies[spawn.enemy]?.dropTable?.forEach { entry ->
                            if (entry.chance <= 0.005) {
                                rareItemsDisplayNames.add(GameStrings.itemName(context,entry.item))
                            }
                        }
                    }
                }
            }

            // ── Recent sessions log ───────────────────────────────────────
            val newEntries = sessions.map { s ->
                val activityDisplay = when (s.skillName) {
                    "boss"       -> GameStrings.bossName(context, s.activityKey)
                    "combat"     -> GameStrings.dungeonName(context, s.activityKey)
                    "expedition" -> gameData.skillingDungeons[s.activityKey]?.displayName
                    else         -> null
                } ?: s.activityKey.replace("_", " ").split(" ")
                    .joinToString(" ") { it.replaceFirstChar { c -> c.titlecase() } }
                RecentSession(
                    skillName = s.skillName,
                    activityDisplayName = activityDisplay,
                    activityKey = s.activityKey,
                    combatStyle = if (s.skillName == "combat" || s.skillName == "boss") {
                        try { sessionCombatStyle(json.decodeFromString<List<SessionFrame>>(s.frames), gameData.equipment) }
                        catch (_: Exception) { null }
                    } else null,
                )
            }
            val updatedFlags = playerRepo.getFlags()
            playerRepo.updateFlags(updatedFlags.copy(
                recentSessions = (newEntries.reversed() + updatedFlags.recentSessions).take(10),
            ))

            // ── Build summary ─────────────────────────────────────────────
            val n    = sessions.size
            val last = sessions.last()

            val title = when {
                blueprintSettled.runNames.size == 1 -> context.withAppLocale().getString(R.string.blueprint_complete_title, blueprintSettled.runNames.first())
                n > 1 -> context.withAppLocale().getString(R.string.home_sessions_complete_title, n)
                last.sessionId in acc.voidedSessionIds -> context.withAppLocale().getString(R.string.home_session_voided)
                last.skillName == "boss" -> {
                    val bossName = GameStrings.bossName(context, last.activityKey)
                    if (acc.bossWon == true) context.withAppLocale().getString(R.string.home_boss_defeated_title, bossName)
                    else context.withAppLocale().getString(R.string.home_boss_defeated_by_title, bossName)
                }
                last.skillName == "combat" -> {
                    val dungeonName = GameStrings.dungeonName(context, last.activityKey)
                    if (acc.anyDied) context.withAppLocale().getString(R.string.home_dungeon_died_title, dungeonName)
                    else context.withAppLocale().getString(R.string.home_dungeon_complete_title, dungeonName)
                }
                last.skillName == "expedition" -> {
                    val expFallback = gameData.skillingDungeons[last.activityKey]?.displayName ?: last.activityKey
                    val expName = GameStrings.skillingDungeonName(context, last.activityKey, expFallback)
                    context.withAppLocale().getString(R.string.home_expedition_complete_title, expName)
                }
                else -> context.withAppLocale().getString(
                    R.string.home_skill_session_complete_title,
                    GameStrings.skillName(context, last.skillName),
                )
            }

            // For single-skill non-combat sessions use the compact totalXpLabel
            val useTotalLabel = n == 1 && acc.combinedXpBySkill.size == 1 && acc.combinedKills.isEmpty()
            val singleXp      = acc.combinedXpBySkill.values.firstOrNull() ?: 0L
            val totalRawXp    = acc.combinedXpBySkill.values.sum()
            val boneBuriedLines = acc.combinedBones.entries.map { (name, count) ->
                Pair(context.withAppLocale().getString(R.string.home_bones_buried_row, name), "×$count")
            }

            val displayedCoins    = (acc.combinedCoins.toDouble() * blessingCoinMult).toLong()
            val (coinBlessingBonus, coinPetBonus) = splitCoinBonus(acc.combinedCoins, blessingChurchCoinMult, petCoinMult)
            val sortedXpEntries   = acc.combinedXpBySkill.entries.sortedByDescending { it.value }
            val singleXpFactor    = acc.combinedXpBySkill.keys.firstOrNull()?.let(boostFactorFor) ?: 1L
            // The isle payout never applies the XP boost, so a skill earned only on the isle
            // must not be labelled as boosted.
            val labelBoostFactor  = { skill: String ->
                if ((acc.combinedIsleXpBySkill[skill] ?: 0L) >= (acc.combinedXpBySkill[skill] ?: 0L)) 1L else boostFactorFor(skill)
            }
            // Issue #2057: isle XP runs at base church (1.0). Split each skill's total
            // into mainland (church applies) + isle (base) so mixed batches stay correct.
            // blessingXpMult itself stays ironman-gated only; the isle gate lives per skill.
            val xpLineDisplays     = sortedXpEntries.map { (skill, xp) ->
                val isleXp = acc.combinedIsleXpBySkill[skill] ?: 0L
                collectSkillDisplayXp(xp, isleXp, boostFactorFor(skill), blessingXpMult)
            }
            val xpLineBonuses     = xpLineDisplays.map { it.second }
            val singleIsleXp = acc.combinedXpBySkill.keys.firstOrNull()?.let { acc.combinedIsleXpBySkill[it] } ?: 0L
            val (singleDisplay, singleBonus) = collectSkillDisplayXp(singleXp, singleIsleXp, singleXpFactor, blessingXpMult)
            val singleXpBonus = singleBonus

            val summary = SessionSummary(
                title          = title,
                durationMs     = sessions.sumOf { sessionRepo.realDurationMs(it) },
                died           = acc.anyDied,
                xpLines        = if (useTotalLabel) emptyList()
                                 else sortedXpEntries.mapIndexed { index, (skill, _) ->
                                     Pair(GameStrings.skillName(context, skill), "+${xpLineDisplays[index].first.formatXp()} XP")
                                 },
                xpLineValues   = if (useTotalLabel) emptyList()
                                 else xpLineDisplays.map { it.first },
                totalXpLabel      = if (useTotalLabel) "+${singleDisplay.formatXp()} XP" else "",
                totalXpLabelBonus = if (useTotalLabel) singleXpBonus else 0L,
                totalXpValue      = if (useTotalLabel) singleDisplay else 0L,
                itemLines      = acc.combinedItems.entries.sortedByDescending { it.value }
                                     .map { (key, qty) -> Pair(GameStrings.itemName(context,key), "×$qty") },
                coinsGained    = displayedCoins,
                killLines      = acc.combinedKills.entries.sortedByDescending { it.value }
                                     .map { (enemy, kills) -> Pair(enemy, "×$kills") },
                foodConsumedLines = acc.combinedFood.entries.sortedByDescending { it.value }
                                     .map { (food, qty) -> Pair(GameStrings.itemName(context,food), "×$qty") },
                arrowsConsumedLines  = acc.combinedArrows.entries.sortedByDescending { it.value }
                                         .map { (key, qty) -> Pair(GameStrings.itemName(context,key), "×$qty") },
                arrowsReclaimedLines = acc.combinedArrowsReclaimed.entries.sortedByDescending { it.value }
                                         .map { (key, qty) -> Pair(GameStrings.itemName(context,key), "+$qty") },
                runesConsumedLines   = acc.combinedRunes.entries.sortedByDescending { it.value }
                                         .map { (key, qty) -> Pair(GameStrings.itemName(context,key), "×$qty") },
                runesReclaimedLines  = acc.combinedRunesReclaimed.entries.sortedByDescending { it.value }
                                         .map { (key, qty) -> Pair(GameStrings.itemName(context,key), "+$qty") },
                boneBuriedLines  = boneBuriedLines,
                boostWasActive   = acc.combinedXpBySkill.keys.any { labelBoostFactor(it) > 1L },
                xpLineBoostFactors = if (useTotalLabel) emptyList()
                                     else sortedXpEntries.map { (skill, _) -> labelBoostFactor(skill) },
                totalXpBoostFactor = if (useTotalLabel) acc.combinedXpBySkill.keys.firstOrNull()?.let(labelBoostFactor) ?: 1L else 1L,
                xpLineBonuses    = xpLineBonuses,
                coinBlessingBonus = coinBlessingBonus,
                coinPetBonus      = coinPetBonus,
                noteLines        = acc.expeditionNoteLines +
                                     acc.bossLosses.map { (key, count) -> context.withAppLocale().getString(R.string.session_note_boss_defeated_by, GameStrings.bossName(context, key), count) } +
                                     (if (acc.bossCoinsReduced) listOf(context.withAppLocale().getString(R.string.session_note_boss_coin_cap)) else emptyList()) +
                                     HardMode.summarize(acc.hardRuns).flatMap { hardRunNotes(it) } +
                                     repeatStoppedNotes(repeatStopped) +
                                     acc.hatsFound.map { context.withAppLocale().getString(R.string.hat_found_note, GameStrings.hatName(context, it)) },
                unlockMessage    = acc.expeditionUnlockMessage,
                rareItems        = rareItemsDisplayNames,
            )

            val capeMessage = if (acc.awardedCapes.isNotEmpty()) {
                val names = acc.awardedCapes.joinToString(", ") { GameStrings.itemName(context,it) }
                context.withAppLocale().getString(R.string.home_congratulations_received, names)
            } else null
            val hatMessage = acc.hatsFound.firstOrNull()?.let { context.withAppLocale().getString(R.string.hat_found_banner, GameStrings.hatName(context, it)) }
            _extra.update { it.copy(
                sessionSummary  = summary,
                snackbarMessage = capeMessage ?: hatMessage,
                petFoundName    = acc.petFoundName,
            ) }
          } finally {
            saveSlotRepo.endCollect()
            _extra.update { it.copy(isCollecting = false) }
          }
        }
    }

    private fun repeatStoppedNotes(stopped: RepeatStopped): List<String> {
        val res = context.withAppLocale().resources
        return listOfNotNull(
            stopped.dungeonRuns.takeIf { it > 0 }?.let { res.getQuantityString(R.plurals.session_note_repeat_runs_cancelled, it, it) },
            stopped.bossFights.takeIf { it > 0 }?.let { res.getQuantityString(R.plurals.session_note_repeat_fights_cancelled, it, it) },
        )
    }

    /** One collect-summary line for a Hard Mode run: Mark earned, clear progress, or why it didn't count. */
    private fun hardRunNotes(r: HardMode.RunSummary): List<String> {
        val res = context.withAppLocale()
        val name = GameStrings.dungeonName(context, r.dungeonKey)
        return listOfNotNull(
            if (r.markEarned) res.getString(R.string.session_note_hard_mark, name)
            else r.clears?.let { res.getString(R.string.session_note_hard_clear, name, minOf(it, HardMode.MARK_CLEARS), HardMode.MARK_CLEARS) },
            when {
                r.deaths == 1 -> res.getString(R.string.session_note_hard_died, name)
                r.deaths > 1  -> res.getString(R.string.session_note_hard_died_many, name, r.deaths)
                else          -> null
            },
            when {
                r.shortRuns == 1 -> res.getString(R.string.session_note_hard_short, name, r.shortKills, r.quota)
                r.shortRuns > 1  -> res.getString(R.string.session_note_hard_short_many, name, r.shortRuns, r.quota)
                else             -> null
            },
        )
    }

    private suspend fun collectTowerSession(session: SkillSession, frames: List<SessionFrame>, grantXp: Boolean, ctx: CollectContext, acc: CollectAcc) {
        val playerDied = frames.any { it.died }
        if (playerDied) acc.anyDied = true
        val towerXpPerSkill = mutableMapOf<String, Long>()
        val towerAllItems   = mutableMapOf<String, Int>()
        val towerFood       = mutableMapOf<String, Int>()
        val towerKills      = mutableMapOf<String, Int>()
        val towerArrows     = mutableMapOf<String, Int>()
        val towerRunes      = mutableMapOf<String, Int>()
        for (frame in frames) {
            for ((skill, xp) in frame.xpBySkill)    towerXpPerSkill[skill] = (towerXpPerSkill[skill] ?: 0L) + xp
            for ((item,  qty) in frame.items)        towerAllItems[item]     = (towerAllItems[item] ?: 0) + qty
            for ((food,  qty) in frame.foodConsumed) towerFood[food]         = (towerFood[food] ?: 0) + qty
            for ((e,     k)   in frame.killsByEnemy) towerKills[e]           = (towerKills[e] ?: 0) + k
            for ((arrow, qty) in frame.arrowsConsumed) towerArrows[arrow]    = (towerArrows[arrow] ?: 0) + qty
            for ((rune,  qty) in frame.runesConsumed) towerRunes[rune]       = (towerRunes[rune] ?: 0) + qty
        }
        if (playerDied) {
            val keep = boostRepo.deathKeepFraction(ctx.flags)
            towerXpPerSkill.replaceAll { _, xp -> maxOf(1L, (xp * keep).toLong()) }
            towerAllItems.replaceAll { _, qty -> maxOf(0, (qty * keep).toInt()) }
            towerAllItems.entries.removeIf { it.value == 0 }
        }
        
        val towerStyle = detectCombatStyle(towerXpPerSkill)
        if (!playerDied && towerKills.isNotEmpty()) {
            val style = towerStyle
            for ((e, k) in towerKills) acc.dailyKills[e] = (acc.dailyKills[e] ?: 0) + k
            guildRepo.recordGuildCombat(towerKills, style)
            var towerSlayerXp = 0L
            for ((enemy, k) in towerKills) towerSlayerXp += slayerRepo.recordKills(enemy, k)
            if (towerSlayerXp > 0L) towerXpPerSkill[Skills.SLAYER] = (towerXpPerSkill[Skills.SLAYER] ?: 0L) + towerSlayerXp
        }

        val towerCoinsRaw    = towerAllItems.remove("coins")?.toLong() ?: 0L
        val towerFlags       = playerRepo.getFlags()
        // Late floors pay more per kill: coins for everyone, XP off ironman only.
        val floorReward      = TowerScaling.rewardMult(session.activityKey.removePrefix("tower_floor_").toIntOrNull() ?: 0)
        val towerXpMult      = if (towerFlags.ironman) 1.0 else (1.0 + towerFlags.towerXpBonusPct / 100.0) * floorReward
        val towerCoinMult    = (if (towerFlags.ironman) 1.0 else 1.0 + towerFlags.towerCoinBonusPct / 100.0) * floorReward
        val towerXpForRepo   = if (grantXp) towerXpPerSkill.mapValues { (_, xp) -> (xp * towerXpMult).toLong() } else emptyMap()
        val towerCoinsGained = (towerCoinsRaw * towerCoinMult).toLong()

        val towerGranted = mutableMapOf<String, Int>()
        playerRepo.applyMultiSkillResults(towerXpForRepo, towerAllItems, towerCoinsGained, sessionId = session.sessionId, grantedItems = towerGranted)
        if (!playerDied && towerKills.isNotEmpty()) {
            questRepo.recordCombat(
                dungeonKey        = session.activityKey,
                killsByEnemy      = towerKills,
                loot              = towerGranted,
                combatStyle       = towerStyle,
                foodConsumedTotal = towerFood.values.sum(),
            )
        }

        val skillLvls = playerRepo.getSkillLevels()
        val arrowsReclaimed = towerArrows.mapValues { (_, qty) -> (qty * (reclaimChance(skillLvls[Skills.RANGED] ?: 1) + boostRepo.arrowReclaimBonus(ctx.flags)).coerceAtMost(0.95)).toInt() }.filterValues { it > 0 }
        val runesReclaimed  = towerRunes.mapValues { (_, qty) -> (qty * (reclaimChance(skillLvls[Skills.MAGIC] ?: 1) + boostRepo.runeReclaimBonus(ctx.flags)).coerceAtMost(0.95)).toInt() }.filterValues { it > 0 }
        val finalTowerArrows = towerArrows.mapValues { (k, v) -> v - (arrowsReclaimed[k] ?: 0) }.filterValues { it > 0 }
        val finalTowerRunes  = towerRunes.mapValues { (k, v) -> v - (runesReclaimed[k] ?: 0) }.filterValues { it > 0 }

        val totalConsumables = towerFood + finalTowerArrows + finalTowerRunes
        if (totalConsumables.isNotEmpty()) playerRepo.consumeItems(totalConsumables)
        val floor = session.activityKey.removePrefix("tower_floor_").toIntOrNull() ?: 1
        val updatedTowerFlags = playerRepo.getFlags()
        if (playerDied) {
            // Death drops you back to your last checkpoint (every 25 floors of
            // your best-ever progress), matching TowerViewModel.collectFloor() --
            // this path had drifted to a flat reset to 0 (issue #1183).
            val checkpointFloor = (updatedTowerFlags.towerBestFloor / TowerViewModel.TOWER_CHECKPOINT_INTERVAL) * TowerViewModel.TOWER_CHECKPOINT_INTERVAL
            playerRepo.updateFlags(updatedTowerFlags.copy(towerCurrentFloor = checkpointFloor))
        } else {
            playerRepo.updateFlags(updatedTowerFlags.copy(
                towerCurrentFloor = floor,
                towerBestFloor    = maxOf(updatedTowerFlags.towerBestFloor, floor),
            ))
        }
        for ((skill, xp) in towerXpForRepo) acc.combinedXpBySkill[skill] = (acc.combinedXpBySkill[skill] ?: 0L) + prestigeAdjustedXp(skill, xp, ctx.flags)
        for ((item, qty) in towerGranted)   acc.combinedItems[item] = (acc.combinedItems[item] ?: 0) + qty
        for ((f, q) in towerFood)            acc.combinedFood[f]              = (acc.combinedFood[f] ?: 0) + q
        for ((a, q) in towerArrows)          acc.combinedArrows[a]            = (acc.combinedArrows[a] ?: 0) + q
        for ((a, q) in arrowsReclaimed)      acc.combinedArrowsReclaimed[a]   = (acc.combinedArrowsReclaimed[a] ?: 0) + q
        for ((r, q) in towerRunes)           acc.combinedRunes[r]             = (acc.combinedRunes[r] ?: 0) + q
        for ((r, q) in runesReclaimed)       acc.combinedRunesReclaimed[r]    = (acc.combinedRunesReclaimed[r] ?: 0) + q
        acc.combinedCoins += towerCoinsGained
    }

    private suspend fun collectBossSession(session: SkillSession, frames: List<SessionFrame>, grantXp: Boolean, ctx: CollectContext, acc: CollectAcc) {
        // Elder Isle boss route: XP into elder pool, coins into shared, no mainland hooks.
        if (session.isElderSession || sessionIsIsleByActivity(session)) {
            val elderXp    = mutableMapOf<String, Long>()
            val elderItems = mutableMapOf<String, Int>()
            val elderFood  = mutableMapOf<String, Int>()
            val elderArrows = mutableMapOf<String, Int>()
            val elderRunes = mutableMapOf<String, Int>()
            var won = false
            for (frame in frames) {
                for ((skill, xp) in frame.xpBySkill) elderXp[skill] = (elderXp[skill] ?: 0L) + xp
                for ((item, qty) in frame.items) elderItems[item] = (elderItems[item] ?: 0) + qty
                for ((f, q) in frame.foodConsumed)   elderFood[f]   = (elderFood[f] ?: 0) + q
                for ((a, q) in frame.arrowsConsumed) elderArrows[a] = (elderArrows[a] ?: 0) + q
                for ((r, q) in frame.runesConsumed)  elderRunes[r]  = (elderRunes[r] ?: 0) + q
                if (frame.kills > 0 || frame.killsByEnemy.isNotEmpty()) won = true
            }
            val elderCoins = elderItems.remove("coins")?.toLong() ?: 0L
            val elderPets = elderItems.filterKeys { it in ctx.petIds }
            val elderLoot = elderItems.filterKeys { it !in ctx.petIds }
            if (!grantXp) elderXp.clear()
            val elderXpGranted = playerRepo.applyElderMultiSkillResults(elderXp, elderLoot, elderCoins)
            for ((id, qty) in elderPets) {
                val pd = gameData.pets[id] ?: continue
                petDropName(pd, qty)?.let { acc.petFoundName = it }
            }
            acc.bossWon = won
            if (!won) acc.bossLosses[session.activityKey] = (acc.bossLosses[session.activityKey] ?: 0) + 1
            val bossSkillLvls = playerRepo.getSkillLevels()
            val bossArrowsRec = elderArrows.mapValues { (_, qty) -> (qty * (reclaimChance(bossSkillLvls[Skills.RANGED] ?: 1) + boostRepo.arrowReclaimBonus(ctx.flags)).coerceAtMost(0.95)).toInt() }.filterValues { it > 0 }
            val bossRunesRec  = elderRunes.mapValues  { (_, qty) -> (qty * (reclaimChance(bossSkillLvls[Skills.MAGIC] ?: 1) + boostRepo.runeReclaimBonus(ctx.flags)).coerceAtMost(0.95)).toInt() }.filterValues { it > 0 }
            if (elderFood.isNotEmpty())     playerRepo.consumeItems(elderFood)
            if (elderArrows.isNotEmpty())   playerRepo.consumeItems(elderArrows)
            if (elderRunes.isNotEmpty())    playerRepo.consumeItems(elderRunes)
            if (bossArrowsRec.isNotEmpty()) playerRepo.addItems(bossArrowsRec)
            if (bossRunesRec.isNotEmpty())  playerRepo.addItems(bossRunesRec)
            if (won) {
                acc.dailyKills[session.activityKey] = (acc.dailyKills[session.activityKey] ?: 0) + 1
                acc.combinedKills[session.activityKey] = (acc.combinedKills[session.activityKey] ?: 0) + 1
            }
            for ((skill, xp) in elderXpGranted) {
                acc.combinedXpBySkill[skill] = (acc.combinedXpBySkill[skill] ?: 0L) + xp
                acc.combinedIsleXpBySkill[skill] = (acc.combinedIsleXpBySkill[skill] ?: 0L) + xp
            }
            for ((item, qty) in elderLoot) acc.combinedItems[item] = (acc.combinedItems[item] ?: 0) + qty
            for ((f, q) in elderFood)            acc.combinedFood[f]           = (acc.combinedFood[f] ?: 0) + q
            for ((a, q) in elderArrows)          acc.combinedArrows[a]         = (acc.combinedArrows[a] ?: 0) + q
            for ((a, q) in bossArrowsRec)        acc.combinedArrowsReclaimed[a] = (acc.combinedArrowsReclaimed[a] ?: 0) + q
            for ((r, q) in elderRunes)           acc.combinedRunes[r]          = (acc.combinedRunes[r] ?: 0) + q
            for ((r, q) in bossRunesRec)         acc.combinedRunesReclaimed[r]  = (acc.combinedRunesReclaimed[r] ?: 0) + q
            acc.combinedCoins += elderCoins
            if (won && session.activityKey == "last_elder") {
                val f = playerRepo.getFlags()
                if ("ancient_signet" !in f.seenItemKeys) {
                    playerRepo.updateFlags(f.copy(seenItemKeys = f.seenItemKeys + "ancient_signet"))
                }
            }
            return
        }
        val frame = frames.lastOrNull() ?: return
        val won = frame.kills > 0 || frame.killsByEnemy.isNotEmpty()
        acc.bossWon = won
        if (!won) acc.bossLosses[session.activityKey] = (acc.bossLosses[session.activityKey] ?: 0) + 1
        val its   = frame.items.toMutableMap()
        val coins = if (won) {
            val base = its.remove("coins")?.toLong() ?: 0L
            val mult = playerRepo.rollBossCoinSoftCap(session.activityKey)
            if (mult < 1.0 && base > 0L) acc.bossCoinsReduced = true
            (base * mult).toLong()
        } else 0L
        val pets  = its.filterKeys { it in ctx.petIds }
        // A normal win against an Awakened boss's base form also drops that boss's Effigy.
        val effigy = if (won) HardMode.awakenedFor(session.activityKey)?.effigy else null
        val rawLoot = if (won) its.filterKeys { it !in ctx.petIds } + listOfNotNull(effigy).associateWith { (its[it] ?: 0) + 1 } else emptyMap()
        val loot    = mutableMapOf<String, Int>()
        val allFoodConsumed   = mutableMapOf<String, Int>()
        val allArrowsConsumed = mutableMapOf<String, Int>()
        val allRunesConsumed  = mutableMapOf<String, Int>()
        val bossXpBySkill     = mutableMapOf<String, Long>()
        for (f in frames) {
            f.foodConsumed.forEach   { (k, v) -> allFoodConsumed[k]   = (allFoodConsumed[k] ?: 0) + v }
            f.arrowsConsumed.forEach { (k, v) -> allArrowsConsumed[k] = (allArrowsConsumed[k] ?: 0) + v }
            f.runesConsumed.forEach  { (k, v) -> allRunesConsumed[k]  = (allRunesConsumed[k] ?: 0) + v }
            f.xpBySkill.forEach      { (k, v) -> bossXpBySkill[k]     = (bossXpBySkill[k] ?: 0L) + v }
        }
        for (skill in bossXpBySkill.keys) {
            val mult = resolveCapeMultiplier(skill, ctx.equippedCape, ctx.inventory.keys, ctx.flags.townBuildingTiers, ctx.capeScalingBySkill, gameData.equipment, ctx.flags.ironman)
            if (mult > 1f) {
                bossXpBySkill[skill] = (bossXpBySkill[skill]!! * mult.toDouble()).toLong()
            }
        }
        if (!grantXp) bossXpBySkill.clear()
        val bossSkillLvls    = playerRepo.getSkillLevels()
        val bossArrowsRec    = allArrowsConsumed.mapValues { (_, qty) -> (qty * (reclaimChance(bossSkillLvls[Skills.RANGED] ?: 1) + boostRepo.arrowReclaimBonus(ctx.flags)).coerceAtMost(0.95)).toInt() }.filterValues { it > 0 }
        val bossRunesRec     = allRunesConsumed.mapValues  { (_, qty) -> (qty * (reclaimChance(bossSkillLvls[Skills.MAGIC] ?: 1) + boostRepo.runeReclaimBonus(ctx.flags)).coerceAtMost(0.95)).toInt() }.filterValues { it > 0 }
        val ownedPets: List<OwnedPet> = PetBattle.boostingPets(
            try { json.decodeFromString(ctx.player.pets) } catch (_: Exception) { emptyList() }, ctx.flags.ironman)
        val perSkillPetBoostPct = bossXpBySkill.keys.associateWith { skill ->
            ownedPets.sumOf { ownedPet ->
                val pd = gameData.pets[ownedPet.id]
                if (pd == null) 0
                else when {
                    pd.boostedSkill == "all" -> PetBattle.boostPercent(pd.boostPercent, ownedPet.xp)
                    pd.boostedSkill == skill -> PetBattle.boostPercent(pd.boostPercent, ownedPet.xp)
                    pd.boostedSkill == "combat" && skill in Skills.COMBAT -> PetBattle.boostPercent(pd.boostPercent, ownedPet.xp)
                    else -> 0
                }
            }
        }.filterValues { it > 0 }
        acc.awardedCapes += playerRepo.applyMultiSkillResults(bossXpBySkill, rawLoot, coins, perSkillPetBoostPct = perSkillPetBoostPct, sessionId = session.sessionId, grantedItems = loot)
        if (allFoodConsumed.isNotEmpty())   playerRepo.consumeItems(allFoodConsumed)
        if (allArrowsConsumed.isNotEmpty()) playerRepo.consumeItems(allArrowsConsumed)
        if (allRunesConsumed.isNotEmpty())  playerRepo.consumeItems(allRunesConsumed)
        if (bossArrowsRec.isNotEmpty())     playerRepo.addItems(bossArrowsRec)
        if (bossRunesRec.isNotEmpty())      playerRepo.addItems(bossRunesRec)
        for ((f, q) in allFoodConsumed)    acc.combinedFood[f]             = (acc.combinedFood[f] ?: 0) + q
        for ((a, q) in allArrowsConsumed)  acc.combinedArrows[a]           = (acc.combinedArrows[a] ?: 0) + q
        for ((a, q) in bossArrowsRec)      acc.combinedArrowsReclaimed[a]  = (acc.combinedArrowsReclaimed[a] ?: 0) + q
        for ((r, q) in allRunesConsumed)   acc.combinedRunes[r]            = (acc.combinedRunes[r] ?: 0) + q
        for ((r, q) in bossRunesRec)       acc.combinedRunesReclaimed[r]   = (acc.combinedRunesReclaimed[r] ?: 0) + q
        if (won) {
            for ((id, qty) in pets) {
                val pd = gameData.pets[id] ?: continue
                petDropName(pd, qty)?.let { acc.petFoundName = it }
            }
            questRepo.recordCombat(
                dungeonKey   = session.activityKey,
                killsByEnemy = mapOf(session.activityKey to 1),
                loot         = loot,
            )
            acc.dailyKills[session.activityKey] = (acc.dailyKills[session.activityKey] ?: 0) + 1
            acc.combinedKills[session.activityKey] = (acc.combinedKills[session.activityKey] ?: 0) + 1
            playerRepo.recordWeeklyProgress("boss", session.activityKey, 1)
            storyRepo.onBossDefeated(session.activityKey)
            guildRepo.recordGuildCombat(mapOf(session.activityKey to 1), frames.lastOrNull()?.combatStyle?.ifEmpty { "melee" } ?: "melee")
            seasonalEventRepo.recordCombat(mapOf(session.activityKey to 1))
            seasonalEventRepo.recordBossDefeat(session.activityKey)
            for ((item, qty) in loot) acc.combinedItems[item] = (acc.combinedItems[item] ?: 0) + qty
            acc.combinedCoins += coins
            // First Sea Serpent kill completes the Voyage and unlocks Elder Isle travel.
            if (session.activityKey == "sea_serpent") {
                val f = playerRepo.getFlags()
                if (!f.elderIsleUnlocked) {
                    playerRepo.updateFlags(f.copy(seaSerpentDefeated = true, elderIsleUnlocked = true))
                }
            }
        }
        for ((skill, xp) in bossXpBySkill) {
            val petPct = perSkillPetBoostPct[skill] ?: 0
            val withPet = if (petPct > 0) (xp * (1.0 + petPct / 100.0)).toLong() else xp
            acc.combinedXpBySkill[skill] = (acc.combinedXpBySkill[skill] ?: 0L) + prestigeAdjustedXp(skill, withPet, ctx.flags)
        }
    }

    private suspend fun collectDungeonSession(session: SkillSession, frames: List<SessionFrame>, grantXp: Boolean, ctx: CollectContext, acc: CollectAcc) {
        // Elder Isle dungeons route combat XP into the elder pool and bypass every mainland
        // boost/quest hook, matching the bonus-flow rule. Loot lands in shared inventory.
        if (session.isElderSession || sessionIsIsleByActivity(session)) {
            val elderXpPerSkill = mutableMapOf<String, Long>()
            val elderItems      = mutableMapOf<String, Int>()
            val elderKills      = mutableMapOf<String, Int>()
            val elderFood       = mutableMapOf<String, Int>()
            val elderArrows     = mutableMapOf<String, Int>()
            val elderRunes      = mutableMapOf<String, Int>()
            val elderDied       = frames.any { it.died }
            if (elderDied) acc.anyDied = true
            for (frame in frames) {
                for ((skill, xp) in frame.xpBySkill)  elderXpPerSkill[skill] = (elderXpPerSkill[skill] ?: 0L) + xp
                for ((item, qty) in frame.items)       elderItems[item]       = (elderItems[item] ?: 0) + qty
                for ((e, k) in frame.killsByEnemy)     elderKills[e]          = (elderKills[e] ?: 0) + k
                for ((f, q) in frame.foodConsumed)     elderFood[f]           = (elderFood[f] ?: 0) + q
                for ((a, q) in frame.arrowsConsumed)   elderArrows[a]         = (elderArrows[a] ?: 0) + q
                for ((r, q) in frame.runesConsumed)    elderRunes[r]          = (elderRunes[r] ?: 0) + q
            }
            val elderCoins = elderItems.remove("coins")?.toLong() ?: 0L
            val elderPets = elderItems.filterKeys { it in ctx.petIds }
            val elderLoot = elderItems.filterKeys { it !in ctx.petIds }
            if (!grantXp) elderXpPerSkill.clear()
            val elderXpGranted = playerRepo.applyElderMultiSkillResults(elderXpPerSkill, elderLoot, elderCoins)
            for ((id, qty) in elderPets) {
                val pd = gameData.pets[id] ?: continue
                petDropName(pd, qty)?.let { acc.petFoundName = it }
            }
            val skillLvls = playerRepo.getSkillLevels()
            val elderArrowsRec = elderArrows.mapValues { (_, qty) -> (qty * (reclaimChance(skillLvls[Skills.RANGED] ?: 1) + boostRepo.arrowReclaimBonus(ctx.flags)).coerceAtMost(0.95)).toInt() }.filterValues { it > 0 }
            val elderRunesRec  = elderRunes.mapValues  { (_, qty) -> (qty * (reclaimChance(skillLvls[Skills.MAGIC] ?: 1) + boostRepo.runeReclaimBonus(ctx.flags)).coerceAtMost(0.95)).toInt() }.filterValues { it > 0 }
            if (elderFood.isNotEmpty())       playerRepo.consumeItems(elderFood)
            if (elderArrows.isNotEmpty())     playerRepo.consumeItems(elderArrows)
            if (elderRunes.isNotEmpty())      playerRepo.consumeItems(elderRunes)
            if (elderArrowsRec.isNotEmpty())  playerRepo.addItems(elderArrowsRec)
            if (elderRunesRec.isNotEmpty())   playerRepo.addItems(elderRunesRec)
            // Isle dungeon runs feed the story quest counters (dungeonRuns[key]) even though
            // mainland questRepo/guildRepo hooks stay walled off, per bonus-flow rule.
            // Without this the Voyage/Landing/Ascent quests stay at 0 forever.
            if (!elderDied) playerRepo.incrementDungeonRun(session.activityKey)
            if (elderKills.isNotEmpty()) {
                for ((e, k) in elderKills) acc.dailyKills[e] = (acc.dailyKills[e] ?: 0) + k
            }
            val elderRunFlags = playerRepo.getFlags()
            playerRepo.updateFlags(elderRunFlags.copy(
                dungeonLastRunStats = elderRunFlags.dungeonLastRunStats + (session.activityKey to DungeonRunStats(
                    foodConsumed = elderFood.values.sum(),
                    killCount    = elderKills.values.sum(),
                    survived     = !elderDied,
                ))
            ))
            for ((skill, xp) in elderXpGranted) {
                acc.combinedXpBySkill[skill] = (acc.combinedXpBySkill[skill] ?: 0L) + xp
                acc.combinedIsleXpBySkill[skill] = (acc.combinedIsleXpBySkill[skill] ?: 0L) + xp
            }
            for ((item, qty) in elderLoot)       acc.combinedItems[item]      = (acc.combinedItems[item] ?: 0) + qty
            for ((e, k) in elderKills)           acc.combinedKills[e]         = (acc.combinedKills[e] ?: 0) + k
            for ((f, q) in elderFood)            acc.combinedFood[f]          = (acc.combinedFood[f] ?: 0) + q
            for ((a, q) in elderArrows)          acc.combinedArrows[a]        = (acc.combinedArrows[a] ?: 0) + q
            for ((a, q) in elderArrowsRec)       acc.combinedArrowsReclaimed[a] = (acc.combinedArrowsReclaimed[a] ?: 0) + q
            for ((r, q) in elderRunes)           acc.combinedRunes[r]         = (acc.combinedRunes[r] ?: 0) + q
            for ((r, q) in elderRunesRec)        acc.combinedRunesReclaimed[r] = (acc.combinedRunesReclaimed[r] ?: 0) + q
            acc.combinedCoins += elderCoins
            return
        }
        val xpPerSkill = mutableMapOf<String, Long>()
        val its        = mutableMapOf<String, Int>()
        val kills      = mutableMapOf<String, Int>()
        val food   = mutableMapOf<String, Int>()
        val arrows = mutableMapOf<String, Int>()
        val runes  = mutableMapOf<String, Int>()
        val died   = frames.any { it.died }
        if (died) acc.anyDied = true
        for (frame in frames) {
            for ((skill, xp) in frame.xpBySkill)      xpPerSkill[skill] = (xpPerSkill[skill] ?: 0L) + xp
            for ((item, qty) in frame.items)           its[item]         = (its[item] ?: 0) + qty
            for ((e, k) in frame.killsByEnemy)         kills[e]          = (kills[e] ?: 0) + k
            for ((f, q) in frame.foodConsumed)         food[f]           = (food[f] ?: 0) + q
            for ((a, q) in frame.arrowsConsumed)       arrows[a]         = (arrows[a] ?: 0) + q
            for ((r, q) in frame.runesConsumed)        runes[r]          = (runes[r] ?: 0) + q
        }
        for (skill in xpPerSkill.keys) {
            val mult = resolveCapeMultiplier(skill, ctx.equippedCape, ctx.inventory.keys, ctx.flags.townBuildingTiers, ctx.capeScalingBySkill, gameData.equipment, ctx.flags.ironman)
            if (mult > 1f) {
                xpPerSkill[skill] = (xpPerSkill[skill]!! * mult.toDouble()).toLong()
            }
        }
        if (died) {
            val keep = boostRepo.deathKeepFraction(ctx.flags)
            xpPerSkill.replaceAll { _, xp -> maxOf(1L, (xp * keep).toLong()) }
            its.replaceAll { _, qty -> maxOf(0, (qty * keep).toInt()) }
            its.entries.removeIf { it.value == 0 }
        }
        val coins = its.remove("coins")?.toLong() ?: 0L
        val pets  = its.filterKeys { it in ctx.petIds }
        val loot  = mutableMapOf<String, Int>()
        var slayerXp = 0L
        for ((enemy, k) in kills) slayerXp += slayerRepo.recordKills(enemy, k)
        if (slayerXp > 0L) xpPerSkill[Skills.SLAYER] = (xpPerSkill[Skills.SLAYER] ?: 0L) + slayerXp
        val combatStyle = detectCombatStyle(xpPerSkill)
        if (!grantXp) xpPerSkill.clear()
        acc.awardedCapes += playerRepo.applyMultiSkillResults(xpPerSkill, its.filterKeys { it !in ctx.petIds }, coins, sessionId = session.sessionId, grantedItems = loot)
        for ((id, qty) in pets) {
            val pd = gameData.pets[id] ?: continue
            petDropName(pd, qty)?.let { acc.petFoundName = it }
        }
        playerRepo.recordHardRun(session.activityKey, died, kills.values.sum())?.let { acc.hardRuns += it }
        if (!died) {
            questRepo.recordCombat(
                dungeonKey         = session.activityKey,
                killsByEnemy       = kills,
                loot               = loot,
                combatStyle        = combatStyle,
                foodConsumedTotal  = food.values.sum(),
            )
            playerRepo.incrementDungeonRun(session.activityKey)
            storyRepo.onDungeonCleared(session.activityKey)
            if (kills.isNotEmpty()) {
                for ((e, k) in kills) acc.dailyKills[e] = (acc.dailyKills[e] ?: 0) + k
                guildRepo.recordGuildCombat(kills, combatStyle)
                seasonalEventRepo.recordCombat(kills)
            }
            seasonalEventRepo.recordExpeditionCompletion(session.activityKey)
        }
        val skillLvls      = playerRepo.getSkillLevels()
        val arrowsReclaimed = arrows.mapValues { (_, qty) -> (qty * (reclaimChance(skillLvls[Skills.RANGED] ?: 1) + boostRepo.arrowReclaimBonus(ctx.flags)).coerceAtMost(0.95)).toInt() }.filterValues { it > 0 }
        val runesReclaimed  = runes.mapValues  { (_, qty) -> (qty * (reclaimChance(skillLvls[Skills.MAGIC] ?: 1) + boostRepo.runeReclaimBonus(ctx.flags)).coerceAtMost(0.95)).toInt() }.filterValues { it > 0 }
        if (food.isNotEmpty())          playerRepo.consumeItems(food)
        if (arrows.isNotEmpty())        playerRepo.consumeItems(arrows)
        if (runes.isNotEmpty())         playerRepo.consumeItems(runes)
        if (arrowsReclaimed.isNotEmpty()) playerRepo.addItems(arrowsReclaimed)
        if (runesReclaimed.isNotEmpty())  playerRepo.addItems(runesReclaimed)
        val dungeonRunFlags = playerRepo.getFlags()
        playerRepo.updateFlags(dungeonRunFlags.copy(
            dungeonLastRunStats = dungeonRunFlags.dungeonLastRunStats + (session.activityKey to DungeonRunStats(
                foodConsumed = food.values.sum(),
                killCount    = kills.values.sum(),
                survived     = !died,
            ))
        ))
        for ((skill, xp) in xpPerSkill) {
            acc.combinedXpBySkill[skill] = (acc.combinedXpBySkill[skill] ?: 0L) + prestigeAdjustedXp(skill, xp, ctx.flags)
        }
        for ((item, qty) in loot)        acc.combinedItems[item]      = (acc.combinedItems[item] ?: 0) + qty
        for ((e, k) in kills)            acc.combinedKills[e]         = (acc.combinedKills[e] ?: 0) + k
        for ((f, q) in food)             acc.combinedFood[f]          = (acc.combinedFood[f] ?: 0) + q
        for ((a, q) in arrows)           acc.combinedArrows[a]         = (acc.combinedArrows[a] ?: 0) + q
        for ((a, q) in arrowsReclaimed)  acc.combinedArrowsReclaimed[a] = (acc.combinedArrowsReclaimed[a] ?: 0) + q
        for ((r, q) in runes)            acc.combinedRunes[r]          = (acc.combinedRunes[r] ?: 0) + q
        for ((r, q) in runesReclaimed)   acc.combinedRunesReclaimed[r] = (acc.combinedRunesReclaimed[r] ?: 0) + q
        acc.combinedCoins += coins
    }

    private suspend fun collectMercantileSession(session: SkillSession, frames: List<SessionFrame>, grantXp: Boolean, ctx: CollectContext, acc: CollectAcc) {
        val totalXp    = if (grantXp) frames.sumOf { it.xpGain.toLong() } else 0L
        val coinReturn = frames.sumOf { (it.items["_coins"] ?: 0).toLong() }
        val mercantileCapeMult    = resolveCapeMultiplier(Skills.MERCANTILE, ctx.equippedCape, ctx.inventory.keys, ctx.flags.townBuildingTiers, ctx.capeScalingBySkill, gameData.equipment, ctx.flags.ironman)
        val mercantilePrestigeMult = boostRepo.coinMultiplier(Skills.MERCANTILE, ctx.flags).toFloat()
        // acc.combinedCoins must stay pre-blessing here, like every other skill's coin
        // total below -- the summary popup applies ctx.blessingCoinMult to acc.combinedCoins
        // once already (see displayedCoins), so baking blessing in twice inflated the
        // shown total without it ever landing in the real balance (issue #1192).
        val coinReturnPreBlessing = (coinReturn.toDouble() * mercantileCapeMult * mercantilePrestigeMult).toLong()
        val coinReturnBoosted = (coinReturnPreBlessing * ctx.blessingCoinMult).toLong()
        acc.awardedCapes += playerRepo.applySessionResults(Skills.MERCANTILE, totalXp, emptyMap(), sessionId = session.sessionId)
        playerRepo.addCoins(coinReturnBoosted)
        guildRepo.recordGuildTrade(session.activityKey, coinReturnBoosted)
        val pets = frames.asSequence().flatMap { it.items.keys }.filter { it in ctx.petIds }.toSet()
        for (id in pets) {
            val pd = gameData.pets[id] ?: continue
            petDropName(pd)?.let { acc.petFoundName = it }
        }
        playerRepo.recordWeeklyProgress("mercantile", session.activityKey, frames.size)
        acc.combinedXpBySkill[Skills.MERCANTILE] = (acc.combinedXpBySkill[Skills.MERCANTILE] ?: 0L) + prestigeAdjustedXp(Skills.MERCANTILE, totalXp, ctx.flags)
        acc.combinedCoins += coinReturnPreBlessing
    }

    /**
     * XP as the payout actually grants it: applySessionResults bakes prestige xp_pct into the
     * granted amount, so every summary line fed from raw frame XP must bake it in too or the
     * dialog understates what was paid (issue #1790).
     */
    private fun prestigeAdjustedXp(skill: String, xp: Long, flags: PlayerFlags, isElder: Boolean = false): Long {
        val prestigeMult = 1.0 + boostRepo.prestigeXpPct(skill, flags) / 100.0
        return displayStoredXp(xp, prestigeMult, sigilXpMult(flags.embeddedSigils), isElder)
    }

    private suspend fun collectGenericSkillSession(session: SkillSession, frames: List<SessionFrame>, grantXp: Boolean, ctx: CollectContext, acc: CollectAcc) {
        val totalXp = if (grantXp) frames.sumOf { it.xpGain.toLong() } else 0L
        val its     = mutableMapOf<String, Int>()
        for (frame in frames) for ((item, qty) in frame.items) its[item] = (its[item] ?: 0) + qty
        // Elder Isle sessions bypass every mainland boost/cape/heirloom path and write XP into
        // the elder pool. The isle economy is walled off from mainland modifiers, per the
        // bonus-flow rule in the design doc.
        if (session.isElderSession || sessionIsIsleByActivity(session)) {
            val elderPets = its.filterKeys { it in ctx.petIds }
            val elderLoot = its.filterKeys { it != "coins" && it !in ctx.petIds }
            val elderXpGranted = playerRepo.applyElderSessionResults(session.skillName, totalXp, elderLoot)
            for ((id, qty) in elderPets) {
                val pd = gameData.pets[id] ?: continue
                petDropName(pd, qty)?.let { acc.petFoundName = it }
            }
            acc.combinedXpBySkill[session.skillName] = (acc.combinedXpBySkill[session.skillName] ?: 0L) + elderXpGranted
            acc.combinedIsleXpBySkill[session.skillName] = (acc.combinedIsleXpBySkill[session.skillName] ?: 0L) + elderXpGranted
            for ((item, qty) in elderLoot) acc.combinedItems[item] = (acc.combinedItems[item] ?: 0) + qty
            return
        }
        val coinsFromItems = (its.remove("coins") ?: 0).toLong()
        if (coinsFromItems > 0) {
            val coinsBoosted = (coinsFromItems * boostRepo.coinMultiplier(session.skillName, ctx.flags)).toLong()
            playerRepo.addCoins(coinsBoosted)
            acc.combinedCoins += coinsBoosted
        }
        val pets       = its.filterKeys { it in ctx.petIds }
        val rawRegular = its.filterKeys { it !in ctx.petIds }
        val capeMult   = resolveCapeMultiplier(session.skillName, ctx.equippedCape, ctx.inventory.keys, ctx.flags.townBuildingTiers, ctx.capeScalingBySkill, gameData.equipment, ctx.flags.ironman)
        // Prestige yield nodes plus the flow-state ramp scale gathered items (v1.14.0).
        val sessionDurMs = (session.endsAt - session.startedAt).coerceAtLeast(0L)
        val prestigeItemMult = boostRepo.yieldMultiplier(session.skillName, ctx.flags) *
            boostRepo.flowMultiplier(session.skillName, ctx.flags, boostRepo.flowElapsedMs(ctx.flags, session.skillName, sessionDurMs))
        val itemMult    = (if (capeMult > 1f && rawRegular.isNotEmpty()) capeMult.toDouble() else 1.0) * prestigeItemMult
        val effectiveXp = if (capeMult > 1f && rawRegular.isEmpty()) (totalXp.toDouble() * capeMult).toLong() else totalXp
        val preSigil    = if (itemMult > 1.0 && rawRegular.isNotEmpty()) rawRegular.mapValues { (_, qty) -> (qty * itemMult).roundToInt().coerceAtLeast(qty) } else rawRegular
        // Sigil loot stones scale inside the repo; track what it actually granted (issue: Emerald
        // bonus missing from the collect summary and quest progress).
        val regular     = mutableMapOf<String, Int>()
        acc.awardedCapes += playerRepo.applySessionResults(session.skillName, effectiveXp, preSigil, sessionId = session.sessionId, grantedItems = regular)
        storyRepo.onSessionCollected(session.skillName, session.activityKey, regular)
        when (session.skillName) {
            in COLLECT_GATHERING_SKILLS -> {
                questRepo.recordGathering(session.skillName, regular)
                playerRepo.recordDailyGathering(regular)
                seasonalEventRepo.recordGathering(regular)
                when (session.skillName) {
                    Skills.AGILITY      -> {
                        guildRepo.recordGuildSessions(session.activityKey)
                        playerRepo.recordWeeklyProgress("agility", session.activityKey, frames.size)
                    }
                    Skills.RUNECRAFTING -> guildRepo.recordGuildCrafting(session.skillName, regular)
                    else                -> guildRepo.recordGuildGathering(session.skillName, regular)
                }
            }
            in COLLECT_CRAFTING_SKILLS  -> {
                questRepo.recordCrafting(session.skillName, regular)
                playerRepo.recordDailyCrafting(regular)
                guildRepo.recordGuildCrafting(session.skillName, regular)
                seasonalEventRepo.recordCrafting(regular)
            }
            Skills.THIEVING    -> {
                val successCount = frames.count { it.success }
                questRepo.recordThieving(session.activityKey, successCount, regular.filterKeys { it != "coins" })
                guildRepo.recordGuildThieving(session.activityKey, successCount)
            }
            Skills.PRAYER      -> {
                val buried = frames.sumOf { it.kills }
                val isAshSession = gameData.bones[session.activityKey]?.isAsh == true
                if (!isAshSession) {
                    questRepo.recordBuried(buried)
                    guildRepo.recordGuildPrayer(buried)
                    playerRepo.recordDailyPrayer(buried)
                }
            }
            Skills.FARMING     -> guildRepo.recordGuildGathering(Skills.FARMING, regular)
        }
        for ((id, qty) in pets) {
            val pd = gameData.pets[id] ?: continue
            petDropName(pd, qty)?.let { acc.petFoundName = it }
        }
        acc.combinedXpBySkill[session.skillName] = (acc.combinedXpBySkill[session.skillName] ?: 0L) + prestigeAdjustedXp(session.skillName, effectiveXp, ctx.flags, session.isElderSession)
        for ((item, qty) in regular) acc.combinedItems[item] = (acc.combinedItems[item] ?: 0) + qty
        if (session.skillName == Skills.PRAYER) {
            val count = frames.sumOf { it.kills }
            val name  = GameStrings.itemName(context, session.activityKey)
            acc.combinedBones[name] = (acc.combinedBones[name] ?: 0) + count
        }
    }


    fun onSessionExpiredLocally(sessionId: String) {
        viewModelScope.launch {
            if (sessionRepo.getSession(sessionId)?.completed != false) return@launch
            // Fires at endsAt, which for a boss is the time limit, not the kill. Starting the
            // next session here unbackdated threw away every fight a chain owed for the time
            // the app was closed, so hand off to the watchdog's catch-up (issue #2263).
            sessionRepo.completeOverdueSessions(queuedSessionStarter)
        }
    }

    fun bossEmoji(activityKey: String): String? = gameData.combatBoss(activityKey)?.emoji

    fun bossDurationMinutes(activityKey: String): Int? = gameData.combatBoss(activityKey)?.durationMinutes

    /** Race -> skills with race-locked prestige branches, for the character setup sheet. */
    val raceProficiencies: Map<String, List<String>> by lazy {
        PrestigeBoosts.raceProficiencies(gameData.prestigeTrees)
    }

    fun repeatActiveSession() {
        viewModelScope.launch {
            val session = sessionRepo.getActiveSession() ?: return@launch
            // Repeat must respect the same combat level gate as starting fresh, or a
            // prestiged player can chain content far above their level (issue #1542).
            // Raid bosses are exempt: their level is flavor, mercenaries are the bar.
            if (session.skillName == "combat" || session.skillName == "boss") {
                val gateLevels: Map<String, Int> = json.decodeFromString(playerRepo.getOrCreatePlayer().skillLevels)
                val requiredLvl = when (session.skillName) {
                    "combat" -> gameData.dungeons[session.activityKey]?.let { it.recommendedLevel - UNLOCK_TOLERANCE }
                    else     -> gameData.bosses[session.activityKey]?.takeIf { !it.raid }?.combatLevelRequired
                }
                if (requiredLvl != null && combatLevelFrom(gateLevels) < requiredLvl) {
                    val blockedName = if (session.skillName == "combat") GameStrings.dungeonName(context, session.activityKey)
                                      else GameStrings.bossName(context, session.activityKey)
                    _extra.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.repeat_blocked_level, blockedName)) }
                    return@launch
                }
            }
            val craftingSkills = setOf(Skills.SMITHING, Skills.COOKING, Skills.FLETCHING,
                Skills.CRAFTING, Skills.HERBLORE, Skills.FIREMAKING, Skills.RUNECRAFTING, Skills.PRAYER,
                Skills.CONSTRUCTION, Skills.ENCHANTING)
            val frames = json.decodeFromString<List<SessionFrame>>(session.frames)
            val qty = if (session.skillName in craftingSkills)
                frames.sumOf { it.kills } else 0
            val flags = playerRepo.getFlags()
            val nextTowerFloor = if (session.skillName == "tower") {
                val lastQueuedFloor = flags.sessionQueue
                    .lastOrNull { it.skillName == "tower" }
                    ?.activityKey?.removePrefix("tower_floor_")?.toIntOrNull()
                val runningFloor = lastQueuedFloor
                    ?: session.activityKey.removePrefix("tower_floor_").toIntOrNull()
                    ?: flags.towerCurrentFloor
                runningFloor + 1
            } else null
            val activityKeyForRepeat = if (nextTowerFloor != null) "tower_floor_$nextTowerFloor" else session.activityKey
            val displayName = when (session.skillName) {
                "combat"     -> GameStrings.dungeonName(context, session.activityKey)
                "boss"       -> GameStrings.bossName(context, session.activityKey)
                "expedition" -> gameData.skillingDungeons[session.activityKey]?.displayName ?: session.activityKey
                "tower"      -> "Infinite Tower: Floor $nextTowerFloor"
                else         -> session.skillName.toTitleCase()
            }
            val coinCostForRepeat = if (session.skillName == Skills.MERCANTILE) {
                gameData.tradeRoutes.firstOrNull { it.id == session.activityKey }?.coinCost?.toLong() ?: 0L
            } else 0L
            if (coinCostForRepeat > 0) {
                val ok = playerRepo.spendCoins(coinCostForRepeat)
                if (!ok) {
                    _extra.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.home_not_enough_coins_repeat, displayName)) }
                    return@launch
                }
            }
            val materials = playerSessionMaterials(session.skillName, session.activityKey, qty, gameData)
            if (materials != null) {
                val ok = playerRepo.consumeItems(materials)
                if (!ok) {
                    if (coinCostForRepeat > 0) playerRepo.addCoins(coinCostForRepeat)
                    _extra.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.home_not_enough_materials_repeat, displayName)) }
                    return@launch
                }
            }
            val isCombat = session.skillName == "combat" || session.skillName == "boss"
            val player = playerRepo.getOrCreatePlayer()
            val weaponSlot = if (isCombat) {
                val equipped: Map<String, String?> = json.decodeFromString(player.equipped)
                // The repeat fights in the style this session used, not whatever the Combat
                // screen has selected now (issue #2199), while that style still has a weapon.
                val sessionStyle = sessionCombatStyle(frames, gameData.equipment)
                EquipSlot.WEAPON_SLOTS
                    .firstOrNull { EquipSlot.combatStyleForSlot(it) == sessionStyle && equipped[it] != null }
                    ?: flags.activeWeaponSlot
                    ?: EquipSlot.WEAPON_SLOTS.firstOrNull { equipped[it] != null }
                    ?: EquipSlot.WEAPON_ATK
            } else null
            val xpQueueMult = predictionXpMult(flags.ironman, session.isElderSession, (if (flags.xpBoostExpiresAt > System.currentTimeMillis()) 2.0 else 1.0) * ChurchRepository.xpMultiplier(flags, blessingPrayerCapeMult(player, flags, gameData), gameData.blessings))
            val rawXpGain = frames.sumOf { it.xpGain.toLong() }
            // The original fight/run count isn't stored on the session itself, only in the
            // repeat-chain flags set when it was first started -- carry it forward so
            // repeating a 100-fight boss session queues 100 more, not just 1 (issue #1188).
            val repeatCount = when (session.skillName) {
                "boss"   -> flags.activeBossRepeatTotal.takeIf { it > 0 } ?: 1
                "combat" -> flags.activeDungeonRepeatTotal.takeIf { it > 0 } ?: 1
                else     -> 1
            }
            val enqueued = playerRepo.enqueueAction(QueuedAction(
                skillName           = session.skillName,
                activityKey         = activityKeyForRepeat,
                skillDisplayName    = displayName,
                isElderSession      = session.isElderSession,
                qty                 = qty,
                repeatCount         = repeatCount,
                estimatedDurationMs = session.endsAt - session.startedAt,
                estimatedXpGain     = if (session.skillName in listOf("carnival", "expedition", "tower")) 0L
                                      else if (session.isElderSession) isleFramesXp(frames, session.skillName, flags.elderSkillLevels, flags.embeddedSigils)
                                      else (rawXpGain * xpQueueMult).toLong(),
                xpBoostMultAtQueue  = xpQueueMult,
                weaponSlot          = weaponSlot,
                equippedSnapshot    = if (isCombat) player.equipped else null,
                spellName           = flags.activeSpell,
                arrowsKey           = flags.equippedArrows,
                potionKey           = flags.activePotionKey,
                coinRefund          = coinCostForRepeat,
            ))
            if (enqueued && nextTowerFloor != null) reconcileTowerQueue()
            if (!enqueued) {
                if (coinCostForRepeat > 0) playerRepo.addCoins(coinCostForRepeat)
                if (materials != null) playerRepo.addItems(materials)
            }
            // Combat/boss/expedition/tower/carnival already have a specific name baked into
            // displayName above; every other skill only has its skill name there, so the queued
            // message would otherwise drop the specific activity (e.g. "Fishing" instead of
            // "Fishing — Raw Salmon") that the direct-queue path already shows (issue #1168).
            val queueMessage = when (session.skillName) {
                "combat", "boss", "expedition", "tower", "carnival" ->
                    context.withAppLocale().getString(R.string.snackbar_added_to_queue, displayName)
                else -> context.withAppLocale().getString(
                    R.string.skill_added_to_queue_activity,
                    GameStrings.skillName(context, session.skillName),
                    GameStrings.activityName(context, session.skillName, session.activityKey),
                )
            }
            _extra.update {
                it.copy(snackbarMessage = if (enqueued) queueMessage else context.withAppLocale().getString(R.string.snackbar_queue_full))
            }
        }
    }

    fun blueprintStepOutput(step: BlueprintStep): String? =
        blueprintRepo.specFor(step, uiState.value.skillLevels)?.output

    fun resumeBlueprint(runId: String) {
        viewModelScope.launch {
            blueprintRepo.resume(runId)
            queuedSessionStarter.startNextQueued()
        }
    }

    fun cancelBlueprint(runId: String) {
        viewModelScope.launch {
            blueprintRepo.cancel(runId)
            queuedSessionStarter.startNextQueued()
        }
    }

    fun abandonSession() {
        viewModelScope.launch {
            val session = sessionRepo.getActiveSession() ?: return@launch
            // A blueprint step's materials belong to its run, which refunds them itself.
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
                val storedMats: Map<String, Int>? = session.consumedMaterials?.let {
                    try { json.decodeFromString<Map<String, Int>>(it) } catch (_: Exception) { null }
                }
                if (!storedMats.isNullOrEmpty()) {
                    playerRepo.addItems(storedMats)
                } else {
                    playerSessionMaterials(session.skillName, session.activityKey, frames.sumOf { it.kills }, gameData)
                        ?.let { playerRepo.addItems(it) }
                }
            }
            if (session.catalystKey != null && session.catalystQty > 0) {
                playerRepo.addItem(session.catalystKey, session.catalystQty)
            }
            sessionRepo.abandonSession(session.sessionId)
            if (session.skillName == "boss") playerRepo.clearActiveBossRepeat()
            if (session.skillName == "combat") playerRepo.clearActiveDungeonRepeat()
            queuedSessionStarter.startNextQueued()
            reconcileTowerQueue()
        }
    }

    fun debugFinishSession() {
        viewModelScope.launch {
            queuedSessionStarter.debugFinishActiveSessionWithRepeats()
        }
    }

    fun debugFinishWorkerSession(slot: Int = 1) {
        viewModelScope.launch {
            val session = sessionRepo.getActiveWorkerSession(slot) ?: return@launch
            sessionRepo.markCompleted(session.sessionId)
        }
    }

    fun onWorkerSessionExpiredLocally(sessionId: String) {
        viewModelScope.launch {
            val session = sessionRepo.getSession(sessionId) ?: return@launch
            if (!session.completed && sessionRepo.hasTrustedClock(session)) {
                sessionRepo.markCompleted(sessionId)
                workerStarter.startNextQueued(session.workerSlot.coerceAtLeast(1))
            }
        }
    }

    fun collectWorkerSession() {
        viewModelScope.launch { saveSlotRepo.collectOrNull {
            sessionRepo.markAllExpiredWorkerSessions()
            for (slot in 1..2) {
                val latest = sessionRepo.getActiveWorkerSession(slot)
                if (latest != null && !latest.completed && System.currentTimeMillis() >= latest.endsAt && sessionRepo.hasTrustedClock(latest)) {
                    sessionRepo.markCompleted(latest.sessionId)
                }
            }

            // A worker mid-blueprint keeps working: collecting would end the hire before the run does.
            val blueprintState = blueprintRepo.state()
            val slot1Sessions = if (blueprintState.activeRun(Blueprints.workerRunKey(1)) != null) emptyList()
                                else sessionRepo.getAllCompletedWorkerSessions(1)
            val slot2Sessions = if (blueprintState.activeRun(Blueprints.workerRunKey(2)) != null) emptyList()
                                else sessionRepo.getAllCompletedWorkerSessions(2)
            val sessions = slot1Sessions + slot2Sessions
            if (sessions.isEmpty()) return@launch

            val petIds = gameData.pets.keys
            val workerPlayer = playerRepo.getOrCreatePlayer()
            val flags: PlayerFlags = json.decodeFromString(workerPlayer.flags)
            val boostFactorFor   = { skill: String -> boostRepo.xpBoostFactor(skill, flags) }
            val workerCapeMult   = blessingPrayerCapeMult(workerPlayer, flags, gameData)
            val blessingXpMult   = if (flags.ironman) 1.0f else ChurchRepository.xpMultiplier(flags, workerCapeMult, gameData.blessings)
            val blessingChurchCoinMult = if (flags.ironman) 1.0f else ChurchRepository.coinMultiplier(flags, workerCapeMult, gameData.blessings)
            val petCoinMult = if (flags.ironman) 1.0f else PlayerRepository.gooseCoinMultiplier(json.decodeFromString<List<OwnedPet>>(workerPlayer.pets)).toFloat()
            val blessingCoinMult = blessingChurchCoinMult * petCoinMult
            val innXpMult        = townRepo.workerXpMultiplier(flags)
            val workerOwnedPets: List<OwnedPet> = PetBattle.boostingPets(
                try { json.decodeFromString(workerPlayer.pets) } catch (_: Exception) { emptyList() }, flags.ironman)

            val combinedXpBySkill = mutableMapOf<String, Long>()
            val combinedItems     = mutableMapOf<String, Int>()
            val combinedKills     = mutableMapOf<String, Int>()
            var combinedCoins     = 0L
            var anyDied           = false
            var petFoundName: String? = null
            val awardedCapes = mutableListOf<String>()

            val gatheringSkills = setOf(Skills.MINING, Skills.WOODCUTTING, Skills.FISHING, Skills.AGILITY)
            val craftingSkills  = setOf(Skills.SMITHING, Skills.COOKING, Skills.FLETCHING, Skills.CRAFTING, Skills.HERBLORE, Skills.FIREMAKING, Skills.RUNECRAFTING)

            val currentLevelsForVoidCheck = playerRepo.getSkillLevels()
            for (session in sessions) {
                // Prestige mid-session forfeits only the XP (zeroed at the frame level here —
                // no combat-style detection in the worker path needs the raw values).
                val grantXp = isSkillSessionStillEligible(session, currentLevelsForVoidCheck, gameData)
                val frames: List<SessionFrame> = json.decodeFromString<List<SessionFrame>>(session.frames)
                    .let { if (grantXp) it else it.map { f -> f.copy(xpGain = 0, xpBySkill = emptyMap()) } }
                val mult = session.efficiencyMultiplier

                when (session.skillName) {
                    "boss" -> {
                        val frame = frames.lastOrNull() ?: continue
                        val won = frame.kills > 0 || frame.killsByEnemy.isNotEmpty()
                        if (won) {
                            val its   = frame.items.toMutableMap()
                            val coins = its.remove("coins")?.toLong() ?: 0L
                            val pets  = its.filterKeys { it in petIds }
                            val loot  = its.filterKeys { it !in petIds }
                            val workerBossXp = mutableMapOf<String, Long>()
                            for (f in frames) f.xpBySkill.forEach { (k, v) -> workerBossXp[k] = (workerBossXp[k] ?: 0L) + v }
                            val workerBossPetBoost = workerBossXp.keys.associateWith { skill ->
                                workerOwnedPets.sumOf { ownedPet ->
                                    val pd = gameData.pets[ownedPet.id]
                                    if (pd == null) 0
                                    else when {
                                        pd.boostedSkill == "all" -> PetBattle.boostPercent(pd.boostPercent, ownedPet.xp)
                                        pd.boostedSkill == skill -> PetBattle.boostPercent(pd.boostPercent, ownedPet.xp)
                                        pd.boostedSkill == "combat" && skill in Skills.COMBAT -> PetBattle.boostPercent(pd.boostPercent, ownedPet.xp)
                                        else -> 0
                                    }
                                }
                            }.filterValues { it > 0 }
                            val granted = mutableMapOf<String, Int>()
                            awardedCapes += playerRepo.applyMultiSkillResults(workerBossXp, loot, coins, mult, workerBossPetBoost, sessionId = session.sessionId, grantedItems = granted)
                            for ((id, qty) in pets) {
                                val pd = gameData.pets[id] ?: continue
                                petDropName(pd, qty)?.let { petFoundName = it }
                            }
                            for ((skill, xp) in workerBossXp) {
                                val petPct = workerBossPetBoost[skill] ?: 0
                                val withPet = if (petPct > 0) (xp * (1.0 + petPct / 100.0)).toLong() else xp
                                combinedXpBySkill[skill] = (combinedXpBySkill[skill] ?: 0L) + prestigeAdjustedXp(skill, withPet, flags)
                            }
                            for ((item, qty) in granted) combinedItems[item] = (combinedItems[item] ?: 0) + qty
                            combinedCoins += coins
                            combinedKills[session.activityKey] = (combinedKills[session.activityKey] ?: 0) + 1
                        }
                    }
                    "combat" -> {
                        val xpPerSkill = mutableMapOf<String, Long>()
                        val its        = mutableMapOf<String, Int>()
                        val kills      = mutableMapOf<String, Int>()
                        val died       = frames.any { it.died }
                        if (died) anyDied = true
                        for (frame in frames) {
                            for ((skill, xp) in frame.xpBySkill) xpPerSkill[skill] = (xpPerSkill[skill] ?: 0L) + xp
                            for ((item, qty) in frame.items)      its[item]         = (its[item] ?: 0) + qty
                            for ((e, k) in frame.killsByEnemy)    kills[e]          = (kills[e] ?: 0) + k
                        }
                        if (died) {
                            val keep = boostRepo.deathKeepFraction(flags)
                            xpPerSkill.replaceAll { _, xp -> maxOf(1L, (xp * keep).toLong()) }
                            its.replaceAll { _, qty -> maxOf(0, (qty * keep).toInt()) }
                            its.entries.removeIf { it.value == 0 }
                        }
                        val coins = (its.remove("coins")?.toLong() ?: 0L).let { if (died) maxOf(0L, (it * boostRepo.deathKeepFraction(flags)).toLong()) else it }
                        val pets  = its.filterKeys { it in petIds }
                        val loot  = its.filterKeys { it !in petIds }
                        val granted = mutableMapOf<String, Int>()
                        awardedCapes += playerRepo.applyMultiSkillResults(xpPerSkill, loot, coins, mult, sessionId = session.sessionId, grantedItems = granted)
                        for ((id, qty) in pets) {
                            val pd = gameData.pets[id] ?: continue
                            petDropName(pd, qty)?.let { petFoundName = it }
                        }
                        if (!died) {
                            playerRepo.incrementDungeonRun(session.activityKey)
                        }
                        for ((skill, xp) in xpPerSkill) {
                            combinedXpBySkill[skill] = (combinedXpBySkill[skill] ?: 0L) + prestigeAdjustedXp(skill, xp, flags)
                        }
                        for ((item, qty) in granted)     combinedItems[item]      = (combinedItems[item] ?: 0) + qty
                        for ((e, k) in kills)            combinedKills[e]         = (combinedKills[e] ?: 0) + k
                        combinedCoins += coins
                    }
                    Skills.MERCANTILE -> {
                        val totalXp = (frames.sumOf { it.xpGain.toLong() } * innXpMult).toLong()
                        val coinReturn = frames.sumOf { (it.items["_coins"] ?: 0).toLong() }
                        val coins = (coinReturn * mult * boostRepo.coinMultiplier(Skills.MERCANTILE, flags)).toLong()
                        awardedCapes += playerRepo.applySessionResults(Skills.MERCANTILE, totalXp, emptyMap(), mult, sessionId = session.sessionId)
                        playerRepo.addCoins(coins)
                        combinedCoins += coins
                        val scaledXp = if (mult == 1.0f) totalXp else (totalXp * mult).toLong()
                        combinedXpBySkill[Skills.MERCANTILE] = (combinedXpBySkill[Skills.MERCANTILE] ?: 0L) + prestigeAdjustedXp(Skills.MERCANTILE, scaledXp, flags)
                    }
                    "expedition" -> {
                        val dungeonData = gameData.skillingDungeons[session.activityKey]
                        val totalXp = frames.sumOf { it.xpGain.toLong() }
                        val its     = mutableMapOf<String, Int>()
                        for (frame in frames) for ((item, qty) in frame.items) its[item] = (its[item] ?: 0) + qty
                        val pets    = its.filterKeys { it in petIds }
                        val regular = its.filterKeys { !it.startsWith("note_") && it !in petIds }
                        val skillName = dungeonData?.skill ?: Skills.MINING
                        val granted = mutableMapOf<String, Int>()
                        awardedCapes += playerRepo.applySessionResults(skillName, totalXp, regular, mult, sessionId = session.sessionId, grantedItems = granted)
                        for ((id, qty) in pets) {
                            val pd = gameData.pets[id] ?: continue
                            petDropName(pd, qty)?.let { petFoundName = it }
                        }
                        val scaledXp      = if (mult == 1.0f) totalXp else (totalXp * mult).toLong()
                        combinedXpBySkill[skillName] = (combinedXpBySkill[skillName] ?: 0L) + prestigeAdjustedXp(skillName, scaledXp, flags)
                        for ((item, qty) in granted) combinedItems[item] = (combinedItems[item] ?: 0) + qty
                    }
                    else -> {
                        val baseXp  = frames.sumOf { it.xpGain.toLong() }
                        val totalXp = (baseXp * innXpMult).toLong()
                        val its     = mutableMapOf<String, Int>()
                        for (frame in frames) for ((item, qty) in frame.items) its[item] = (its[item] ?: 0) + qty
                        val coinsFromItems = (its.remove("coins") ?: 0).toLong()
                        if (coinsFromItems > 0) {
                            val coinsBoosted = (coinsFromItems * boostRepo.coinMultiplier(session.skillName, flags)).toLong()
                            playerRepo.addCoins(coinsBoosted)
                            combinedCoins += coinsBoosted
                        }
                        val pets       = its.filterKeys { it in petIds }
                        val rawRegular = its.filterKeys { it !in petIds }
                        val sessionDurMs = (session.endsAt - session.startedAt).coerceAtLeast(0L)
                        val prestigeItemMult = boostRepo.yieldMultiplier(session.skillName, flags) *
                            boostRepo.flowMultiplier(session.skillName, flags, boostRepo.flowElapsedMs(flags, session.skillName, sessionDurMs))
                        val regular = if (prestigeItemMult > 1.0) rawRegular.mapValues { (_, qty) -> (qty * prestigeItemMult).roundToInt().coerceAtLeast(qty) } else rawRegular
                        val granted = mutableMapOf<String, Int>()
                        awardedCapes += playerRepo.applySessionResults(session.skillName, totalXp, regular, mult, sessionId = session.sessionId, grantedItems = granted)
                        for ((id, qty) in pets) {
                            val pd = gameData.pets[id] ?: continue
                            petDropName(pd, qty)?.let { petFoundName = it }
                        }
                        val scaledXp      = if (mult == 1.0f) totalXp else (totalXp * mult).toLong()
                        combinedXpBySkill[session.skillName] = (combinedXpBySkill[session.skillName] ?: 0L) + prestigeAdjustedXp(session.skillName, scaledXp, flags)
                        for ((item, qty) in granted) combinedItems[item] = (combinedItems[item] ?: 0) + qty
                    }
                }
            }

            for (session in sessions) sessionRepo.deleteSession(session.sessionId)
            val blueprintSettled = blueprintRepo.settleCollected(sessions.mapTo(mutableSetOf()) { it.sessionId })
            combinedItems.dropCounts(blueprintSettled.usedItems)
            if (slot1Sessions.isNotEmpty()) playerRepo.clearHiredWorker(1)
            if (slot2Sessions.isNotEmpty()) playerRepo.clearHiredWorker(2)

            val n    = sessions.size
            val last = sessions.last()
            val title = when {
                blueprintSettled.runNames.size == 1 -> context.withAppLocale().getString(R.string.blueprint_complete_title, blueprintSettled.runNames.first())
                n > 1 -> context.withAppLocale().getString(R.string.worker_sessions_complete_title, n)
                last.skillName == "boss" -> {
                    val bossName = GameStrings.bossName(context, last.activityKey)
                    context.withAppLocale().getString(R.string.worker_boss_defeated_title, bossName)
                }
                last.skillName == "combat" -> {
                    val dungeonName = GameStrings.dungeonName(context, last.activityKey)
                    if (anyDied) context.withAppLocale().getString(R.string.worker_dungeon_died_title, dungeonName)
                    else context.withAppLocale().getString(R.string.worker_dungeon_complete_title, dungeonName)
                }
                else -> context.withAppLocale().getString(
                    R.string.worker_skill_complete_title,
                    GameStrings.skillName(context, last.skillName),
                )
            }

            val useTotalLabel    = n == 1 && combinedXpBySkill.size == 1 && combinedKills.isEmpty()
            val singleXp         = combinedXpBySkill.values.firstOrNull() ?: 0L
            val displayedCoins   = (combinedCoins.toDouble() * blessingCoinMult).toLong()
            val (coinBlessingBonus, coinPetBonus) = splitCoinBonus(combinedCoins, blessingChurchCoinMult, petCoinMult)
            val sortedXpEntries   = combinedXpBySkill.entries.sortedByDescending { it.value }
            val singleXpFactor    = combinedXpBySkill.keys.firstOrNull()?.let(boostFactorFor) ?: 1L
            val xpLineBonuses     = sortedXpEntries.map { (skill, xp) ->
                val base = xp * boostFactorFor(skill)
                ((base.toDouble() * blessingXpMult).toLong() - base).coerceAtLeast(0L)
            }
            val singleXpBonus = run {
                val base = singleXp * singleXpFactor
                ((base.toDouble() * blessingXpMult).toLong() - base).coerceAtLeast(0L)
            }

            val summary = SessionSummary(
                title          = title,
                durationMs     = maxOf(slot1Sessions.sumOf { sessionRepo.realDurationMs(it) }, slot2Sessions.sumOf { sessionRepo.realDurationMs(it) }),
                died           = anyDied,
                xpLines        = if (useTotalLabel) emptyList()
                                 else sortedXpEntries
                                     .map { (skill, xp) -> Pair(GameStrings.skillName(context, skill), "+${((xp * boostFactorFor(skill)).toDouble() * blessingXpMult).toLong().formatXp()} XP") },
                xpLineValues   = if (useTotalLabel) emptyList()
                                 else sortedXpEntries
                                     .map { (skill, xp) -> ((xp * boostFactorFor(skill)).toDouble() * blessingXpMult).toLong() },
                totalXpLabel      = if (useTotalLabel) "+${((singleXp * singleXpFactor).toDouble() * blessingXpMult).toLong().formatXp()} XP" else "",
                totalXpLabelBonus = if (useTotalLabel) singleXpBonus else 0L,
                totalXpValue      = if (useTotalLabel) ((singleXp * singleXpFactor).toDouble() * blessingXpMult).toLong() else 0L,
                itemLines      = combinedItems.entries.sortedByDescending { it.value }
                                     .map { (key, qty) -> Pair(GameStrings.itemName(context,key), "×$qty") },
                coinsGained    = displayedCoins,
                killLines      = combinedKills.entries.sortedByDescending { it.value }
                                     .map { (enemy, kills) -> Pair(enemy, "×$kills") },
                foodConsumedLines = emptyList(),
                boostWasActive   = combinedXpBySkill.keys.any { boostFactorFor(it) > 1L },
                xpLineBoostFactors = if (useTotalLabel) emptyList()
                                     else sortedXpEntries.map { (skill, _) -> boostFactorFor(skill) },
                totalXpBoostFactor = if (useTotalLabel) singleXpFactor else 1L,
                xpLineBonuses    = xpLineBonuses,
                coinBlessingBonus = coinBlessingBonus,
                coinPetBonus      = coinPetBonus,
            )

            val capeMessage = if (awardedCapes.isNotEmpty()) {
                val names = awardedCapes.joinToString(", ") { GameStrings.itemName(context,it) }
                context.withAppLocale().getString(R.string.home_congratulations_received, names)
            } else null
            _extra.update { it.copy(
                workerSummary   = summary,
                snackbarMessage = capeMessage,
                petFoundName    = petFoundName,
            ) }
        } }
    }

    fun dismissWorker(slot: Int = 1) {
        viewModelScope.launch {
            blueprintRepo.state().activeRun(Blueprints.workerRunKey(slot))?.let { blueprintRepo.cancel(it.id) }
            val flags: PlayerFlags = json.decodeFromString(playerRepo.getOrCreatePlayer().flags)
            val worker = if (slot == 2) flags.hiredWorker2 else flags.hiredWorker

            val session = sessionRepo.getActiveWorkerSession(slot)
            if (session != null) {
                val frames: List<SessionFrame> = json.decodeFromString(session.frames)
                val qty = frames.sumOf { it.kills }
                workerMaterialsFor(session.skillName, session.activityKey, qty)
                    ?.let { playerRepo.addItems(it) }
                if (session.catalystKey != null && session.catalystQty > 0) {
                    playerRepo.addItem(session.catalystKey, session.catalystQty)
                }
                if (session.skillName == Skills.MERCANTILE) {
                    gameData.tradeRoutes.firstOrNull { it.id == session.activityKey }
                        ?.let { playerRepo.addCoins(workerTradeCost(it, session.efficiencyMultiplier)) }
                }
                sessionRepo.abandonSession(session.sessionId)
            }

            for (action in worker?.sessionQueue ?: emptyList()) {
                val refund = workerRefundMaterials(action, gameData)
                if (refund.isNotEmpty()) playerRepo.addItems(refund)
                if (action.coinRefund > 0) playerRepo.addCoins(action.coinRefund)
            }

            worker?.tier?.hireCost?.let { playerRepo.addCoins(it) }
            playerRepo.clearHiredWorker(slot)
        }
    }

    private fun workerMaterialsFor(skillName: String, activityKey: String, qty: Int): Map<String, Int>? =
        playerSessionMaterials(skillName, activityKey, qty, gameData)
            ?: null

    fun workerSummaryConsumed() = _extra.update { it.copy(workerSummary = null) }

    fun removeFromQueue(index: Int) {
        val hasTowerActions = uiState.value.sessionQueue.any { it.skillName == "tower" }
        viewModelScope.launch {
            val action = playerRepo.removeFromQueue(index) ?: return@launch
            if (action.coinRefund > 0) playerRepo.addCoins(action.coinRefund)
            if (action.consumedMaterials.isNotEmpty()) {
                playerRepo.addItems(action.consumedMaterials)
            } else {
                playerSessionMaterials(action.skillName, action.activityKey, action.qty, gameData)
                    ?.let { playerRepo.addItems(it) }
            }
            if (action.catalystKey != null && action.catalystQty > 0) {
                playerRepo.addItem(action.catalystKey, action.catalystQty)
            }
            if (hasTowerActions) reconcileTowerQueue()
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val hasTowerActions = uiState.value.sessionQueue.any { it.skillName == "tower" }
        viewModelScope.launch {
            playerRepo.moveQueueItem(fromIndex, toIndex)
            if (hasTowerActions) reconcileTowerQueue()
        }
    }

    fun saveCharacterProfile(name: String, gender: String, race: String, ironman: Boolean? = null) {
        viewModelScope.launch { playerRepo.updateCharacterProfile(name, gender, race, ironman) }
    }

    fun dismissCharacterSetup() {
        viewModelScope.launch { playerRepo.dismissCharacterSetup() }
    }

    fun summaryConsumed() = _extra.update { it.copy(sessionSummary = null) }
    fun snackbarConsumed() = _extra.update { it.copy(snackbarMessage = null) }
    fun petDialogConsumed() = _extra.update { it.copy(petFoundName = null) }

    /** Awards [count] drops of [pd]; the pet drop dialog's name (tagged when a duplicate raised its tier), or null when nothing changed. */
    private suspend fun petDropName(pd: PetData, count: Int = 1): String? = when (playerRepo.awardPet(pd.id, pd.boostPercent, count)) {
        PlayerRepository.PetDrop.NEW       -> GameStrings.petName(context, pd.id)
        PlayerRepository.PetDrop.ASCENDED  -> context.withAppLocale().getString(R.string.pet_drop_ascended, GameStrings.petName(context, pd.id))
        PlayerRepository.PetDrop.DUPLICATE -> null
    }

    fun openJournal() = _extra.update { it.copy(journalSheetOpen = true) }
    fun dismissJournal() = _extra.update { it.copy(journalSheetOpen = false) }

    fun updateNotes(text: String) {
        viewModelScope.launch {
            playerRepo.updateFlags(playerRepo.getFlags().copy(playerNotes = text))
        }
    }

    fun dismissWhatsNew() {
        viewModelScope.launch {
            playerRepo.markWhatsNewSeen(BuildConfig.VERSION_CODE)
        }
    }

    fun toggleTownGridExpanded() {
        viewModelScope.launch {
            val flags = playerRepo.getFlags()
            playerRepo.updateFlags(flags.copy(townGridExpanded = !flags.townGridExpanded))
        }
    }

    /**
     * Set sail to Elder Isle or return to mainland. Blocked while any session is running,
     * so the player is never mid-fight when the whole app UI swaps context.
     */
    fun toggleElderIsleLocation() {
        viewModelScope.launch {
            if (sessionRepo.getActiveSession() != null) {
                _extra.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.elder_isle_sail_blocked_by_session)) }
                return@launch
            }
            val flags = playerRepo.getFlags()
            if (!flags.elderIsleUnlocked && !flags.onElderIsle) {
                // Split the blocked message: pre-Dock vs Dock-built-but-Serpent-alive. The
                // second case is the one players hit after a Dock upgrade, so name the boss.
                val dockBuilt = (flags.townBuildingTiers["dock"] ?: 0) >= 1
                val messageRes = if (dockBuilt && !flags.seaSerpentDefeated)
                    R.string.elder_isle_sail_blocked_serpent
                else R.string.elder_isle_sail_blocked_locked
                _extra.update { it.copy(snackbarMessage = context.withAppLocale().getString(messageRes)) }
                return@launch
            }
            playerRepo.updateFlags(flags.copy(onElderIsle = !flags.onElderIsle))
            // The siege clock stops while away from the town and picks up again on return.
            siegeRepo.tick()
        }
    }

    /** Marks the isle welcome splash as seen so it stops appearing on future landings. */
    fun dismissIsleWelcome() {
        viewModelScope.launch {
            playerRepo.updateFlagsAtomically { it.copy(elderIsleWelcomed = true) }
        }
    }

    private suspend fun reconcileTowerQueue() {
        val activeSession = sessionRepo.getActiveSession()
        val runningFloor = if (activeSession?.skillName == "tower") {
            activeSession.activityKey.removePrefix("tower_floor_").toIntOrNull() ?: 1
        } else {
            val player = playerRepo.getOrCreatePlayer()
            val flags: PlayerFlags = try { json.decodeFromString(player.flags) } catch (_: Exception) { PlayerFlags() }
            flags.towerCurrentFloor
        }

        playerRepo.updateFlagsAtomically { flags ->
            var nextFloor = runningFloor + 1
            var changed = false
            val newQueue = flags.sessionQueue.map { action ->
                if (action.skillName == "tower") {
                    val expectedKey = "tower_floor_$nextFloor"
                    val expectedName = "Infinite Tower: Floor $nextFloor"
                    nextFloor++
                    if (action.activityKey != expectedKey || action.skillDisplayName != expectedName) {
                        changed = true
                        action.copy(activityKey = expectedKey, skillDisplayName = expectedName)
                    } else action
                } else action
            }
            if (changed) flags.copy(sessionQueue = newQueue) else flags
        }
    }

    private data class ExpeditionResult(
        val petFoundName: String?,
        val noteLines: List<String>,
        val unlockMessage: String?
    )

    private suspend fun collectExpeditionSession(
        session: SkillSession,
        frames: List<SessionFrame>,
        petIds: Set<String>,
        flags: PlayerFlags,
        awardedCapes: MutableList<String>,
        combinedXpBySkill: MutableMap<String, Long>,
        combinedItems: MutableMap<String, Int>
    ): ExpeditionResult {
        val dungeonData = gameData.skillingDungeons[session.activityKey]
        val totalXp = frames.sumOf { it.xpGain.toLong() }
        val its     = mutableMapOf<String, Int>()
        for (frame in frames) for ((item, qty) in frame.items) its[item] = (its[item] ?: 0) + qty
        val rawNotesFound = its.entries.filter { it.key.startsWith("note_") }.sumOf { it.value }
        val pets       = its.filterKeys { it in petIds }
        val skillName  = dungeonData?.skill ?: Skills.MINING
        val regular    = mutableMapOf<String, Int>()
        awardedCapes += playerRepo.applySessionResults(skillName, totalXp, its.filterKeys { !it.startsWith("note_") && it !in petIds }, grantedItems = regular)
        questRepo.recordGathering(skillName, regular)
        playerRepo.recordDailyGathering(regular)
        guildRepo.recordGuildGathering(skillName, regular)
        seasonalEventRepo.recordGathering(regular)
        var petFoundName: String? = null
        for ((id, qty) in pets) {
            val pd = gameData.pets[id] ?: continue
            petDropName(pd, qty)?.let { petFoundName = it }
        }
        combinedXpBySkill[skillName] = (combinedXpBySkill[skillName] ?: 0L) + prestigeAdjustedXp(skillName, totalXp, flags)
        for ((item, qty) in regular) combinedItems[item] = (combinedItems[item] ?: 0) + qty
        var localUnlockMsg: String? = null
        var localNotesFound = 0
        var localOldCount = 0
        var localNewCount = 0

        playerRepo.updateFlagsAtomically { currentFlags ->
            val pityCount    = currentFlags.expeditionPityRuns[session.activityKey] ?: 0
            val notesFound   = if (rawNotesFound == 0 && pityCount >= 9) 1 else rawNotesFound
            localNotesFound = notesFound
            val newPityCount = if (notesFound > 0) 0 else pityCount + 1
            val newPityRuns  = currentFlags.expeditionPityRuns.toMutableMap().apply {
                if (newPityCount == 0) remove(session.activityKey) else put(session.activityKey, newPityCount)
            }
            if (notesFound > 0 && dungeonData != null) {
                val oldCount = currentFlags.skillingDungeonNotes[session.activityKey] ?: 0
                localOldCount = oldCount
                val newCount = minOf(oldCount + notesFound, dungeonData.noteThreshold)
                localNewCount = newCount
                val newNotes = currentFlags.skillingDungeonNotes.toMutableMap()
                newNotes[session.activityKey] = newCount
                val newUnlocked = currentFlags.unlockedDungeons.toMutableList()
                if (newCount >= dungeonData.noteThreshold && !currentFlags.unlockedDungeons.contains(dungeonData.unlockDungeon)) {
                    newUnlocked += dungeonData.unlockDungeon
                    localUnlockMsg = dungeonData.unlockMessage
                }
                currentFlags.copy(
                    skillingDungeonNotes = newNotes,
                    unlockedDungeons = newUnlocked,
                    expeditionPityRuns = newPityRuns,
                )
            } else {
                currentFlags.copy(expeditionPityRuns = newPityRuns)
            }
        }

        var noteLines: List<String> = emptyList()
        var unlockMessage: String? = null
        if (localNotesFound > 0 && dungeonData != null) {
            val revealed = dungeonData.noteTexts.take(localNewCount.coerceAtMost(dungeonData.noteTexts.size))
                .mapIndexed { i, text -> GameStrings.skillingDungeonNote(context, session.activityKey, i, text) }
            val newlyRevealedTexts = revealed.drop(localOldCount.coerceAtMost(revealed.size))
            noteLines = newlyRevealedTexts
            unlockMessage = localUnlockMsg
        }
        return ExpeditionResult(petFoundName, noteLines, unlockMessage)
    }
}

// ---------------------------------------------------------------------------
// Derived helpers (pure, used by HomeScreen + HomeViewModel)
// ---------------------------------------------------------------------------

fun combatLevelFrom(levels: Map<String, Int>): Int {
    val atk = levels[Skills.ATTACK]    ?: 1
    val str = levels[Skills.STRENGTH]  ?: 1
    val ran = levels[Skills.RANGED]    ?: 1
    val mag = levels[Skills.MAGIC]     ?: 1
    val def = levels[Skills.DEFENSE]   ?: 1
    val hp  = levels[Skills.HITPOINTS] ?: 1
    // 2.0, not 2: integer division would drop the half level an odd atk+str kept under
    // the old 0.325 * (atk + str) formula, lowering some melee players' combat level.
    return (0.65 * maxOf((atk + str) / 2.0, ran.toDouble(), mag.toDouble()) + (def + hp) * 0.25).toInt().coerceAtLeast(1)
}

// Sums only canonical skills: saves from before v1.1.5 can carry a stale "combat"
// entry (old combat-quest claims), which must not inflate the total.
fun totalLevelFrom(levels: Map<String, Int>): Int =
    levels.filterKeys { it in Skills.ALL }.values.sum()

/** Infer the combat style used in a session from XP distribution. */
private val COLLECT_GATHERING_SKILLS = setOf(Skills.MINING, Skills.WOODCUTTING, Skills.FISHING, Skills.AGILITY)
private val COLLECT_CRAFTING_SKILLS  = setOf(Skills.SMITHING, Skills.COOKING, Skills.FLETCHING, Skills.CRAFTING, Skills.HERBLORE, Skills.FIREMAKING, Skills.RUNECRAFTING, Skills.CONSTRUCTION, Skills.ENCHANTING)

fun detectCombatStyle(xpPerSkill: Map<String, Long>): String {
    val rangedXp = xpPerSkill[Skills.RANGED]   ?: 0L
    val magicXp  = xpPerSkill[Skills.MAGIC]    ?: 0L
    val attackXp = xpPerSkill[Skills.ATTACK]   ?: 0L
    val strXp    = xpPerSkill[Skills.STRENGTH] ?: 0L
    return when {
        rangedXp > attackXp && rangedXp > strXp -> "ranged"
        magicXp  > attackXp && magicXp  > strXp -> "magic"
        else                                     -> "melee"
    }
}

/**
 * The style a dungeon or boss session fought with: the weapon stamped on frame 0, read the
 * way the simulator picks it (unarmed is Attack). Not from the XP split, since boss fights
 * pay fixed XP whatever the style. Null for sessions started before 2.1.0 (no stamp).
 */
fun sessionCombatStyle(frames: List<SessionFrame>, equipment: Map<String, EquipmentData>): String? {
    val gear = frames.firstOrNull()?.gearAtStart ?: return null
    return when (equipment[gear[EquipSlot.WEAPON]]?.combatStyle) {
        "ranged"   -> "ranged"
        "magic"    -> "magic"
        "strength" -> "strength"
        else       -> "attack"
    }
}

fun playerSessionMaterials(
    skillName: String,
    activityKey: String,
    qty: Int,
    gameData: GameDataRepository,
): Map<String, Int>? {
    if (qty <= 0) return null
    return when (skillName) {
        Skills.PRAYER       -> mapOf(activityKey to qty)
        Skills.RUNECRAFTING -> gameData.runes[activityKey]?.let { mapOf("rune_essence" to it.essenceCost * qty) }
        Skills.SMITHING     -> gameData.smithingRecipes[activityKey]?.materials?.mapValues { it.value * qty }
        Skills.COOKING      -> gameData.cookingRecipes[activityKey]?.let { mapOf(it.rawItem to qty) }
        Skills.FLETCHING    -> gameData.fletchingRecipes[activityKey]?.materials?.mapValues { it.value * qty }
        Skills.CRAFTING     -> gameData.craftingRecipes[activityKey]?.materials?.mapValues { it.value * qty }
        Skills.HERBLORE      -> gameData.herbloreRecipes[activityKey]?.materials?.mapValues { it.value * qty }
        Skills.FIREMAKING    -> mapOf(activityKey to qty)
        Skills.CONSTRUCTION  -> gameData.constructionRecipes[activityKey]?.materials?.mapValues { it.value * qty }
        Skills.ENCHANTING    -> gameData.enchantingRecipes[activityKey]?.materials?.mapValues { it.value * qty }
        else                 -> null
    }
}

/**
 * Full refund for a dismissed or discarded worker order: primary materials plus catalyst.
 * Primaries come from [playerSessionMaterials]; the catalyst amount prefers the stored
 * [QueuedAction.catalystQty] and falls back to the legacy runecrafting cost
 * ((qty+9)/10) when a catalyst key exists but no quantity was recorded. Queued herblore
 * orders never paid ashes yet, so with no stored quantity they yield zero catalyst.
 */
fun workerRefundMaterials(action: QueuedAction, gameData: GameDataRepository): Map<String, Int> {
    val merged = playerSessionMaterials(action.skillName, action.activityKey, action.qty, gameData)?.toMutableMap()
        ?: mutableMapOf()
    val catalystQty = action.catalystQty.takeIf { it > 0 }
        ?: if (action.skillName == Skills.RUNECRAFTING && action.catalystKey != null) (action.qty + 9) / 10 else 0
    val catalystKey = action.catalystKey
    if (catalystKey != null && catalystQty > 0) {
        merged[catalystKey] = (merged[catalystKey] ?: 0) + catalystQty
    }
    return merged
}

/** Removes [used] from a summary's item totals, dropping entries that reach zero. */
internal fun MutableMap<String, Int>.dropCounts(used: Map<String, Int>) {
    for ((item, qty) in used) {
        val left = (this[item] ?: 0) - qty
        if (left > 0) this[item] = left else remove(item)
    }
}

/** Coins a worker pays up front for a trade shift worth [trips] player trips; payouts scale the same way. */
fun workerTradeCost(route: TradeRouteData, trips: Float): Long =
    kotlin.math.ceil(route.coinCost * trips.toDouble()).toLong()

/** Returns the fraction of consumed ammo/runes a player recoups: 25% at level 1, 75% at level 99. */
private fun reclaimChance(level: Int): Double = 0.25 + (level - 1) / 98.0 * 0.50

/**
 * True if [session]'s relevant level (combat level for boss/combat/tower, the specific
 * skill's level otherwise) hasn't dropped below what it was when the session started
 * ([SkillSession.levelAtStart]). False means it dropped mid-session — almost certainly via
 * a prestige — and the session pays out with its XP zeroed (loot, coins, kills, and quest
 * progress are kept; only the pre-prestige XP is forfeited, so prestige timing can't be
 * used to cheese re-leveling). This is a regression check, not a difficulty/unlock gate:
 * a session that was legitimately allowed to start (e.g. an under-levelled Tower floor
 * pushed via gear) always stays eligible on its own.
 */
fun isSkillSessionStillEligible(
    session: SkillSession,
    currentLevels: Map<String, Int>,
    gameData: GameDataRepository,
): Boolean {
    // Isle levels have no prestige and never drop, and levelAtStart for isle sessions is
    // an isle level, so comparing it to mainland levels would void their XP (issue #1970).
    if (session.isElderSession) return true
    val currentLevel = when (session.skillName) {
        "boss", "combat", "tower" -> combatLevelFrom(currentLevels)
        "expedition" -> gameData.skillingDungeons[session.activityKey]?.skill?.let { currentLevels[it] } ?: 1
        else -> currentLevels[session.skillName] ?: 1
    }
    return currentLevel >= session.levelAtStart
}

/**
 * Display-side XP parity with the payout (`PlayerRepository.applySessionResults`).
 * The summary stores base * prestige * sigils; the render layer then applies 2x * blessing,
 * so the shown total equals card (`sessionXpGain`) and payout mainland chains.
 * Isle bypasses every mainland multiplier and stores raw base XP.
 */
internal fun sigilXpMult(embeddedSigils: Map<String, String>): Double =
    SigilStones.mult(embeddedSigils, SigilStones.SAPPHIRE)

internal fun displayStoredXp(
    baseXp: Long,
    prestigeMult: Double,
    sigilMult: Double,
    isElder: Boolean,
): Long =
    if (isElder) baseXp else (baseXp * prestigeMult * sigilMult).toLong()
