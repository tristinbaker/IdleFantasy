package com.fantasyidler.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fantasyidler.R
import com.fantasyidler.data.json.SiegeData
import com.fantasyidler.data.json.SiegeFaction
import com.fantasyidler.data.model.OwnedPet
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.data.model.SessionFrame
import com.fantasyidler.data.model.SiegeLoadout
import com.fantasyidler.data.model.SiegeRecord
import com.fantasyidler.data.model.SiegeWarband
import com.fantasyidler.data.model.SkillSession
import com.fantasyidler.data.model.Skills
import com.fantasyidler.repository.SaveSlotRepository
import com.fantasyidler.repository.BoostRepository
import com.fantasyidler.repository.GameDataRepository
import com.fantasyidler.repository.PlayerRepository
import com.fantasyidler.repository.SessionRepository
import com.fantasyidler.repository.SiegeCollectResult
import com.fantasyidler.repository.SiegeRepository
import com.fantasyidler.repository.SiegeStartResult
import com.fantasyidler.repository.TownRepository
import com.fantasyidler.repository.UpgradeBuildingResult
import com.fantasyidler.simulator.ArrowStats
import com.fantasyidler.simulator.PetBattle
import com.fantasyidler.simulator.SiegeSimulator
import com.fantasyidler.ui.screen.siegeWeakPoint
import com.fantasyidler.util.GameStrings
import com.fantasyidler.util.withAppLocale
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import javax.inject.Inject

/** The six kinds of supply a siege can spend, and which defense spends each (null = always usable). */
enum class SiegeSupplyKind(val building: String?) {
    ARROWS(SiegeRepository.ARCHER_TOWER),
    RUNES(SiegeRepository.MAGE_TOWER),
    LOGS(SiegeRepository.OIL_CAULDRON),
    SPIKES(SiegeRepository.SPIKE_PIT),
    FOOD(null),
    REPAIR(null),
}

/** One pickable supply: [power] is its strength for that kind; [usable] is false when a level is too low. */
/** Matches [com.fantasyidler.repository.bestSiegeSupply]'s tie-break, so Best available is the last listed. */
private val SUPPLY_ORDER = compareBy<SiegeSupplyOption> { it.power }.thenBy { it.owned }

data class SiegeSupplyOption(val key: String, val owned: Int, val power: Int, val usable: Boolean = true, val label: String? = null)

data class SiegeSupplyUi(
    val kind: SiegeSupplyKind,
    /** The defense that spends it is built (always true for food and repairs). */
    val available: Boolean,
    /** The loadout's choice: [SiegeLoadout.BEST], an item key, or null for none. */
    val choice: String?,
    /** What the siege would use if it started now, and how many there are. */
    val resolved: String?,
    val resolvedCount: Int,
    val options: List<SiegeSupplyOption>,
)

data class SiegeGarrisonUi(val emoji: String, val name: String, val kind: String, val hp: Int)

data class SiegeSessionUi(val sessionId: String, val startedAt: Long, val endsAt: Long, val completed: Boolean)

/** The Home screen's view of the siege slot (see HomeViewModel.siegeHome). */
data class SiegeHomeUi(
    val factionId: String,
    val emoji: String,
    val threat: Int,
    val warlord: Boolean,
    /** When the warband reaches the walls (before its siege starts). */
    val arrivesAt: Long,
    /** The clock is stopped while the player is on Elder Isle. */
    val paused: Boolean,
    /** Set once the siege is under way. */
    val sessionId: String?,
    val endsAt: Long,
    val completed: Boolean,
)

data class SiegeUiState(
    val isLoading: Boolean = true,
    val unlocked: Boolean = false,
    val siegesOff: Boolean = false,
    val onElderIsle: Boolean = false,
    val threat: Int = 1,
    val bestThreat: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    val warlordsSlain: Int = 0,
    val warband: SiegeWarband? = null,
    val faction: SiegeFaction? = null,
    /** "melee", "ranged" or "magic": what the warband defends worst against. */
    val weakPoint: String? = null,
    val waves: Int = 0,
    val waveSize: Int = 0,
    val session: SiegeSessionUi? = null,
    val supplies: List<SiegeSupplyUi> = emptyList(),
    val garrison: List<SiegeGarrisonUi> = emptyList(),
    val guardPet: String? = null,
    /** Owned pets that can stand guard: id to "emoji name (Lv)". */
    val pets: List<Pair<String, String>> = emptyList(),
    val defenseTiers: Map<String, Int> = emptyMap(),
    val constructionLevel: Int = 1,
    val extraDiscountPerMille: Int = 0,
    val coins: Long = 0L,
    val inventory: Map<String, Int> = emptyMap(),
    val history: List<SiegeRecord> = emptyList(),
    /** The last collected siege can be rewatched. */
    val canRewatch: Boolean = false,
    val showEndTime: Boolean = true,
    val result: SiegeCollectResult? = null,
    val snackbarMessage: String? = null,
)

