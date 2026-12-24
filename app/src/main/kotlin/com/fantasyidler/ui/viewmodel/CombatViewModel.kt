package com.fantasyidler.ui.viewmodel

import com.fantasyidler.simulator.ArrowStats
import com.fantasyidler.simulator.PetBattle
import com.fantasyidler.util.withAppLocale

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fantasyidler.R
import com.fantasyidler.data.json.BossData
import com.fantasyidler.data.json.MercenaryData
import com.fantasyidler.repository.isleFramesXp
import com.fantasyidler.repository.MercenaryRepository
import com.fantasyidler.repository.MercHireResult
import com.fantasyidler.data.json.DungeonData
import com.fantasyidler.data.json.EnemyData
import com.fantasyidler.data.json.EquipmentData
import com.fantasyidler.data.json.SpellData
import com.fantasyidler.data.model.HardMode
import com.fantasyidler.data.model.EquipSlot
import com.fantasyidler.data.model.GearPreset
import com.fantasyidler.data.model.MainStory
import com.fantasyidler.data.model.DungeonRunStats
import com.fantasyidler.data.model.OwnedPet
import com.fantasyidler.data.model.Player
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.data.model.QueuedAction
import com.fantasyidler.data.model.SessionFrame
import com.fantasyidler.data.model.SkillSession
import com.fantasyidler.data.model.Skills
import com.fantasyidler.repository.BoostRepository
import com.fantasyidler.repository.ChurchRepository
import com.fantasyidler.repository.predictionXpMult
import com.fantasyidler.repository.blessingPrayerCapeMult
import com.fantasyidler.repository.DailyQuestRepository
import com.fantasyidler.repository.FoodReservation
import com.fantasyidler.repository.GameDataRepository
import com.fantasyidler.repository.GuildRepository
import com.fantasyidler.repository.PlayerRepository
import com.fantasyidler.repository.QuestRepository
import com.fantasyidler.repository.QueuedSessionStarter
import com.fantasyidler.repository.SeasonalEventRepository
import com.fantasyidler.repository.SessionRepository
import com.fantasyidler.repository.SaveSlotRepository
import com.fantasyidler.repository.SlayerRepository
import com.fantasyidler.repository.TownRepository
import com.fantasyidler.repository.WeeklyQuestRepository
import com.fantasyidler.simulator.HeirloomStats
import com.fantasyidler.simulator.CombatSimulator
import com.fantasyidler.simulator.PrestigeBoosts
import com.fantasyidler.simulator.SkillSimulator
import com.fantasyidler.util.GameStrings
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import kotlin.random.Random
import javax.inject.Inject

// ---------------------------------------------------------------------------
// UI state
// ---------------------------------------------------------------------------

data class CombatUiState(
    val isLoading: Boolean = true,
    val skillLevels: Map<String, Int> = emptyMap(),
    val skillXp: Map<String, Long> = emptyMap(),
    val equipped: Map<String, String?> = emptyMap(),
    val inventory: Map<String, Int> = emptyMap(),
    val equippedWeapon: EquipmentData? = null,
    /** All four weapon slots that have something equipped: slot key -> EquipmentData. */
    val equippedWeapons: Map<String, EquipmentData> = emptyMap(),
    /** The weapon slot the player explicitly chose for the next dungeon; null = use default. */
    val selectedWeaponSlot: String? = null,
    val selectedSpell: SpellData? = null,
    val selectedArrowKey: String? = null,
    val combatSession: SkillSession? = null,
    val selectedDungeon: DungeonData? = null,
    val selectedBoss: BossData? = null,
    val startingSession: Boolean = false,
    val snackbarMessage: String? = null,
    /** Non-null when a new pet was found; drives the pet-found dialog. Consumed by the UI. */
    val petFoundName: String? = null,
    val totalAttack: Int = 0,
    val totalStrength: Int = 0,
    val totalDefense: Int = 0,
    val totalAttackBonus: Int = 0,
    val totalStrengthBonus: Int = 0,
    val totalDefenseBonus: Int = 0,
    val dungeonSurvivalRatings: Map<String, CombatSimulator.SurvivalRating> = emptyMap(),
    val noFoodWarningPending: Boolean = false,
    val pendingDungeonKey: String? = null,
    val equippedFood: Map<String, Int> = emptyMap(),
    /** Saved combat gear loadouts, shown on the Gear tab. */
    val gearPresets: List<GearPreset> = emptyList(),
    val selectedPotionKey: String? = null,
    val availablePotions: Map<String, Int> = emptyMap(),
    val dungeonRuns: Map<String, Int> = emptyMap(),
    val dungeonLastRunStats: Map<String, DungeonRunStats> = emptyMap(),
    val unlockedDungeons: List<String> = emptyList(),
    val slayerTargetEnemies: Set<String> = emptySet(),
    val questTargetEnemies: Map<String, Set<QuestCategory>> = emptyMap(),
    val skillPrestigeLevels: Map<String, Int> = emptyMap(),
    val combatPrestigeBonus: Map<String, Int> = emptyMap(),
    /** Combat skills at 99+ where another prestige still earns points or an XP tier. */
    val prestigeReadySkills: Set<String> = emptySet(),
    val prestigeMaxedSkills: Set<String> = emptySet(),
    val ironman: Boolean = false,
    val showPrestigeNotifications: Boolean = true,
    val towerHpBonus: Int = 0,
    val towerBestFloor: Int = 0,
    val showSessionEndTime: Boolean = true,
    val bossKillCounts: Map<String, Int> = emptyMap(),
    /** Fight count chosen in the boss confirm sheet before starting/queueing. 1 = no repeat. */
    val selectedBossRepeatCount: Int = 1,
    /** 1-based index of the boss fight currently running within a multi-fight repeat request. 0 = not repeating. */
    val activeBossRepeatIndex: Int = 0,
    /** Total fights requested for the current boss repeat run. */
    val activeBossRepeatTotal: Int = 0,
    /** Run count chosen in the dungeon confirm sheet before starting/queueing. 1 = no repeat. */
    val selectedDungeonRepeatCount: Int = 1,
    /** 1-based index of the dungeon run currently running within a multi-run repeat request. 0 = not repeating. */
    val activeDungeonRepeatIndex: Int = 0,
    /** Total runs requested for the current dungeon repeat run. */
    val activeDungeonRepeatTotal: Int = 0,
    /** Boss kills that still pay full coin drops today (daily soft cap). */
    val bossFullCoinKillsLeft: Int = PlayerRepository.BOSS_FULL_COIN_KILLS_PER_DAY,
    /** True once the Grand Monument's Eternal Flame is lit (unlocks monument-gated bosses). */
    val monumentComplete: Boolean = false,
    /** True once the town Dock has been built (unlocks the Voyage / Elder Isle path). */
    val dockBuilt: Boolean = false,
    /** Main story reached the Kur'zul chapter, so the story boss is listed. */
    val storyBossUnlocked: Boolean = false,
    /** Player total level across all Skills.ALL, used to gate dock-side bosses. */
    val totalLevel: Int = 0,
    /** True when the player is currently sailed to the Elder Isle. */
    val onElderIsle: Boolean = false,
    /** True once every Elder BIS piece (8 total) has been crafted at least once. Gates
     *  the Last Elder boss card so it stays hidden on the isle Combat tab until the
     *  full set is assembled. Matches the story chain's IV.2 requirement. */
    val hasFullElderSet: Boolean = false,
    val isQueueFull: Boolean = false,
    val queuedActivities: QueuedActivities = QueuedActivities(),
    /** Today's hireable raid mercenaries (rotates at the daily reset). */
    val mercPool: List<MercenaryData> = emptyList(),
    /** Mercenaries currently under contract (max 3). */
    val hiredMercs: List<MercContract> = emptyList(),
)

/** A hired mercenary resolved for display: roster data plus contract expiry. */
data class MercContract(val merc: MercenaryData, val expiresAt: Long)

// ---------------------------------------------------------------------------
// ViewModel
// ---------------------------------------------------------------------------

@HiltViewModel
class CombatViewModel @Inject constructor(
    private val boostRepo: BoostRepository,
    @ApplicationContext private val context: Context,
    private val playerRepo: PlayerRepository,
    private val sessionRepo: SessionRepository,
    private val gameData: GameDataRepository,
    private val questRepo: QuestRepository,
    private val guildRepo: GuildRepository,
    private val slayerRepo: SlayerRepository,
    private val dailyQuestRepo: DailyQuestRepository,
    private val weeklyQuestRepo: WeeklyQuestRepository,
    private val seasonalEventRepo: SeasonalEventRepository,
    private val queuedSessionStarter: QueuedSessionStarter,
    private val townRepo: TownRepository,
    private val mercRepo: MercenaryRepository,
    private val saveSlotRepo: SaveSlotRepository,
    private val json: Json,
) : ViewModel() {

    init {
        // Transient loadout picks belong to the character that made them; without this reset
        // the cached values override the next character's saved loadout after a slot switch.
        viewModelScope.launch {
            saveSlotRepo.switchEvents.collect {
                _extra.update {
                    it.copy(
                        selectedSpell      = null,
                        selectedArrowKey   = null,
                        selectedPotionKey  = null,
                        selectedWeaponSlot = null,
                        selectedDungeon    = null,
                        selectedBoss       = null,
                    )
                }
            }
        }
    }

    val potionEffects: Map<String, Map<String, Int>> = gameData.potionEffects

    companion object {
        const val MAX_BOSS_REPEAT_COUNT = 100
        const val MAX_DUNGEON_REPEAT_COUNT = 24

        /** Randomized runs per dungeon for the safety rating, rated by survival percentage rather than a single fixed-seed pass. */
        const val SURVIVAL_SIM_RUNS = 30

        /** Elder Isle dungeons — swapped in for the mainland list when the player is sailed. */
        val ELDER_DUNGEON_KEYS = setOf("beach_and_cliffs", "ancient_forest", "volcano_peak", "abyssal_depths")
        /** Elder Isle bosses — same swap treatment. */
        val ELDER_BOSS_KEYS    = setOf("last_elder")
        /** The 8 Elder BIS pieces. Owning all of them opens the Last Elder fight. */
        val ELDER_PIECE_KEYS   = setOf(
            "elder_helm", "elder_platebody", "elder_platelegs", "elder_boots",
            "elder_cape", "elder_shield", "elder_signet_ring", "elder_amulet",
        )
    }

    /** Enemy keys wanted by active, unclaimed daily/weekly "kill_enemy" quests (target = species, not "any"). */
    private fun questTargetEnemies(flags: PlayerFlags): Map<String, Set<QuestCategory>> {
        val result = mutableMapOf<String, MutableSet<QuestCategory>>()
        dailyQuestRepo.getActiveDailyQuests(flags)
            .filter { !it.claimed && it.template.type == "kill_enemy" && it.template.target != "any" && it.progress < it.template.amount }
            .forEach { result.getOrPut(it.template.target) { mutableSetOf() }.add(QuestCategory.DAILY) }
        weeklyQuestRepo.getActiveWeeklyQuests(flags)
            .filter { !it.claimed && it.template.type == "kill_enemy" && it.template.target != "any" && it.progress < it.template.amount }
            .forEach { result.getOrPut(it.template.target) { mutableSetOf() }.add(QuestCategory.WEEKLY) }
        return result
    }

    private val _extra = MutableStateFlow(CombatUiState())
    private val _pendingFood = MutableStateFlow<Map<String, Int>>(emptyMap())
    private val _simulatedRatings = MutableStateFlow<Map<String, CombatSimulator.SurvivalRating>>(emptyMap())
    private var simJob: Job? = null
    private var lastSimFingerprint = ""

    init {
        viewModelScope.launch {
            // Refresh on session events too: the backlog changes without touching
            // the player row (collect deletes sessions, completion grows pending).
            combine(playerRepo.playerFlow, sessionRepo.activeSessionFlow) { player, _ -> player }.collect { player ->
                if (player == null) return@collect
                // Pending-aware (issue #1960): ratings and badge inputs must see
                // the same remainder as real starts.
                val pendingFood = sessionRepo.pendingFoodConsumed()
                val fp = buildCombatFingerprint(player, pendingFood)
                if (fp == lastSimFingerprint) return@collect
                lastSimFingerprint = fp
                simJob?.cancel()
                simJob = viewModelScope.launch(Dispatchers.Default) {
                    _simulatedRatings.value = simulateAllDungeons(player, pendingFood)
                }
            }
        }
    }

    init {
        // Uncollected sessions already spent food the inventory still shows.
        // Refresh the reservation whenever the player or the active session
        // changes (collect deletes sessions, completion adds to the backlog),
        // so every "food left" read below derives from the same source.
        viewModelScope.launch {
            combine(playerRepo.playerFlow, sessionRepo.activeSessionFlow) { _, _ -> Unit }.collect {
                _pendingFood.value = sessionRepo.pendingFoodConsumed()
            }
        }
    }

    val uiState: StateFlow<CombatUiState> = combine(
        playerRepo.playerFlow,
        sessionRepo.activeSessionFlow,
        _extra,
        _simulatedRatings,
        _pendingFood,
    ) { player, session, extra, simRatings, pendingFood ->
        val combatSession = session?.takeIf { it.skillName == "combat" || it.skillName == "boss" || it.skillName == "tower" }
        if (player == null) {
            extra.copy(combatSession = combatSession)
        } else {
            val mainlandLevels: Map<String, Int>  = json.decodeFromString(player.skillLevels)
            val mainlandXp:     Map<String, Long> = json.decodeFromString(player.skillXp)
            val equipped: Map<String, String?> = json.decodeFromString(player.equipped)
            val inventory: Map<String, Int>    = json.decodeFromString(player.inventory)
            val flags: PlayerFlags         = try { json.decodeFromString(player.flags) } catch (_: Exception) { PlayerFlags() }
            // On isle: swap the combat skill pool this whole VM reads from over to elder
            // levels/XP. Every downstream calc (max hit, hit chance, gear-tab stat lines,
            // combat level headline, session banner) uses elder values while sailed.
            val levels: Map<String, Int> = if (flags.onElderIsle) mainlandLevels.mapValues { flags.elderSkillLevels[it.key] ?: 1 } else mainlandLevels
            val xpMap:  Map<String, Long> = if (flags.onElderIsle) mainlandXp.mapValues { flags.elderSkillXp[it.key] ?: 0L }    else mainlandXp
            val equipMap = HeirloomStats.resolveAll(gameData.equipment, levels, flags.heirloomXp)
            val activeWeaponSlot = extra.selectedWeaponSlot
                ?: flags.activeWeaponSlot
                ?: EquipSlot.WEAPON_SLOTS.firstOrNull { equipped[it] != null }
                ?: EquipSlot.WEAPON
            val weaponKey      = equipped[activeWeaponSlot]
            val equippedWeapon = weaponKey?.let { equipMap[it] }
            val equippedWeapons = EquipSlot.WEAPON_SLOTS
                .mapNotNull { slot -> equipped[slot]?.let { key -> equipMap[key]?.let { slot to it } } }
                .toMap()
            val displayStyle = equippedWeapon?.combatStyle ?: "melee"
            val armorAtk = EquipSlot.ARMOR_SLOTS.sumOf { slot ->
                val eq = equipMap[equipped[slot]] ?: return@sumOf 0
                eq.attackBonus + when (displayStyle) {
                    "ranged" -> eq.rangedAttackBonus ?: 0
                    "magic"  -> eq.magicAttackBonus  ?: 0
                    else     -> 0
                }
            }
            val armorStr = when (displayStyle) {
                "ranged" -> EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.rangedStrengthBonus ?: 0 }
                else     -> EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.strengthBonus ?: 0 }
            }
            val armorDef = EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.defenseBonus  ?: 0 }
            val totalAtk = armorAtk + (equippedWeapon?.attackBonus ?: 0) + when (displayStyle) {
                "ranged" -> equippedWeapon?.rangedAttackBonus ?: 0
                "magic"  -> equippedWeapon?.magicAttackBonus  ?: 0
                else     -> 0
            }
            val totalStr = armorStr + when (displayStyle) {
                "ranged" -> equippedWeapon?.rangedStrengthBonus ?: 0
                else     -> equippedWeapon?.strengthBonus ?: 0
            }
            val totalDef = armorDef + (equippedWeapon?.defenseBonus  ?: 0)
            fun effectiveLevel(skill: String): Int = (levels[skill] ?: 1) +
                boostRepo.combatStatBonus(skill, flags, levels[skill] ?: 1)
            val attackSkill = when (displayStyle) {
                "ranged" -> Skills.RANGED
                "magic" -> Skills.MAGIC
                else -> Skills.ATTACK
            }
            val spell = resolveSpell(extra.selectedSpell, flags, levels[Skills.MAGIC] ?: 1)
            val skillLevels = playerRepo.getSkillLevels()
            extra.copy(
                isLoading               = false,
                skillLevels             = levels,
                skillXp                 = xpMap,
                equipped                = equipped,
                gearPresets             = flags.gearPresets,
                inventory               = inventory,
                equippedWeapon          = equippedWeapon,
                equippedWeapons         = equippedWeapons,
                selectedWeaponSlot      = activeWeaponSlot,
                combatSession           = combatSession,
                totalAttack             = effectiveLevel(attackSkill) + totalAtk,
                totalStrength           = when (displayStyle) {
                    "ranged" -> effectiveLevel(Skills.RANGED) + totalStr
                    "magic" -> (spell?.maxHit ?: 0) + (equippedWeapon?.magicDamageBonus ?: 0) +
                        EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.magicDamageBonus ?: 0 }
                    else -> effectiveLevel(Skills.STRENGTH) + totalStr
                },
                totalDefense            = effectiveLevel(Skills.DEFENSE) + totalDef +
                    ChurchRepository.defBonus(flags, blessingPrayerCapeMult(flags, equipped, inventory.keys, gameData), gameData.blessings),
                totalAttackBonus        = totalAtk,
                totalStrengthBonus      = totalStr,
                totalDefenseBonus       = totalDef,
                dungeonSurvivalRatings  = simRatings,
                // Pending-aware remainder (issue #1960): completed-but-uncollected
                // sessions already spent food the inventory still shows. Same single
                // source as every simulation input (FoodReservation.remaining).
                equippedFood            = FoodReservation.remaining(
                    flags.equippedFood.keys.associateWith { inventory[it] ?: 0 },
                    pendingFood,
                ).filter { (_, qty) -> qty > 0 },
                availablePotions        = inventory.filterKeys { it in gameData.potionEffects }
                    .filter { (_, qty) -> qty > 0 },
                dungeonRuns             = flags.dungeonRuns,
                dungeonLastRunStats     = flags.dungeonLastRunStats,
                unlockedDungeons        = flags.unlockedDungeons,
                slayerTargetEnemies     = (flags.foretelledTasks.map { it.enemyKey } +
                    listOfNotNull(flags.activeSlayerTask?.enemyKey)).toSet(),
                questTargetEnemies      = questTargetEnemies(flags),
                selectedArrowKey        = extra.selectedArrowKey ?: flags.equippedArrows,
                skillPrestigeLevels     = flags.skillPrestige,
                combatPrestigeBonus     = Skills.COMBAT.associateWithTo(mutableMapOf()) {
                    boostRepo.combatStatBonus(it, flags, skillLevels[it] ?: 0)
                },
                prestigeReadySkills     = if (flags.onElderIsle) emptySet() else Skills.ALL.filterTo(mutableSetOf()) {
                    (levels[it] ?: 1) >= 99 && PrestigeBoosts.prestigeHasReward(gameData.prestigeTrees, flags, it)
                },
                prestigeMaxedSkills     = Skills.ALL.filterTo(mutableSetOf()) {
                    !PrestigeBoosts.prestigeHasReward(gameData.prestigeTrees, flags, it)
                },
                ironman                 = flags.ironman,
                showPrestigeNotifications = flags.showPrestigeNotifications,
                towerHpBonus            = flags.towerHpBonus,
                towerBestFloor          = flags.towerBestFloor,
                showSessionEndTime      = flags.showSessionEndTime,
                bossKillCounts          = flags.enemyKills,
                selectedSpell           = spell,
                selectedPotionKey       = extra.selectedPotionKey ?: flags.activePotionKey?.takeIf { (inventory[it] ?: 0) > 0 },
                activeBossRepeatIndex   = flags.activeBossRepeatIndex,
                activeBossRepeatTotal   = flags.activeBossRepeatTotal,
                activeDungeonRepeatIndex = flags.activeDungeonRepeatIndex,
                activeDungeonRepeatTotal = flags.activeDungeonRepeatTotal,
                bossFullCoinKillsLeft   = playerRepo.bossFullCoinKillsLeft(flags, extra.selectedBoss?.id ?: ""),
                monumentComplete        = flags.monumentTier >= 5,
                dockBuilt               = (flags.townBuildingTiers["dock"] ?: 0) >= 1,
                storyBossUnlocked       = MainStory.storyBossUnlocked(flags.storyStarted, flags.storyChapter),
                totalLevel              = Skills.ALL.sumOf { levels[it] ?: 1 },
                onElderIsle             = flags.onElderIsle,
                hasFullElderSet         = ELDER_PIECE_KEYS.all { (inventory[it] ?: 0) >= 1 },
                isQueueFull             = flags.sessionQueue.size >= playerRepo.maxQueueSize(flags),
                queuedActivities        = QueuedActivities.from(flags, session),
                mercPool                = mercRepo.dailyPool(flags),
                hiredMercs              = mercRepo.activeContracts(flags).map { (m, h) -> MercContract(m, h.expiresAt) },
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CombatUiState())

    // Re-read per access, not lazy: the ViewModel outlives a seasonal event switch while
    // the app stays open, and a cached list kept serving the old event's dungeon (issue #1651).
    fun dungeonList(onElderIsle: Boolean = false): List<DungeonData> {
        val activeSeries = seasonalEventRepo.activeEvent()?.series
        return gameData.dungeons.values
            .filter { it.eventKey == null || it.eventKey == activeSeries }
            .filter { (it.name in ELDER_DUNGEON_KEYS) == onElderIsle }
            .sortedBy { it.recommendedLevel }
    }

    /** Backwards-compatible getter (defaults to mainland list); prefer the `onElderIsle` overload. */
    val dungeonList: List<DungeonData> get() = dungeonList(onElderIsle = false)

    /** Monument-gated bosses appear only once the Eternal Flame is lit, so this reads flags per call. */
    fun bossList(monumentComplete: Boolean, dockBuilt: Boolean = false, totalLevel: Int = 0, onElderIsle: Boolean = false, hasFullElderSet: Boolean = false, storyBossUnlocked: Boolean = false): List<BossData> {
        val activeSeries = seasonalEventRepo.activeEvent()?.series
        return gameData.bosses.values
            .filter { !it.raid }
            .filter { it.eventKey == null || it.eventKey == activeSeries }
            .filter { !it.requiresMonument || monumentComplete }
            .filter { !it.requiresDock || dockBuilt }
            .filter { !it.requiresStory || storyBossUnlocked }
            .filter { it.totalLevelRequired == 0 || totalLevel >= it.totalLevelRequired }
            .filter { (it.id in ELDER_BOSS_KEYS) == onElderIsle }
            .sortedBy { it.combatLevelRequired }
        // Last Elder stays in the list even without the full Elder set — the row is rendered
        // as a "???" masked entry (BossRow.masked). The full-set check gates tap/preview
        // instead of dropping the row entirely, so the isle boss list stays two entries and
        // the finale has a visible slot to chase.
    }

    /** Raid-tier bosses: unbeatable solo, fought with a hired mercenary party. */
    fun raidBossList(): List<BossData> =
        gameData.bosses.values.filter { it.raid }.sortedBy { it.combatLevelRequired }

    fun hireMercenary(mercId: String) {
        viewModelScope.launch {
            val name = GameStrings.mercName(context.withAppLocale(), mercId)
            val msgRes = when (mercRepo.hire(mercId)) {
                MercHireResult.SUCCESS          -> R.string.merc_hired
                MercHireResult.PARTY_FULL       -> R.string.merc_party_full
                MercHireResult.ALREADY_HIRED    -> R.string.merc_already_hired
                MercHireResult.NOT_ENOUGH_COINS -> R.string.merc_not_enough_coins
                MercHireResult.NOT_IN_POOL      -> R.string.merc_not_available
            }
            _extra.update { it.copy(snackbarMessage = context.withAppLocale().getString(msgRes, name)) }
        }
    }

    fun dismissMercenary(mercId: String) {
        viewModelScope.launch { mercRepo.dismiss(mercId) }
    }

    val enemyMap: Map<String, EnemyData> by lazy { gameData.combatEnemies }

    /** Hard Mode Awakened bosses, so a running Awakened fight's banner finds its boss. */
    val awakenedBossList: List<BossData> by lazy { gameData.awakenedBosses.values.toList() }

    val foodHealValues: Map<String, Int> by lazy { gameData.foodHealValues }

    init {
        viewModelScope.launch { migrateWeaponSlots() }
    }

    private suspend fun migrateWeaponSlots() {
        val equipped = playerRepo.getEquipped().toMutableMap()
        val oldWeapon = equipped[EquipSlot.WEAPON] ?: return
        if (EquipSlot.WEAPON_SLOTS.any { equipped[it] != null }) return
        val style = gameData.equipment[oldWeapon]?.combatStyle
        val targetSlot = when (style) {
            "strength" -> EquipSlot.WEAPON_STR
            "ranged"   -> EquipSlot.WEAPON_RANGED
            "magic"    -> EquipSlot.WEAPON_MAGIC
            else       -> EquipSlot.WEAPON_ATK
        }
        equipped[targetSlot] = oldWeapon
        equipped.remove(EquipSlot.WEAPON)
        playerRepo.updateEquipped(equipped)
    }

    // ------------------------------------------------------------------
    // Dungeon selection
    // ------------------------------------------------------------------

    fun selectDungeon(dungeon: DungeonData?) =
        _extra.update { it.copy(selectedDungeon = dungeon, selectedDungeonRepeatCount = 1) }

    fun selectDungeonRepeatCount(count: Int) =
        _extra.update { it.copy(selectedDungeonRepeatCount = count.coerceIn(1, MAX_DUNGEON_REPEAT_COUNT)) }

    fun selectBoss(boss: BossData?) =
        _extra.update { it.copy(selectedBoss = boss, selectedBossRepeatCount = 1) }

    fun selectBossRepeatCount(count: Int) =
        _extra.update { it.copy(selectedBossRepeatCount = count.coerceIn(1, MAX_BOSS_REPEAT_COUNT)) }

    fun selectWeaponSlot(slot: String) {
        _extra.update { it.copy(selectedWeaponSlot = slot) }
        viewModelScope.launch {
            val player = playerRepo.getOrCreatePlayer()
            val flags: PlayerFlags = try { json.decodeFromString(player.flags) } catch (_: Exception) { PlayerFlags() }
            playerRepo.updateFlags(flags.copy(activeWeaponSlot = slot))
            EquipSlot.combatStyleForSlot(slot)?.let { style -> playerRepo.applyLoadout(style, gameData.equipment) }
        }
    }

    private fun resolveSpell(picked: SpellData?, flags: PlayerFlags, magicLevel: Int): SpellData? =
        picked?.takeIf { it.magicLevelRequired <= magicLevel } ?: flags.activeSpell?.let { gameData.spells[it] }

    fun selectSpell(spell: SpellData?) {
        _extra.update { it.copy(selectedSpell = spell) }
        viewModelScope.launch {
            val player = playerRepo.getOrCreatePlayer()
            val flags: PlayerFlags = try { json.decodeFromString(player.flags) } catch (_: Exception) { PlayerFlags() }
            val activeStyle = EquipSlot.combatStyleForSlot(_extra.value.selectedWeaponSlot ?: flags.activeWeaponSlot ?: "")
            playerRepo.updateFlags(flags.copy(
                activeSpell = spell?.name,
                magicLoadoutSpellName = if (activeStyle == "magic") spell?.name else flags.magicLoadoutSpellName,
            ))
        }
    }

    /** Saves what's worn now (all combat slots, style, arrows, spell) as a loadout: a new one, or over [index]. */
    fun saveGearPreset(name: String, index: Int? = null) {
        val trimmed = name.trim().take(GearPreset.MAX_NAME_LENGTH)
        if (trimmed.isEmpty()) return
        val state = uiState.value
        val preset = GearPreset(
            name             = trimmed,
            equipped         = EquipSlot.COMBAT_SLOTS.associateWith { state.equipped[it] },
            activeWeaponSlot = state.selectedWeaponSlot,
            arrowKey         = state.selectedArrowKey,
            spellName        = state.selectedSpell?.name,
        )
        viewModelScope.launch {
            playerRepo.updateGearPresets { list ->
                if (index != null && index in list.indices) list.toMutableList().also { it[index] = preset }
                else if (list.size < GearPreset.MAX_PRESETS) list + preset
                else list
            }
            _extra.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.gear_preset_saved, trimmed)) }
        }
    }

    fun renameGearPreset(index: Int, name: String) {
        val trimmed = name.trim().take(GearPreset.MAX_NAME_LENGTH)
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            playerRepo.updateGearPresets { list ->
                if (index in list.indices) list.toMutableList().also { it[index] = it[index].copy(name = trimmed) } else list
            }
        }
    }

    fun deleteGearPreset(index: Int) {
        viewModelScope.launch {
            playerRepo.updateGearPresets { list -> if (index in list.indices) list.filterIndexed { i, _ -> i != index } else list }
        }
    }

    fun loadGearPreset(index: Int) {
        val preset = uiState.value.gearPresets.getOrNull(index) ?: return
        viewModelScope.launch {
            val skipped = playerRepo.applyGearPreset(preset, gameData.equipment)
            // Drop the transient picks so the screen reads the style, arrow and spell the preset just wrote.
            _extra.update { it.copy(selectedWeaponSlot = null, selectedArrowKey = null, selectedSpell = null) }
            val ctx = context.withAppLocale()
            val msg = if (skipped.isEmpty()) ctx.getString(R.string.gear_preset_loaded, preset.name)
                      else ctx.getString(R.string.gear_preset_loaded_skipped, preset.name, skipped.distinct().joinToString(", ") { GameStrings.itemName(ctx, it) })
            _extra.update { it.copy(snackbarMessage = msg) }
        }
    }

    fun selectArrow(key: String?) {
        _extra.update { it.copy(selectedArrowKey = key) }
        viewModelScope.launch {
            val player = playerRepo.getOrCreatePlayer()
            val flags: PlayerFlags = try { json.decodeFromString(player.flags) } catch (_: Exception) { PlayerFlags() }
            val activeStyle = EquipSlot.combatStyleForSlot(_extra.value.selectedWeaponSlot ?: flags.activeWeaponSlot ?: "")
            playerRepo.updateFlags(flags.copy(
                equippedArrows = key,
                rangedLoadoutArrowKey = if (activeStyle == "ranged") key else flags.rangedLoadoutArrowKey,
            ))
        }
    }

    fun selectPotion(key: String?) {
        _extra.update { it.copy(selectedPotionKey = key) }
        viewModelScope.launch {
            val player = playerRepo.getOrCreatePlayer()
            val flags: PlayerFlags = try { json.decodeFromString(player.flags) } catch (_: Exception) { PlayerFlags() }
            playerRepo.updateFlags(flags.copy(activePotionKey = key))
        }
    }

    /**
     * All spells, sorted by Magic level requirement.
     */
    fun availableSpells(): List<SpellData> {
        return gameData.spells.values
            .sortedBy { it.magicLevelRequired }
    }

    // ------------------------------------------------------------------
    // Session start
    // ------------------------------------------------------------------

    fun startDungeonSession(dungeonKey: String, bypassFoodWarning: Boolean = false) {
        viewModelScope.launch {
            // Hard rungs open in order; the Trials screen only offers open ones, this is the backstop.
            if (HardMode.isHard(dungeonKey) && !HardMode.isUnlocked(playerRepo.getHardModeState(), dungeonKey)) return@launch
            val repeatCount = _extra.value.selectedDungeonRepeatCount.coerceIn(1, MAX_DUNGEON_REPEAT_COUNT)
            if (sessionRepo.getActiveSession() != null) {
                val dungeonName = GameStrings.dungeonName(context, dungeonKey)
                val player      = playerRepo.getOrCreatePlayer()
                val allLevels: Map<String, Int> = json.decodeFromString(player.skillLevels)
                val dungeonFlags: PlayerFlags = json.decodeFromString(player.flags)
                val isIsle = dungeonFlags.onElderIsle
                val queuedLevels = if (isIsle) allLevels.mapValues { dungeonFlags.elderSkillLevels[it.key] ?: 1 } else allLevels
                val agility     = queuedLevels[Skills.AGILITY] ?: 1
                val equipped: Map<String, String?> = json.decodeFromString(player.equipped)
                val inventory: Map<String, Int> = json.decodeFromString(player.inventory)
                val queuedWeaponSlot = _extra.value.selectedWeaponSlot
                    ?: dungeonFlags.activeWeaponSlot
                    ?: EquipSlot.WEAPON_SLOTS.firstOrNull { equipped[it] != null }
                    ?: EquipSlot.WEAPON
                // Pending-aware gate (issue #1960, JD-A-001): with any backlog present
                // every tap lands in this enqueue branch, so the direct-path gate below
                // can never fire. An exhausted supply shows the existing no-food
                // warning instead of silently queueing a no-food death run.
                if (!bypassFoodWarning && !FoodReservation.hasUsableFood(
                        dungeonFlags.equippedFood.keys,
                        inventory,
                        sessionRepo.pendingFoodConsumed(),
                    )
                ) {
                    _extra.update { it.copy(noFoodWarningPending = true, pendingDungeonKey = dungeonKey) }
                    return@launch
                }
                // Falls back to the remembered spell/potion the same way the picker's displayed
                // selection does (see uiState combine block) -- otherwise the picker shows a
                // remembered choice as selected while starting silently ignores it (issue #1186).
                val queuedSpell = resolveSpell(_extra.value.selectedSpell, dungeonFlags, queuedLevels[Skills.MAGIC] ?: 1)
                val queuedPotionKey = _extra.value.selectedPotionKey ?: dungeonFlags.activePotionKey?.takeIf { (inventory[it] ?: 0) > 0 }
                val previewXp = estimateDungeonPreviewXp(
                    gameData      = gameData,
                    boostRepo     = boostRepo,
                    townRepo      = townRepo,
                    json          = json,
                    dungeonKey    = dungeonKey,
                    weaponSlot    = queuedWeaponSlot,
                    equipped      = equipped,
                    inventory     = inventory,
                    levels        = queuedLevels,
                    flags         = dungeonFlags,
                    selectedSpell = queuedSpell,
                    potionKey     = queuedPotionKey,
                    petsJson      = player.pets,
                )
                val dungeonXpMult = queueXpMult(player, dungeonFlags)
                val enqueued = playerRepo.enqueueAction(
                    QueuedAction(
                        skillName           = "combat",
                        activityKey         = dungeonKey,
                        skillDisplayName    = dungeonName,
                        estimatedDurationMs = if (isIsle) SkillSimulator.elderSessionDurationMs(agility) else SkillSimulator.sessionDurationMs(agility, boostRepo.sessionFloorReductionMin(dungeonFlags), townRepo.playerSessionDurationMultiplier(dungeonFlags)),
                        estimatedXpGain     = (previewXp * dungeonXpMult).toLong(),
                        xpBoostMultAtQueue  = dungeonXpMult,
                        equippedSnapshot    = player.equipped,
                        arrowsKey           = _extra.value.selectedArrowKey ?: dungeonFlags.equippedArrows,
                        spellName           = queuedSpell?.name ?: dungeonFlags.activeSpell,
                        potionKey           = queuedPotionKey,
                        weaponSlot          = queuedWeaponSlot,
                        repeatCount         = repeatCount,
                        isElderSession      = isIsle,
                    )
                )
                if (enqueued) queuedSessionStarter.startNextQueued()
                _extra.update {
                    it.copy(
                        snackbarMessage    = if (enqueued) context.withAppLocale().getString(R.string.snackbar_added_to_queue, dungeonName) else context.withAppLocale().getString(R.string.snackbar_queue_full),
                        selectedDungeon    = null,
                        selectedArrowKey   = null,
                        selectedPotionKey  = null,
                        selectedDungeonRepeatCount = 1,
                    )
                }
                return@launch
            }

            if (!bypassFoodWarning) {
                val p   = playerRepo.getOrCreatePlayer()
                val f: PlayerFlags      = try { json.decodeFromString(p.flags) } catch (_: Exception) { PlayerFlags() }
                val inv: Map<String, Int> = json.decodeFromString(p.inventory)
                // Pending-aware (issue #1960): uncollected sessions already spent
                // food the inventory still shows; an exhausted supply warns like
                // having no food instead of starting a silent no-food death run.
                if (!FoodReservation.hasUsableFood(f.equippedFood.keys, inv, sessionRepo.pendingFoodConsumed())) {
                    _extra.update { it.copy(noFoodWarningPending = true, pendingDungeonKey = dungeonKey) }
                    return@launch
                }
            }

            _extra.update { it.copy(startingSession = true, selectedDungeon = null, selectedDungeonRepeatCount = 1) }
            try {
                val dungeon   = gameData.combatDungeon(dungeonKey) ?: error("Unknown dungeon: $dungeonKey")
                val player    = playerRepo.getOrCreatePlayer()
                val mainlandLevels: Map<String, Int> = json.decodeFromString(player.skillLevels)
                val flags: PlayerFlags = json.decodeFromString(player.flags)
                // Elder Isle sessions use elder combat levels for damage/hit-chance/HP calcs.
                val levels: Map<String, Int> = if (flags.onElderIsle) mainlandLevels.mapValues { flags.elderSkillLevels[it.key] ?: 1 } else mainlandLevels
                val equipped: Map<String, String?> = json.decodeFromString(player.equipped)
                val inventory: Map<String, Int>    = json.decodeFromString(player.inventory)
                val equipMap = HeirloomStats.resolveAll(gameData.equipment, levels, flags.heirloomXp)

                val activeWeaponSlot = _extra.value.selectedWeaponSlot
                    ?: flags.activeWeaponSlot
                    ?: EquipSlot.WEAPON_SLOTS.firstOrNull { equipped[it] != null }
                    ?: EquipSlot.WEAPON
                val weaponKey  = equipped[activeWeaponSlot]
                val weapon     = weaponKey?.let { equipMap[it] }
                val combatStyle = when (weapon?.combatStyle) {
                    "ranged"   -> "ranged"
                    "magic"    -> "magic"
                    "strength" -> "strength"
                    else       -> "attack"
                }

                val totalAttackBonus   = EquipSlot.ARMOR_SLOTS.sumOf { slot ->
                    val eq = equipMap[equipped[slot]] ?: return@sumOf 0
                    eq.attackBonus + when (combatStyle) {
                        "ranged" -> eq.rangedAttackBonus ?: 0
                        "magic"  -> eq.magicAttackBonus  ?: 0
                        else     -> 0
                    }
                } + (weapon?.attackBonus ?: 0) + when (combatStyle) {
                    "ranged" -> weapon?.rangedAttackBonus ?: 0
                    "magic"  -> weapon?.magicAttackBonus  ?: 0
                    else     -> 0
                }
                val totalStrengthBonus = EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.strengthBonus ?: 0 } + (weapon?.strengthBonus ?: 0)
                val totalDefenseBonus  = EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.defenseBonus  ?: 0 } + (weapon?.defenseBonus  ?: 0)
                val totalRangedStrBonus = if (combatStyle == "ranged") {
                    EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.rangedStrengthBonus ?: 0 } + (weapon?.rangedStrengthBonus ?: 0)
                } else 0
                val totalMagicDmgBonus = if (combatStyle == "magic") {
                    EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.magicDamageBonus ?: 0 } + (weapon?.magicDamageBonus ?: 0)
                } else 0

                // Ranged: use player's chosen arrow if available, else fall back to best in inventory
                val preferredArrow = _extra.value.selectedArrowKey?.takeIf { (inventory[it] ?: 0) > 0 }

                // Magic: validate spell selection and level. Falls back to the remembered spell,
                // same as the picker's displayed selection (issue #1186).
                val selectedSpell = resolveSpell(_extra.value.selectedSpell, flags, levels[Skills.MAGIC] ?: 1)
                if (combatStyle == "magic") {
                    if (selectedSpell == null) {
                        _extra.update {
                            it.copy(snackbarMessage = context.withAppLocale().getString(R.string.combat_select_spell), startingSession = false)
                        }
                        return@launch
                    }
                    val magicLevel = levels[Skills.MAGIC] ?: 1
                    if (magicLevel < selectedSpell.magicLevelRequired) {
                        _extra.update {
                            it.copy(
                                snackbarMessage = context.withAppLocale().getString(R.string.combat_spell_level_required, selectedSpell.magicLevelRequired, selectedSpell.displayName),
                                startingSession = false,
                            )
                        }
                        return@launch
                    }
                }

                // Food: use whatever equipped food items exist in inventory
                playerRepo.updateFlags(flags.copy(
                    activeWeaponSlot = activeWeaponSlot,
                    activeSpell = if (combatStyle == "magic" && selectedSpell != null) selectedSpell.name else flags.activeSpell,
                ))
                val equippedFoodKeys   = flags.equippedFood.keys
                val availableFood      = FoodReservation.available(inventory, equippedFoodKeys, sessionRepo.pendingFoodConsumed())
                val foodHealValues     = boostRepo.boostedFoodHeal(flags, gameData.foodHealValues)

                // Arrows: preferred type drains first, then the simulator falls back to other owned tiers
                val orderedArrowKeys = if (preferredArrow != null)
                    listOf(preferredArrow) + ARROW_TIERS.reversed().filter { it != preferredArrow && (inventory[it] ?: 0) > 0 }
                    else ARROW_TIERS.filter { (inventory[it] ?: 0) > 0 }
                val availableArrows = orderedArrowKeys.associateWith { inventory[it] ?: 0 }

                // Runes: determine key and cost for simulator tracking; consumed from frames at collect
                val staffCoversRune = combatStyle == "magic" && selectedSpell != null && (weapon?.infiniteRunes == "all" || weapon?.infiniteRunes == selectedSpell.runeType)
                val simulatorRuneKey  = if (combatStyle == "magic" && selectedSpell != null && !staffCoversRune) selectedSpell.runeType else null
                val simulatorRuneCost = selectedSpell?.runeCost ?: 1

                // Potion: consume immediately on dungeon start, pass bonuses to simulator. Falls
                // back to the remembered potion, same as the picker's displayed selection (issue #1186).
                val potionKey     = _extra.value.selectedPotionKey ?: flags.activePotionKey?.takeIf { (inventory[it] ?: 0) > 0 }
                val potionBonuses = if (potionKey != null && (inventory[potionKey] ?: 0) > 0) {
                    playerRepo.consumeItems(mapOf(potionKey to 1))
                    boostRepo.boostedPotionEffects(flags, gameData.potionEffects[potionKey] ?: emptyMap())
                } else emptyMap()

                // Issue #2066: on the isle duration uses elder Agility only;
                // mainland floor/Chronos are neutralized like the queued path.
                val isElderDirect = flags.onElderIsle
                val elderAgilityDirect = flags.elderSkillLevels[Skills.AGILITY] ?: 1
                val mainlandAgilityDirect = mainlandLevels[Skills.AGILITY] ?: 1
                val mainlandFloorDirect = boostRepo.sessionFloorReductionMin(flags)
                val mainlandChronosDirect = townRepo.playerSessionDurationMultiplier(flags)

                val result = CombatSimulator.simulateDungeon(
                    dungeon             = HardMode.forStart(dungeon, playerRepo.gameDay(flags.dailyResetHour)),
                    enemies             = gameData.combatEnemies,
                    playerAttack        = (levels[Skills.ATTACK]    ?: 1) + boostRepo.combatStatBonus(Skills.ATTACK, flags, levels[Skills.ATTACK] ?: 1),
                    playerStrength      = (levels[Skills.STRENGTH]  ?: 1) + boostRepo.combatStatBonus(Skills.STRENGTH, flags, levels[Skills.STRENGTH] ?: 1),
                    playerDefence       = (levels[Skills.DEFENSE]   ?: 1) + totalDefenseBonus + boostRepo.combatStatBonus(Skills.DEFENSE, flags, levels[Skills.DEFENSE] ?: 1),
                    blessingDefBonus    = ChurchRepository.defBonus(flags, blessingPrayerCapeMult(flags, equipped, inventory.keys, gameData), gameData.blessings),
                    playerHp            = (levels[Skills.HITPOINTS] ?: 1) + boostRepo.hpLevelBonus(flags, levels[Skills.HITPOINTS] ?: 1) + flags.towerHpBonus,
                    weaponAttackBonus   = totalAttackBonus,
                    weaponStrengthBonus = totalStrengthBonus,
                    combatStyle         = combatStyle,
                    playerRanged        = (levels[Skills.RANGED]    ?: 1) + boostRepo.combatStatBonus(Skills.RANGED, flags, levels[Skills.RANGED] ?: 1),
                    playerMagic         = (levels[Skills.MAGIC]     ?: 1) + boostRepo.combatStatBonus(Skills.MAGIC, flags, levels[Skills.MAGIC] ?: 1),
                    rangedGearStrengthBonus = totalRangedStrBonus,
                    spellMaxHit         = (selectedSpell?.maxHit ?: 0) + totalMagicDmgBonus,
                    agilityLevel        = if (isElderDirect) 1 else mainlandAgilityDirect,
                    floorReductionMin     = if (isElderDirect) 0.0 else mainlandFloorDirect,
                    petBoostPct         = petBoostFor(player.pets, flags.ironman),
                    equippedFood        = availableFood,
                    foodHealValues      = foodHealValues,
                    potionBonuses       = potionBonuses,
                    availableArrows     = availableArrows,
                    arrowStrengthBonuses = ARROW_STRENGTH_BONUS,
                    runeKey             = simulatorRuneKey,
                    runeCostPerAttack   = simulatorRuneCost,
                    availableRunes      = if (simulatorRuneKey != null) inventory[simulatorRuneKey] ?: 0 else Int.MAX_VALUE,
                    attackSpeedSec      = weapon?.attackSpeed ?: CombatSimulator.BASE_ATTACK_SPEED_SEC,
                    eatThresholdPct     = flags.foodEatThresholdPct,
                    foodEatOrder        = flags.foodEatOrder,
                    chronosMultiplier   = if (isElderDirect) 1.0f else mainlandChronosDirect,
                    doubleHitChance     = boostRepo.doubleHitChance(flags),
                    secondChance        = boostRepo.secondChanceActive(flags),
                )

                val framesJson = json.encodeToString(
                    json.serializersModule.serializer<List<SessionFrame>>(),
                    result.frames,
                )
                val effectiveDurationMs = directDungeonDurationMs(
                    isElder = isElderDirect,
                    elderAgility = elderAgilityDirect,
                    mainlandAgility = mainlandAgilityDirect,
                    floorReductionMin = mainlandFloorDirect,
                    chronosMultiplier = mainlandChronosDirect,
                )
                val alarmOffsetMs = CombatSimulator.deathAlarmOffsetMs(result.frames, effectiveDurationMs / 60L)
                sessionRepo.startSession(
                    skillName        = "combat",
                    activityKey      = dungeonKey,
                    frames           = framesJson,
                    durationMs       = effectiveDurationMs,
                    skillDisplayName = GameStrings.dungeonName(context, dungeonKey),
                    alarmOffsetMs    = alarmOffsetMs,
                    weaponSlot       = activeWeaponSlot,
                    isElderSession   = flags.onElderIsle,
                )
                if (repeatCount > 1) {
                    val dungeonSnapshot = QueuedAction(
                        skillName        = "combat",
                        activityKey      = dungeonKey,
                        skillDisplayName = GameStrings.dungeonName(context, dungeonKey),
                        equippedSnapshot = player.equipped,
                        arrowsKey        = _extra.value.selectedArrowKey ?: flags.equippedArrows,
                        spellName        = if (combatStyle == "magic" && selectedSpell != null) selectedSpell.name else flags.activeSpell,
                        potionKey        = potionKey,
                        weaponSlot       = activeWeaponSlot,
                        repeatCount      = repeatCount,
                        isElderSession   = flags.onElderIsle,
                    )
                    playerRepo.updateFlags(playerRepo.getFlags().copy(
                        activeDungeonRepeatIndex    = 1,
                        activeDungeonRepeatTotal    = repeatCount,
                        activeDungeonRepeatSnapshot = dungeonSnapshot,
                    ))
                } else {
                    playerRepo.clearActiveDungeonRepeat()
                }
            } catch (e: Exception) {
                _extra.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.skill_session_start_failed, e.message ?: "")) }
            } finally {
                _extra.update { it.copy(startingSession = false, selectedPotionKey = null) }
            }
        }
    }

    fun startBossSession(bossKey: String) {
        viewModelScope.launch {
            // Awakened fights cost an Effigy each; say so up front instead of queueing a dud.
            HardMode.awakenedByKey(bossKey)?.let { aw ->
                if ((playerRepo.getInventory()[aw.effigy] ?: 0) <= 0) {
                    _extra.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.awakened_need_effigy, GameStrings.itemName(context, aw.effigy))) }
                    return@launch
                }
            }
            val repeatCount = _extra.value.selectedBossRepeatCount.coerceIn(1, MAX_BOSS_REPEAT_COUNT)
            if (sessionRepo.getActiveSession() != null) {
                // No food warning here by design (pre-existing; JD-A-002): boss starts
                // never warned. The sim input below reserves honestly, and a starved
                // run simply loses and stops the chain.
                val bossName     = GameStrings.bossName(context, bossKey)
                val queuedPlayer = playerRepo.getOrCreatePlayer()
                val queuedFlags: PlayerFlags          = json.decodeFromString(queuedPlayer.flags)
                val queuedEquipped: Map<String, String?> = json.decodeFromString(queuedPlayer.equipped)
                val queuedInventory: Map<String, Int> = json.decodeFromString(queuedPlayer.inventory)
                val bossWeaponSlot = _extra.value.selectedWeaponSlot
                    ?: queuedFlags.activeWeaponSlot
                    ?: EquipSlot.WEAPON_SLOTS.firstOrNull { queuedEquipped[it] != null }
                    ?: EquipSlot.WEAPON_ATK
                // Falls back to the remembered spell/potion the same way the picker's displayed
                // selection does (see uiState combine block) -- otherwise the picker shows a
                // remembered choice as selected while starting silently ignores it (issue #1186).
                val bossMainlandLevels: Map<String, Int> = json.decodeFromString(queuedPlayer.skillLevels)
                val bossQueuedLevels = if (queuedFlags.onElderIsle) bossMainlandLevels.mapValues { queuedFlags.elderSkillLevels[it.key] ?: 1 } else bossMainlandLevels
                // Same agility-scaled frames as a direct start, so a fight queued here shows the
                // same time as one re-queued with Repeat.
                val bossMs = (gameData.combatBoss(bossKey)?.durationMinutes ?: 1) * directBossFrameMs(
                    isElder           = queuedFlags.onElderIsle,
                    elderAgility      = queuedFlags.elderSkillLevels[Skills.AGILITY] ?: 1,
                    mainlandAgility   = bossMainlandLevels[Skills.AGILITY] ?: 1,
                    floorReductionMin = boostRepo.sessionFloorReductionMin(queuedFlags),
                    chronosMultiplier = townRepo.playerSessionDurationMultiplier(queuedFlags),
                )
                val bossXpMult = queueXpMult(queuedPlayer, queuedFlags)
                val bossQueuedSpell = resolveSpell(_extra.value.selectedSpell, queuedFlags, bossQueuedLevels[Skills.MAGIC] ?: 1)
                val bossQueuedWeapon = queuedEquipped[bossWeaponSlot]?.let { gameData.equipment[it] }
                val bossQueuedPotionKey = _extra.value.selectedPotionKey ?: queuedFlags.activePotionKey?.takeIf { (queuedInventory[it] ?: 0) > 0 }
                val bossPreviewXp = estimateBossPreviewXp(
                    bossKey       = bossKey,
                    weaponSlot    = bossWeaponSlot,
                    equipped      = queuedEquipped,
                    inventory     = queuedInventory,
                    levels        = bossQueuedLevels,
                    flags         = queuedFlags,
                    selectedSpell = bossQueuedSpell,
                    potionKey     = bossQueuedPotionKey,
                )
                val enqueued = playerRepo.enqueueAction(
                    QueuedAction(
                        skillName           = "boss",
                        activityKey         = bossKey,
                        skillDisplayName    = bossName,
                        estimatedDurationMs = bossMs,
                        estimatedXpGain     = (bossPreviewXp * bossXpMult).toLong(),
                        xpBoostMultAtQueue  = bossXpMult,
                        equippedSnapshot    = queuedPlayer.equipped,
                        arrowsKey           = _extra.value.selectedArrowKey ?: queuedFlags.equippedArrows,
                        spellName           = if (bossQueuedWeapon?.combatStyle == "magic" && bossQueuedSpell != null) bossQueuedSpell.name else queuedFlags.activeSpell,
                        potionKey           = bossQueuedPotionKey,
                        weaponSlot          = bossWeaponSlot,
                        repeatCount         = repeatCount,
                        isElderSession      = queuedFlags.onElderIsle,
                    )
                )
                if (enqueued) queuedSessionStarter.startNextQueued()
                _extra.update {
                    it.copy(
                        snackbarMessage    = if (enqueued) context.withAppLocale().getString(R.string.snackbar_added_to_queue, bossName) else context.withAppLocale().getString(R.string.snackbar_queue_full),
                        selectedBoss       = null,
                        selectedArrowKey   = null,
                        selectedPotionKey  = null,
                        selectedBossRepeatCount = 1,
                    )
                }
                return@launch
            }
            _extra.update { it.copy(startingSession = true, selectedBoss = null, selectedBossRepeatCount = 1) }
            try {
                val boss    = gameData.combatBoss(bossKey) ?: error("Unknown boss: $bossKey")
                val player  = playerRepo.getOrCreatePlayer()
                val mainlandLevels: Map<String, Int> = json.decodeFromString(player.skillLevels)
                val flags: PlayerFlags = try { json.decodeFromString(player.flags) } catch (_: Exception) { PlayerFlags() }
                // Elder boss fights read elder combat levels.
                val levels: Map<String, Int> = if (flags.onElderIsle) mainlandLevels.mapValues { flags.elderSkillLevels[it.key] ?: 1 } else mainlandLevels
                val equipped: Map<String, String?> = json.decodeFromString(player.equipped)
                val inventory: Map<String, Int>    = json.decodeFromString(player.inventory)
                val equipMap = HeirloomStats.resolveAll(gameData.equipment, levels, flags.heirloomXp)
                val activeWeaponSlot = _extra.value.selectedWeaponSlot
                    ?: flags.activeWeaponSlot
                    ?: EquipSlot.WEAPON_SLOTS.firstOrNull { equipped[it] != null }
                    ?: EquipSlot.WEAPON
                val bossWeapon = equipped[activeWeaponSlot]?.let { equipMap[it] }
                val totalDefBonus = EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.defenseBonus  ?: 0 } + (bossWeapon?.defenseBonus  ?: 0)

                // Falls back to the remembered potion, same as the picker's displayed selection (issue #1186).
                val potionKey     = _extra.value.selectedPotionKey ?: flags.activePotionKey?.takeIf { (inventory[it] ?: 0) > 0 }
                val potionBonuses = if (potionKey != null && (inventory[potionKey] ?: 0) > 0) {
                    playerRepo.consumeItems(mapOf(potionKey to 1))
                    boostRepo.boostedPotionEffects(flags, gameData.potionEffects[potionKey] ?: emptyMap())
                } else emptyMap()

                val combatStyle = when (bossWeapon?.combatStyle) {
                    "ranged"   -> "ranged"
                    "magic"    -> "magic"
                    "strength" -> "strength"
                    else       -> "melee"
                }
                val totalAtkBonus = EquipSlot.ARMOR_SLOTS.sumOf { slot ->
                    val eq = equipMap[equipped[slot]] ?: return@sumOf 0
                    eq.attackBonus + when (combatStyle) {
                        "ranged" -> eq.rangedAttackBonus ?: 0
                        "magic"  -> eq.magicAttackBonus  ?: 0
                        else     -> 0
                    }
                } + (bossWeapon?.attackBonus ?: 0) + when (combatStyle) {
                    "ranged" -> bossWeapon?.rangedAttackBonus ?: 0
                    "magic"  -> bossWeapon?.magicAttackBonus  ?: 0
                    else     -> 0
                }
                val totalStrBonus = EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.strengthBonus ?: 0 } + (bossWeapon?.strengthBonus ?: 0)
                val bossRangedStrBonus = if (combatStyle == "ranged") {
                    EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.rangedStrengthBonus ?: 0 } + (bossWeapon?.rangedStrengthBonus ?: 0)
                } else 0
                val bossMagicDmgBonus = if (combatStyle == "magic") {
                    EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.magicDamageBonus ?: 0 } + (bossWeapon?.magicDamageBonus ?: 0)
                } else 0
                // Falls back to the remembered spell, same as the picker's displayed selection (issue #1186).
                val selectedSpell = resolveSpell(_extra.value.selectedSpell, flags, levels[Skills.MAGIC] ?: 1)
                if (combatStyle == "magic" && selectedSpell == null) {
                    _extra.update { it.copy(snackbarMessage = "Select a spell before entering.", startingSession = false) }
                    return@launch
                }
                val magicLevel = levels[Skills.MAGIC] ?: 1
                if (combatStyle == "magic" && selectedSpell != null && magicLevel < selectedSpell.magicLevelRequired) {
                    _extra.update { it.copy(snackbarMessage = "Need Magic ${selectedSpell.magicLevelRequired} for ${selectedSpell.displayName}.", startingSession = false) }
                    return@launch
                }
                val preferredArrow = _extra.value.selectedArrowKey?.takeIf { (inventory[it] ?: 0) > 0 }
                val orderedArrowKeys = if (preferredArrow != null)
                    listOf(preferredArrow) + ARROW_TIERS.reversed().filter { it != preferredArrow && (inventory[it] ?: 0) > 0 }
                    else ARROW_TIERS.filter { (inventory[it] ?: 0) > 0 }
                val availableArrows = orderedArrowKeys.associateWith { inventory[it] ?: 0 }

                val bossStaffCoversRune = combatStyle == "magic" && selectedSpell != null && (bossWeapon?.infiniteRunes == "all" || bossWeapon?.infiniteRunes == selectedSpell.runeType)
                val bossRuneKey  = if (combatStyle == "magic" && selectedSpell != null && !bossStaffCoversRune) selectedSpell.runeType else null
                val bossRuneCost = selectedSpell?.runeCost ?: 1

                playerRepo.updateFlags(flags.copy(
                    activeWeaponSlot = activeWeaponSlot,
                    activeSpell = if (combatStyle == "magic" && selectedSpell != null) selectedSpell.name else flags.activeSpell,
                ))
                val equippedFoodKeys  = flags.equippedFood.keys
                val availableFood     = FoodReservation.available(inventory, equippedFoodKeys, sessionRepo.pendingFoodConsumed())

                val bossFrames = CombatSimulator.simulateBoss(
                    boss               = boss,
                    bossKey            = bossKey,
                    playerAttack       = (levels[Skills.ATTACK]    ?: 1) + (potionBonuses["attack"]   ?: 0) + boostRepo.combatStatBonus(Skills.ATTACK, flags, levels[Skills.ATTACK] ?: 1),
                    playerStrength     = (levels[Skills.STRENGTH]  ?: 1) + (potionBonuses["strength"] ?: 0) + boostRepo.combatStatBonus(Skills.STRENGTH, flags, levels[Skills.STRENGTH] ?: 1),
                    playerDefence      = (levels[Skills.DEFENSE]   ?: 1) + totalDefBonus + (potionBonuses["defense"] ?: 0) + boostRepo.combatStatBonus(Skills.DEFENSE, flags, levels[Skills.DEFENSE] ?: 1),
                    playerHp           = (levels[Skills.HITPOINTS] ?: 1) + boostRepo.hpLevelBonus(flags, levels[Skills.HITPOINTS] ?: 1) + flags.towerHpBonus,
                    weaponAttackBonus  = totalAtkBonus,
                    weaponStrBonus     = totalStrBonus,
                    combatStyle        = combatStyle,
                    playerRanged       = (levels[Skills.RANGED] ?: 1) + (potionBonuses["ranged"] ?: 0) + boostRepo.combatStatBonus(Skills.RANGED, flags, levels[Skills.RANGED] ?: 1),
                    playerMagic        = magicLevel + (potionBonuses["magic"] ?: 0) + boostRepo.combatStatBonus(Skills.MAGIC, flags, levels[Skills.MAGIC] ?: 1),
                    rangedGearStrengthBonus = bossRangedStrBonus,
                    spellMaxHit        = (selectedSpell?.maxHit ?: 0) + bossMagicDmgBonus,
                    availableArrows    = availableArrows,
                    arrowStrengthBonuses = ARROW_STRENGTH_BONUS,
                    equippedFood       = availableFood,
                    foodHealValues     = boostRepo.boostedFoodHeal(flags, gameData.foodHealValues),
                    blessingDefBonus   = ChurchRepository.defBonus(flags, blessingPrayerCapeMult(flags, equipped, inventory.keys, gameData), gameData.blessings),
                    runeKey            = bossRuneKey,
                    runeCostPerAttack  = bossRuneCost,
                    availableRunes     = if (bossRuneKey != null) inventory[bossRuneKey] ?: 0 else Int.MAX_VALUE,
                    attackSpeedSec     = bossWeapon?.attackSpeed ?: CombatSimulator.BASE_ATTACK_SPEED_SEC,
                    eatThresholdPct    = flags.foodEatThresholdPct,
                    foodEatOrder       = flags.foodEatOrder,
                    doubleHitChance     = boostRepo.doubleHitChance(flags),
                    secondChance        = boostRepo.secondChanceActive(flags),
                    mercenaries         = if (boss.raid) mercRepo.combatants(flags) else emptyList(),
                    blockedRareDrops    = HeirloomStats.ownedHeirloomKeys(gameData.equipment, inventory) + sessionRepo.pendingHeirloomKeys(),
                    potionAttackBonus   = when (combatStyle) { "ranged" -> potionBonuses["ranged"] ?: 0; "magic" -> potionBonuses["magic"] ?: 0; else -> potionBonuses["attack"] ?: 0 },
                    potionStrengthBonus = when (combatStyle) { "ranged" -> potionBonuses["ranged"] ?: 0; "magic" -> 0; else -> potionBonuses["strength"] ?: 0 },
                    potionDefenseBonus  = potionBonuses["defense"] ?: 0,
                )

                val framesJson = json.encodeToString(
                    json.serializersModule.serializer<List<SessionFrame>>(),
                    bossFrames,
                )
                // Issue #2066: on the isle boss frames use elder Agility only.
                val isElderBossDirect = flags.onElderIsle
                val elderAgilityBossDirect = flags.elderSkillLevels[Skills.AGILITY] ?: 1
                val mainlandAgilityBossDirect = mainlandLevels[Skills.AGILITY] ?: 1
                val mainlandFloorBossDirect = boostRepo.sessionFloorReductionMin(flags)
                val mainlandChronosBossDirect = townRepo.playerSessionDurationMultiplier(flags)
                val frameMs = directBossFrameMs(
                    isElder = isElderBossDirect,
                    elderAgility = elderAgilityBossDirect,
                    mainlandAgility = mainlandAgilityBossDirect,
                    floorReductionMin = mainlandFloorBossDirect,
                    chronosMultiplier = mainlandChronosBossDirect,
                )
                val bossDurationMs = boss.durationMinutes * frameMs
                if (!playerRepo.consumeEffigy(bossKey)) {
                    val effigy = HardMode.awakenedByKey(bossKey)?.effigy.orEmpty()
                    _extra.update { it.copy(startingSession = false, snackbarMessage = context.withAppLocale().getString(R.string.awakened_need_effigy, GameStrings.itemName(context, effigy))) }
                    return@launch
                }
                sessionRepo.startSession(
                    skillName        = "boss",
                    activityKey      = bossKey,
                    frames           = framesJson,
                    durationMs       = bossDurationMs,
                    skillDisplayName = GameStrings.bossName(context, bossKey),
                    // endsAt is cosmetic (full duration, no outcome spoiler); the alarm
                    // ends the session at the exact death tick within the final frame.
                    alarmOffsetMs    = CombatSimulator.bossEndAlarmOffsetMs(bossFrames, boss.durationMinutes, frameMs),
                    weaponSlot       = activeWeaponSlot,
                    isElderSession   = flags.onElderIsle,
                )
                if (repeatCount > 1) {
                    val bossSnapshot = QueuedAction(
                        skillName        = "boss",
                        activityKey      = bossKey,
                        skillDisplayName = GameStrings.bossName(context, bossKey),
                        equippedSnapshot = player.equipped,
                        arrowsKey        = _extra.value.selectedArrowKey ?: flags.equippedArrows,
                        spellName        = if (combatStyle == "magic" && selectedSpell != null) selectedSpell.name else flags.activeSpell,
                        potionKey        = potionKey,
                        weaponSlot       = activeWeaponSlot,
                        repeatCount      = repeatCount,
                        isElderSession   = flags.onElderIsle,
                    )
                    playerRepo.updateFlags(playerRepo.getFlags().copy(
                        activeBossRepeatIndex    = 1,
                        activeBossRepeatTotal    = repeatCount,
                        activeBossRepeatSnapshot = bossSnapshot,
                    ))
                } else {
                    playerRepo.clearActiveBossRepeat()
                }
            } catch (e: Exception) {
                _extra.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.combat_start_failed, e.message ?: "")) }
            } finally {
                _extra.update { it.copy(startingSession = false, selectedPotionKey = null) }
            }
        }
    }

    // ------------------------------------------------------------------
    // Session collect / abandon
    // ------------------------------------------------------------------

    fun abandonSession() {
        viewModelScope.launch {
            val session = sessionRepo.getActiveSession() ?: return@launch
            if (session.skillName == "combat" || session.skillName == "boss") {
                abandonCombatSession(session)
                queuedSessionStarter.startNextQueued()
            }
        }
    }

    /**
     * Consumes arrows fired and runes cast so far (frames are pre-simulated, so nothing is deducted
     * until abandon/collect time) and deletes the session. Shared by [abandonSession] and
     * [prestigeSkill] — prestiging a combat skill mid-fight must abandon the same way a manual
     * abandon does, or the fight keeps running against stats that no longer match its frames
     * (issue #1144).
     */
    private suspend fun abandonCombatSession(session: SkillSession) {
        val frames: List<SessionFrame> = json.decodeFromString(session.frames)
        val totalMs = (session.endsAt - session.startedAt).coerceAtLeast(1L)
        val perFrameMs = totalMs / frames.size.coerceAtLeast(1)
        val elapsed = System.currentTimeMillis() - session.startedAt
        val framesElapsed = (elapsed / perFrameMs).toInt().coerceIn(0, frames.size)
        val arrowsUsed = mutableMapOf<String, Int>()
        val runesUsed  = mutableMapOf<String, Int>()
        for (frame in frames.take(framesElapsed)) {
            for ((arrow, qty) in frame.arrowsConsumed) arrowsUsed[arrow] = (arrowsUsed[arrow] ?: 0) + qty
            for ((rune,  qty) in frame.runesConsumed)  runesUsed[rune]   = (runesUsed[rune] ?: 0) + qty
        }
        if (arrowsUsed.isNotEmpty()) playerRepo.consumeItems(arrowsUsed)
        if (runesUsed.isNotEmpty())  playerRepo.consumeItems(runesUsed)
        sessionRepo.abandonSession(session.sessionId)
        if (session.skillName == "boss") playerRepo.clearActiveBossRepeat()
        if (session.skillName == "combat") playerRepo.clearActiveDungeonRepeat()
    }

    fun debugFinishSession() {
        viewModelScope.launch {
            queuedSessionStarter.debugFinishActiveSessionWithRepeats()
        }
    }

    fun snackbarConsumed()  = _extra.update { it.copy(snackbarMessage = null) }
    fun petDialogConsumed() = _extra.update { it.copy(petFoundName = null) }

    fun prestigeSkill(skillName: String) {
        viewModelScope.launch {
            // The active session (fight included) is deliberately left running: it completes
            // with its real result and pays out loot without XP (the eligibility check at
            // collection zeroes it), so the misleading silently-voided outcome that the old
            // abandon-on-prestige workaround existed for (issue #1144) can't occur anymore.
            // Only queued actions are evicted — they haven't started and can't start at level 1.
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
            // The repository resets flags.activeSpell if it now outlevels the player; drop the
            // in-memory pick too or the Gear tab keeps showing the stale spell (issue #1256).
            if (skillName == Skills.MAGIC) _extra.update { it.copy(selectedSpell = null) }
        }
    }

    fun confirmStartWithoutFood() {
        val key = _extra.value.pendingDungeonKey ?: return
        _extra.update { it.copy(noFoodWarningPending = false, pendingDungeonKey = null) }
        startDungeonSession(key, bypassFoodWarning = true)
    }

    fun dismissNoFoodWarning() {
        _extra.update { it.copy(noFoodWarningPending = false, pendingDungeonKey = null) }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private fun buildCapeMessage(capes: List<String>): String? {
        if (capes.isEmpty()) return null
        val names = capes.joinToString(", ") { GameStrings.itemName(context, it) }
        return context.withAppLocale().getString(R.string.home_congratulations_received, names)
    }

    // ------------------------------------------------------------------
    // Dungeon survival simulation
    // ------------------------------------------------------------------

    private fun buildCombatFingerprint(player: Player, pending: Map<String, Int> = emptyMap()): String {
        val levels    = try { json.decodeFromString<Map<String, Int>>(player.skillLevels) } catch (_: Exception) { emptyMap() }
        val flags     = try { json.decodeFromString<PlayerFlags>(player.flags) } catch (_: Exception) { PlayerFlags() }
        val inventory = try { json.decodeFromString<Map<String, Int>>(player.inventory) } catch (_: Exception) { emptyMap() }
        // Pending-aware remainder so badges refresh when the backlog changes.
        val remaining = FoodReservation.remaining(flags.equippedFood.keys.associateWith { inventory[it] ?: 0 }, pending)
        val foodQtys  = flags.equippedFood.keys.sorted().joinToString(",") { "$it=${remaining[it] ?: 0}" }
        val ratedSkills = listOf(
            Skills.ATTACK, Skills.STRENGTH, Skills.DEFENSE,
            Skills.HITPOINTS, Skills.RANGED, Skills.MAGIC, Skills.AGILITY,
        )
        val combatLevels = ratedSkills.joinToString(",") { "${it}=${levels[it] ?: 1}" }
        val elderCombatLevels = ratedSkills.joinToString(",") { "${it}=${flags.elderSkillLevels[it] ?: 1}" }
        return "$combatLevels|$elderCombatLevels|${player.equipped}|${flags.equippedFood}|$foodQtys|${flags.prestigeNodes},${flags.characterRace}|${flags.activeWeaponSlot}|${flags.activeSpell}|${flags.activeBlessingKey}|${flags.activeBlessingExpiresAt}"
    }

    /** Gear and stats a rating run fights with, resolved on one location's levels. */
    private class RatingLoadout(
        val weapon: EquipmentData?,
        val combatStyle: String,
        val totalAtk: Int,
        val totalStr: Int,
        val atk: Int,
        val str: Int,
        val def: Int,
        val hp: Int,
        val rng: Int,
        val mgc: Int,
        val spellMaxHit: Int,
    )

    private fun simulateAllDungeons(player: Player, pending: Map<String, Int> = emptyMap()): Map<String, CombatSimulator.SurvivalRating> {
        val mainlandLevels = try { json.decodeFromString<Map<String, Int>>(player.skillLevels) } catch (_: Exception) { emptyMap() }
        val equipped  = try { json.decodeFromString<Map<String, String?>>(player.equipped) } catch (_: Exception) { emptyMap() }
        val flags     = try { json.decodeFromString<PlayerFlags>(player.flags) } catch (_: Exception) { PlayerFlags() }
        val inventory = try { json.decodeFromString<Map<String, Int>>(player.inventory) } catch (_: Exception) { emptyMap() }

        val activeWeaponSlot = flags.activeWeaponSlot
            ?: EquipSlot.WEAPON_SLOTS.firstOrNull { equipped[it] != null }
            ?: EquipSlot.WEAPON_ATK
        val activeSpell = flags.activeSpell?.let { gameData.spells[it] }

        fun loadoutFor(levels: Map<String, Int>): RatingLoadout {
            val equipMap = HeirloomStats.resolveAll(gameData.equipment, levels, flags.heirloomXp)
            val weapon       = equipped[activeWeaponSlot]?.let { equipMap[it] }
            val combatStyle  = when (weapon?.combatStyle) {
                "ranged" -> "ranged"; "magic" -> "magic"; "strength" -> "strength"; else -> "attack"
            }

            val armorAtk = EquipSlot.ARMOR_SLOTS.sumOf { slot ->
                val eq = equipMap[equipped[slot]] ?: return@sumOf 0
                eq.attackBonus + when (combatStyle) {
                    "ranged" -> eq.rangedAttackBonus ?: 0; "magic" -> eq.magicAttackBonus ?: 0; else -> 0
                }
            }
            val armorStr = when (combatStyle) {
                "ranged" -> EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.rangedStrengthBonus ?: 0 }
                else     -> EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.strengthBonus ?: 0 }
            }
            val armorDef = EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.defenseBonus ?: 0 }

            val totalAtk = armorAtk + (weapon?.attackBonus ?: 0) + when (combatStyle) {
                "ranged" -> weapon?.rangedAttackBonus ?: 0; "magic" -> weapon?.magicAttackBonus ?: 0; else -> 0
            }
            val totalStr = armorStr + when (combatStyle) {
                "ranged" -> weapon?.rangedStrengthBonus ?: 0; else -> weapon?.strengthBonus ?: 0
            }
            val totalDef = armorDef + (weapon?.defenseBonus ?: 0)

            return RatingLoadout(
                weapon      = weapon,
                combatStyle = combatStyle,
                totalAtk    = totalAtk,
                totalStr    = totalStr,
                atk = (levels[Skills.ATTACK]    ?: 1) + boostRepo.combatStatBonus(Skills.ATTACK, flags, levels[Skills.ATTACK] ?: 1),
                str = (levels[Skills.STRENGTH]  ?: 1) + boostRepo.combatStatBonus(Skills.STRENGTH, flags, levels[Skills.STRENGTH] ?: 1),
                def = (levels[Skills.DEFENSE]   ?: 1) + totalDef + boostRepo.combatStatBonus(Skills.DEFENSE, flags, levels[Skills.DEFENSE] ?: 1),
                hp  = (levels[Skills.HITPOINTS] ?: 1) + boostRepo.hpLevelBonus(flags, levels[Skills.HITPOINTS] ?: 1) + flags.towerHpBonus,
                rng = (levels[Skills.RANGED]    ?: 1) + boostRepo.combatStatBonus(Skills.RANGED, flags, levels[Skills.RANGED] ?: 1),
                mgc = (levels[Skills.MAGIC]     ?: 1) + boostRepo.combatStatBonus(Skills.MAGIC, flags, levels[Skills.MAGIC] ?: 1),
                spellMaxHit = if (combatStyle == "magic") activeSpell?.maxHit ?: 0 else 0,
            )
        }
        val mainland = loadoutFor(mainlandLevels)
        // Isle fights run on isle levels, and heirloom gear scales with the wielder's level, so
        // the same equipped gear is rated the way a real isle start would resolve it.
        val isle = loadoutFor(mainlandLevels.mapValues { flags.elderSkillLevels[it.key] ?: 1 })

        val availableArrows = ARROW_TIERS.filter { (inventory[it] ?: 0) > 0 }.associate { it to (inventory[it] ?: 0) }

        // Pending-aware estimate input (issue #1960): same source as real starts.
        val foodQtys = FoodReservation.available(inventory, flags.equippedFood.keys, pending)
        val agility = mainlandLevels[Skills.AGILITY] ?: 1

        return gameData.dungeons.mapValues { (_, dungeon) ->
            val lo = if (dungeon.name in ELDER_DUNGEON_KEYS) isle else mainland
            var survived = 0
            repeat(SURVIVAL_SIM_RUNS) {
                val result = CombatSimulator.simulateDungeon(
                    dungeon             = dungeon,
                    enemies             = gameData.enemies,
                    playerAttack        = lo.atk,
                    playerStrength      = lo.str,
                    playerDefence       = lo.def,
                    blessingDefBonus    = ChurchRepository.defBonus(flags, blessingPrayerCapeMult(flags, equipped, inventory.keys, gameData), gameData.blessings),
                    playerHp            = lo.hp,
                    weaponAttackBonus   = lo.totalAtk,
                    weaponStrengthBonus = lo.totalStr,
                    combatStyle         = lo.combatStyle,
                    playerRanged        = lo.rng,
                    playerMagic         = lo.mgc,
                    rangedGearStrengthBonus = if (lo.combatStyle == "ranged") lo.totalStr else 0,
                    spellMaxHit         = lo.spellMaxHit,
                    agilityLevel        = agility,
                    floorReductionMin     = boostRepo.sessionFloorReductionMin(flags),
                    equippedFood        = foodQtys,
                    foodHealValues      = gameData.foodHealValues,
                    availableArrows     = availableArrows,
                    arrowStrengthBonuses = ARROW_STRENGTH_BONUS,
                    attackSpeedSec      = lo.weapon?.attackSpeed ?: CombatSimulator.BASE_ATTACK_SPEED_SEC,
                    eatThresholdPct     = flags.foodEatThresholdPct,
                    foodEatOrder        = flags.foodEatOrder,
                    chronosMultiplier   = townRepo.playerSessionDurationMultiplier(flags),
                    random              = Random.Default,
                    doubleHitChance     = boostRepo.doubleHitChance(flags),
                    secondChance        = boostRepo.secondChanceActive(flags),
                )
                if (result.frames.none { it.died }) survived++
            }
            val survivalPct = survived.toDouble() / SURVIVAL_SIM_RUNS
            when {
                survivalPct >= 0.9 -> CombatSimulator.SurvivalRating.LIKELY
                survivalPct >= 0.5 -> CombatSimulator.SurvivalRating.RISKY
                else               -> CombatSimulator.SurvivalRating.UNLIKELY
            }
        }
    }

    // ------------------------------------------------------------------
    // Arrow tables
    // ------------------------------------------------------------------

    /** Arrow tiers from best to worst (for picking the strongest available). */
    private val ARROW_TIERS = ArrowStats.TIERS_BEST_FIRST

    /** Strength bonus each arrow tier contributes to the max-hit formula. */
    private val ARROW_STRENGTH_BONUS = ArrowStats.STRENGTH_BONUS

    /** Returns the combined XP boost % from all "combat" and "all" pets the player owns. */
    private fun petBoostFor(petsJson: String, ironman: Boolean = false): Int {
        val pets = try {
            json.decodeFromString<List<OwnedPet>>(petsJson)
        } catch (_: Exception) { return 0 }
        return PetBattle.boostingPets(pets, ironman).sumOf { pet ->
            val pd = gameData.pets[pet.id]
            if (pd != null && (pd.boostedSkill == "combat" || pd.boostedSkill == "all")) PetBattle.boostPercent(pd.boostPercent, pet.xp) else 0
        }
    }

    // ------------------------------------------------------------------
    // Queue preview: throwaway simulation runs used only to estimate the
    // "Up Next" XP number for a session that hasn't started yet (issue #1078).
    // Food/arrows/runes are treated as unlimited since this never consumes
    // inventory — it's a best-case display estimate, not the real session.
    // ------------------------------------------------------------------

    /** The XP multiplier a queued fight's estimate carries, as Repeat on Home computes it. */
    private fun queueXpMult(player: Player, flags: PlayerFlags): Double = predictionXpMult(
        flags.ironman, flags.onElderIsle,
        (if (flags.xpBoostExpiresAt > System.currentTimeMillis()) 2.0 else 1.0) *
            ChurchRepository.xpMultiplier(flags, blessingPrayerCapeMult(player, flags, gameData), gameData.blessings),
    )

    private fun estimateBossPreviewXp(
        bossKey: String,
        weaponSlot: String,
        equipped: Map<String, String?>,
        inventory: Map<String, Int>,
        levels: Map<String, Int>,
        flags: PlayerFlags,
        selectedSpell: SpellData?,
        potionKey: String?,
    ): Long {
        val equipMap = HeirloomStats.resolveAll(gameData.equipment, levels, flags.heirloomXp)
        val boss   = gameData.combatBoss(bossKey) ?: return 0L
        val weapon = equipped[weaponSlot]?.let { equipMap[it] }
        val combatStyle = when (weapon?.combatStyle) {
            "ranged"   -> "ranged"
            "magic"    -> "magic"
            "strength" -> "strength"
            else       -> "melee"
        }
        if (combatStyle == "magic" && selectedSpell == null) return 0L
        val magicLevel = levels[Skills.MAGIC] ?: 1
        if (combatStyle == "magic" && selectedSpell != null && magicLevel < selectedSpell.magicLevelRequired) return 0L

        val potionBonuses = potionKey?.let { gameData.potionEffects[it] } ?: emptyMap()
        val totalAtkBonus = EquipSlot.ARMOR_SLOTS.sumOf { slot ->
            val eq = equipMap[equipped[slot]] ?: return@sumOf 0
            eq.attackBonus + when (combatStyle) {
                "ranged" -> eq.rangedAttackBonus ?: 0
                "magic"  -> eq.magicAttackBonus  ?: 0
                else     -> 0
            }
        } + (weapon?.attackBonus ?: 0) + when (combatStyle) {
            "ranged" -> weapon?.rangedAttackBonus ?: 0
            "magic"  -> weapon?.magicAttackBonus  ?: 0
            else     -> 0
        }
        val totalStrBonus = EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.strengthBonus ?: 0 } + (weapon?.strengthBonus ?: 0)
        val totalDefBonus = EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.defenseBonus  ?: 0 } + (weapon?.defenseBonus  ?: 0)
        val bossRangedStrBonus = if (combatStyle == "ranged")
            EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.rangedStrengthBonus ?: 0 } + (weapon?.rangedStrengthBonus ?: 0)
        else 0
        val bossMagicDmgBonus = if (combatStyle == "magic")
            EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.magicDamageBonus ?: 0 } + (weapon?.magicDamageBonus ?: 0)
        else 0

        val staffCoversRune  = combatStyle == "magic" && selectedSpell != null && (weapon?.infiniteRunes == "all" || weapon?.infiniteRunes == selectedSpell.runeType)
        val bossRuneKey      = if (combatStyle == "magic" && selectedSpell != null && !staffCoversRune) selectedSpell.runeType else null

        val bossFrames = CombatSimulator.simulateBoss(
            boss               = boss,
            bossKey            = bossKey,
            playerAttack       = (levels[Skills.ATTACK]    ?: 1) + (potionBonuses["attack"]   ?: 0) + boostRepo.combatStatBonus(Skills.ATTACK, flags, levels[Skills.ATTACK] ?: 1),
            playerStrength     = (levels[Skills.STRENGTH]  ?: 1) + (potionBonuses["strength"] ?: 0) + boostRepo.combatStatBonus(Skills.STRENGTH, flags, levels[Skills.STRENGTH] ?: 1),
            playerDefence      = (levels[Skills.DEFENSE]   ?: 1) + totalDefBonus + (potionBonuses["defense"] ?: 0) + boostRepo.combatStatBonus(Skills.DEFENSE, flags, levels[Skills.DEFENSE] ?: 1),
            playerHp           = (levels[Skills.HITPOINTS] ?: 1) + boostRepo.hpLevelBonus(flags, levels[Skills.HITPOINTS] ?: 1) + flags.towerHpBonus,
            weaponAttackBonus  = totalAtkBonus,
            weaponStrBonus     = totalStrBonus,
            combatStyle        = combatStyle,
            playerRanged       = (levels[Skills.RANGED] ?: 1) + (potionBonuses["ranged"] ?: 0) + boostRepo.combatStatBonus(Skills.RANGED, flags, levels[Skills.RANGED] ?: 1),
            playerMagic        = magicLevel + (potionBonuses["magic"] ?: 0) + boostRepo.combatStatBonus(Skills.MAGIC, flags, levels[Skills.MAGIC] ?: 1),
            rangedGearStrengthBonus = bossRangedStrBonus,
            spellMaxHit        = (selectedSpell?.maxHit ?: 0) + bossMagicDmgBonus,
            availableArrows    = ARROW_TIERS.associateWith { Int.MAX_VALUE },
            arrowStrengthBonuses = ARROW_STRENGTH_BONUS,
            equippedFood       = flags.equippedFood.keys.associateWith { Int.MAX_VALUE },
            foodHealValues     = gameData.foodHealValues,
            blessingDefBonus   = ChurchRepository.defBonus(flags, blessingPrayerCapeMult(flags, equipped, inventory.keys, gameData), gameData.blessings),
            runeKey            = bossRuneKey,
            runeCostPerAttack  = selectedSpell?.runeCost ?: 1,
            availableRunes     = Int.MAX_VALUE,
            attackSpeedSec     = weapon?.attackSpeed ?: CombatSimulator.BASE_ATTACK_SPEED_SEC,
            eatThresholdPct    = flags.foodEatThresholdPct,
            foodEatOrder       = flags.foodEatOrder,
            doubleHitChance     = boostRepo.doubleHitChance(flags),
            secondChance        = boostRepo.secondChanceActive(flags),
            blockedRareDrops   = HeirloomStats.ownedHeirloomKeys(gameData.equipment, inventory),
            mercenaries         = if (boss.raid) mercRepo.combatants(flags) else emptyList(),
        )
        // The Last Elder pays elder level scaling and Sapphires per combat skill.
        if (flags.onElderIsle) return isleFramesXp(bossFrames, "boss", flags.elderSkillLevels, flags.embeddedSigils)
        return bossFrames.sumOf { it.xpGain.toLong() }
    }
}

/** Returns the fraction of consumed ammo/runes a player recoups: 25% at level 1, 75% at level 99. */
private fun reclaimChance(level: Int): Double = 0.25 + (level - 1) / 98.0 * 0.50