/** The Town Siege screen: the coming warband, supplies and garrison, the defenses, and past sieges. */
@HiltViewModel
class SiegeViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playerRepo: PlayerRepository,
    sessionRepo: SessionRepository,
    private val siegeRepo: SiegeRepository,
    val townRepo: TownRepository,
    private val boostRepo: BoostRepository,
    val gameData: GameDataRepository,
    private val json: Json,
    private val saveSlotRepo: SaveSlotRepository,
) : ViewModel() {

    private val _extra = MutableStateFlow(SiegeUiState())
    val data: SiegeData get() = gameData.siege

    val uiState: StateFlow<SiegeUiState> = combine(
        playerRepo.playerFlow,
        sessionRepo.activeWorkerSessionFlow(SiegeRepository.SIEGE_SLOT),
        _extra,
    ) { player, session, extra ->
        if (player == null) return@combine extra
        val flags: PlayerFlags = try { json.decodeFromString(player.flags) } catch (_: Exception) { PlayerFlags() }
        val inventory: Map<String, Int> = try { json.decodeFromString(player.inventory) } catch (_: Exception) { emptyMap() }
        val levels: Map<String, Int> = try { json.decodeFromString(player.skillLevels) } catch (_: Exception) { emptyMap() }
        val pets: List<OwnedPet> = try { json.decodeFromString(player.pets) } catch (_: Exception) { emptyList() }
        val ctx = context.withAppLocale()
        val threat = flags.siegeWarband?.threat ?: flags.siegeThreat
        val faction = flags.siegeWarband?.let { wb -> data.factions.firstOrNull { it.id == wb.factionId } } ?: SiegeSimulator.factionFor(data, threat)
        // What the town would field if the warband arrived now.
        val preview = siegeRepo.buildSetup(
            flags.siegeWarband ?: SiegeWarband(faction.id, threat, SiegeSimulator.hasWarlord(threat), 0L, 0L),
            flags, inventory, levels, pets, System.currentTimeMillis(),
        )
        extra.copy(
            isLoading     = false,
            unlocked      = SiegeRepository.unlocked(flags),
            siegesOff     = flags.siegesOff,
            onElderIsle   = flags.onElderIsle,
            threat        = threat,
            bestThreat    = flags.siegeBestThreat,
            wins          = flags.siegeWins,
            losses        = flags.siegeLosses,
            warlordsSlain = flags.siegeWarlordsSlain,
            warband       = flags.siegeWarband,
            faction       = faction,
            weakPoint     = siegeWeakPoint(faction, gameData.enemies),
            waves         = SiegeSimulator.waveCount(threat),
            waveSize      = SiegeSimulator.waveSize(threat),
            session       = session?.let { SiegeSessionUi(it.sessionId, it.startedAt, it.endsAt, it.completed) },
            supplies      = supplies(flags, inventory, levels, preview),
            garrison      = preview.garrison.map { d -> garrisonUi(ctx, d, pets) },
            guardPet      = flags.siegeGuardPet?.takeIf { id -> pets.any { it.id == id } },
            pets          = pets.mapNotNull { p ->
                gameData.pets[p.id]?.let { pd ->
                    val level = PetBattle.level(p.xp)
                    p.id to "${pd.emoji} ${GameStrings.petStageName(ctx, p.id, PetBattle.stage(level))}  ${ctx.getString(R.string.pet_battle_level, level)}"
                }
            },
            defenseTiers  = SiegeRepository.DEFENSES.associateWith { flags.townBuildingTiers[it] ?: 0 },
            constructionLevel = levels[Skills.CONSTRUCTION] ?: 1,
            extraDiscountPerMille = boostRepo.builderDiscountPerMille(flags),
            coins         = player.coins,
            inventory     = inventory,
            history       = flags.siegeHistory,
            canRewatch    = flags.siegeLastReplay != null,
            showEndTime   = flags.showSessionEndTime,
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SiegeUiState())

    init {
        viewModelScope.launch { siegeRepo.tick() }
    }

    private fun garrisonUi(ctx: Context, d: SiegeSimulator.Defender, pets: List<OwnedPet>): SiegeGarrisonUi = when (d.kind) {
        "merc" -> SiegeGarrisonUi(gameData.mercenaries.firstOrNull { it.id == d.id }?.emoji ?: "⚔️", GameStrings.mercName(ctx, d.id), d.kind, d.maxHp)
        "pet"  -> SiegeGarrisonUi(gameData.pets[d.id]?.emoji ?: "🐾", GameStrings.petStageName(ctx, d.id, ownedPetStage(pets, d.id)), d.kind, d.maxHp)
        else   -> SiegeGarrisonUi("💂", ctx.getString(R.string.siege_guard_name), d.kind, d.maxHp)
    }

    private fun supplies(flags: PlayerFlags, inventory: Map<String, Int>, levels: Map<String, Int>, preview: SiegeSimulator.Setup): List<SiegeSupplyUi> {
        val loadout = flags.siegeLoadout
        fun built(kind: SiegeSupplyKind) = kind.building == null || (flags.townBuildingTiers[kind.building] ?: 0) > 0
        val firemaking = levels[Skills.FIREMAKING] ?: 1
        val spells = siegeRepo.spellsByRune(levels[Skills.MAGIC] ?: 1)
        val construction = levels[Skills.CONSTRUCTION] ?: 1
        fun ui(kind: SiegeSupplyKind, choice: String?, resolved: SiegeSimulator.Supply?, options: List<SiegeSupplyOption>) =
            SiegeSupplyUi(kind, built(kind), choice, resolved?.item, resolved?.count ?: 0, options)
        return listOf(
            ui(SiegeSupplyKind.ARROWS, loadout.arrows, preview.arrows,
                ArrowStats.STRENGTH_BONUS.map { (k, p) -> SiegeSupplyOption(k, inventory[k] ?: 0, p) }),
            ui(SiegeSupplyKind.RUNES, loadout.runes, preview.runes,
                spells.map { (rune, s) -> SiegeSupplyOption(rune, inventory[rune] ?: 0, s.second, label = GameStrings.spellName(context.withAppLocale(), s.first)) }
                    .sortedWith(SUPPLY_ORDER)),
            ui(SiegeSupplyKind.LOGS, loadout.logs, preview.logs,
                data.cauldronLogs.map { (k, p) -> SiegeSupplyOption(k, inventory[k] ?: 0, p, usable = (gameData.logs[k]?.levelRequired ?: 1) <= firemaking) }),
            ui(SiegeSupplyKind.SPIKES, loadout.spikes, preview.spikes,
                data.spikes.map { (k, p) -> SiegeSupplyOption(k, inventory[k] ?: 0, p) }),
            ui(SiegeSupplyKind.FOOD, loadout.food, preview.food,
                gameData.foodHealValues.filterKeys { (inventory[it] ?: 0) > 0 || it == loadout.food }
                    .map { (k, p) -> SiegeSupplyOption(k, inventory[k] ?: 0, p) }.sortedWith(SUPPLY_ORDER)),
            ui(SiegeSupplyKind.REPAIR, loadout.repair, preview.repair,
                data.repairs.keys.map { k -> SiegeSupplyOption(k, inventory[k] ?: 0, siegeRepo.repairPower(k, construction)) }.sortedWith(SUPPLY_ORDER)),
        )
    }

    private fun message(text: String) = _extra.update { it.copy(snackbarMessage = text) }
    fun snackbarConsumed() = _extra.update { it.copy(snackbarMessage = null) }
    fun resultConsumed() = _extra.update { it.copy(result = null) }
    private fun str(id: Int, vararg args: Any) = context.withAppLocale().getString(id, *args)

    fun setSupply(kind: SiegeSupplyKind, choice: String?) {
        viewModelScope.launch {
            siegeRepo.setLoadout { l ->
                when (kind) {
                    SiegeSupplyKind.ARROWS -> l.copy(arrows = choice)
                    SiegeSupplyKind.RUNES  -> l.copy(runes = choice)
                    SiegeSupplyKind.LOGS   -> l.copy(logs = choice)
                    SiegeSupplyKind.SPIKES -> l.copy(spikes = choice)
                    SiegeSupplyKind.FOOD   -> l.copy(food = choice)
                    SiegeSupplyKind.REPAIR -> l.copy(repair = choice)
                }
            }
        }
    }

    fun setGuardPet(petId: String?) { viewModelScope.launch { siegeRepo.setGuardPet(petId) } }

    fun setSiegesOn(on: Boolean) { viewModelScope.launch { siegeRepo.setSiegesOff(!on) } }

    fun meetNow() {
        viewModelScope.launch {
            when (siegeRepo.meetNow()) {
                SiegeStartResult.SUCCESS         -> Unit
                SiegeStartResult.ON_ISLE         -> message(str(R.string.siege_mainland_only))
                SiegeStartResult.ALREADY_RUNNING -> message(str(R.string.siege_already_running))
                SiegeStartResult.NO_WARBAND,
                SiegeStartResult.LOCKED          -> message(str(R.string.siege_no_warband))
            }
        }
    }

    /** The countdown ran out: let the schedule start or finish the siege even if its alarm was late. */
    fun refresh() { viewModelScope.launch { siegeRepo.tick() } }

    fun collect() {
        viewModelScope.launch {
            val r = saveSlotRepo.collectOrNull { siegeRepo.collect() } ?: return@launch
            _extra.update { it.copy(result = r) }
        }
    }

    fun upgrade(building: String) {
        viewModelScope.launch {
            val tier = uiState.value.defenseTiers[building] ?: 0
            val msg = when (townRepo.upgradeBuilding(building)) {
                UpgradeBuildingResult.Success               -> str(R.string.town_upgrade_success)
                UpgradeBuildingResult.InsufficientLevel     ->
                    str(R.string.town_upgrade_fail_level, gameData.townBuildings[building]?.tiers?.getOrNull(tier)?.constructionLevelRequired ?: 0)
                UpgradeBuildingResult.InsufficientCoins     -> str(R.string.town_upgrade_fail_coins)
                UpgradeBuildingResult.InsufficientMaterials -> str(R.string.town_upgrade_fail_mats)
                else                                        -> null
            }
            msg?.let(::message)
            // Building the Palisade starts the schedule: the first warband is sighted right away.
            siegeRepo.tick()
        }
    }
}

data class SiegeBattleUiState(
    val isLoading: Boolean = true,
    val sessionId: String? = null,
    val factionId: String? = null,
    val startedAt: Long = 0L,
    val endsAt: Long = 0L,
    val completed: Boolean = false,
    val replay: SiegeReplay? = null,
    val result: SiegeCollectResult? = null,
)

/** The live siege view: replays the running siege session in sync with the clock, or the last siege from the start. */
@HiltViewModel
class SiegeBattleViewModel @Inject constructor(
    sessionRepo: SessionRepository,
    playerRepo: PlayerRepository,
    private val siegeRepo: SiegeRepository,
    val gameData: GameDataRepository,
    private val json: Json,
    private val saveSlotRepo: SaveSlotRepository,
) : ViewModel() {

    private var cachedRewatch: Pair<SiegeSimulator.Setup, SiegeReplay>? = null

    /** Each owned pet's evolution stage, so the battle names an evolved guard pet by its current form. */
    val petStages: StateFlow<Map<String, Int>> = playerRepo.playerFlow.map { player ->
        val pets: List<OwnedPet> = player?.let { p -> try { json.decodeFromString<List<OwnedPet>>(p.pets) } catch (_: Exception) { null } }.orEmpty()
        pets.associate { it.id to PetBattle.stage(PetBattle.level(it.xp)) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** The last collected siege, rebuilt from its stored setup (null when there is none). */
    val rewatch: StateFlow<SiegeReplay?> = playerRepo.playerFlow.map { player ->
        val setup = player?.let { p -> try { json.decodeFromString<PlayerFlags>(p.flags) } catch (_: Exception) { null } }?.siegeLastReplay
            ?: return@map null
        cachedRewatch?.takeIf { it.first == setup }?.second
            ?: SiegeReplay(setup, SiegeSimulator.events(setup, gameData.siege, gameData.enemies)).also { cachedRewatch = setup to it }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val result = MutableStateFlow<SiegeCollectResult?>(null)
    private var cachedId: String? = null
    private var cachedReplay: SiegeReplay? = null

    val uiState: StateFlow<SiegeBattleUiState> = combine(
        sessionRepo.activeWorkerSessionFlow(SiegeRepository.SIEGE_SLOT),
        result,
    ) { session, r ->
        if (session == null) return@combine SiegeBattleUiState(isLoading = false, result = r)
        val replay = if (session.sessionId == cachedId) cachedReplay
            else buildReplay(session).also { cachedId = session.sessionId; cachedReplay = it }
        SiegeBattleUiState(
            isLoading = false,
            sessionId = session.sessionId,
            factionId = replay?.let { session.activityKey.split(':').getOrNull(1) },
            startedAt = session.startedAt,
            endsAt    = session.endsAt,
            completed = session.completed,
            replay    = replay,
            result    = r,
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SiegeBattleUiState())

    private fun buildReplay(session: SkillSession): SiegeReplay? = try {
        val frames: List<SessionFrame> = json.decodeFromString(session.frames)
        frames.firstOrNull()?.siegeSetup?.let { setup -> SiegeReplay(setup, SiegeSimulator.events(setup, gameData.siege, gameData.enemies)) }
    } catch (_: Exception) { null }

    fun refreshCompletion() { viewModelScope.launch { siegeRepo.tick() } }

    fun collect() { viewModelScope.launch { result.value = saveSlotRepo.collectOrNull { siegeRepo.collect() } } }

    fun resultConsumed() { result.value = null }
}

/** Evolution stage of the owned pet [id] (1 when it isn't owned). */
internal fun ownedPetStage(pets: List<OwnedPet>, id: String): Int =
    pets.firstOrNull { it.id == id }?.let { PetBattle.stage(PetBattle.level(it.xp)) } ?: 1
