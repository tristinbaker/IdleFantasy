package com.fantasyidler.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fantasyidler.R
import com.fantasyidler.data.json.ArenaCreature
import com.fantasyidler.data.json.ArenaTreat
import com.fantasyidler.data.json.ArenaUltimate
import com.fantasyidler.data.json.ArenaTrainer
import com.fantasyidler.data.json.PetData
import com.fantasyidler.data.json.ArenaZone
import com.fantasyidler.data.model.OwnedPet
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.data.model.SessionFrame
import com.fantasyidler.repository.SaveSlotRepository
import com.fantasyidler.repository.GameDataRepository
import com.fantasyidler.repository.PetArenaCollectResult
import com.fantasyidler.repository.PetArenaRepository
import com.fantasyidler.repository.PetBattleStart
import com.fantasyidler.repository.PetBattleStartResult
import com.fantasyidler.repository.PlayerRepository
import com.fantasyidler.repository.SessionRepository
import com.fantasyidler.simulator.PetBattle
import com.fantasyidler.simulator.XpTable
import com.fantasyidler.util.GameStrings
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

data class ArenaPetUi(
    val id: String,
    val emoji: String,
    val name: String,
    val level: Int,
    val stage: Int,
    val xp: Long,
    /** XP still needed for the next level; 0 at level 99. */
    val xpToNext: Long,
    /** 0..1 progress through the current level. */
    val levelProgress: Float,
    val type: String,
    val rarity: String,
    val attack: Int,
    val defense: Int,
    val hp: Int,
    val boostPercent: Int,
    val boostedSkill: String,
    val effectType: String,
    val onTeam: Boolean,
    /** HP share as of [hpAt]; the screen adds rest time on top (PetBattle.restedFraction). */
    val hpFraction: Double = 1.0,
    val hpAt: Long = 0L,
    /** Well Fed bonus (%) waiting for the next battle; 0 = none. */
    val wellFed: Int = 0,
    /** On the 8-pet Ultimate Challenge team. */
    val onChallenge: Boolean = false,
    /** Tiers gained from duplicate drops, out of [maxAscension] (0 when duplicates can't raise it). */
    val ascension: Int = 0,
    val maxAscension: Int = 0,
    /** The rarity it fights at once ascension (or a single source) is counted in. */
    val battleRarity: String = rarity,
    /** Only obtainable once, so it fights at legendary strength from the start. */
    val singleSource: Boolean = false,
)

data class ArenaUltimateUi(
    val ultimate: ArenaUltimate,
    val unlocked: Boolean,
    val wins: Int,
    val challengeTeam: List<String>,
)

data class ArenaZoneUi(val zone: ArenaZone, val unlocked: Boolean, val creatures: List<ArenaCreature> = emptyList())

/** The Home screen's view of the arena slot (see HomeViewModel.petArenaSession). */
data class PetArenaHomeUi(
    val sessionId: String,
    val zoneId: String?,
    val trainerId: String?,
    val ultimateId: String? = null,
    /** The zone's or trainer's emoji. */
    val emoji: String,
    val startedAt: Long,
    val endsAt: Long,
    val completed: Boolean,
    /** Wins banked by the end of each simulated minute. */
    val winsByMinute: List<Int>,
    val teamEmoji: List<String>,
    /** Fights waiting in the arena queue. */
    val queued: Int = 0,
    /** No fight is in the slot, only queued fights collected in the background waiting for Collect. */
    val banked: Boolean = false,
)

/** The headline of a collected arena session (badge, wins, or what went wrong). */
internal fun petArenaResultTitle(ctx: Context, r: PetArenaCollectResult): String = when {
    r.fights > 1             -> ctx.getString(R.string.pet_arena_result_queue, r.fights, r.wins)
    r.ultimate && r.wins > 0 -> ctx.getString(R.string.pet_arena_result_ultimate_won, GameStrings.arenaCreatureName(ctx, "aetherion"))
    r.ultimate               -> ctx.getString(R.string.pet_arena_result_ultimate_lost, GameStrings.arenaCreatureName(ctx, "aetherion"))
    r.trainerId != null && r.wins > 0 -> r.badgeEarned
        ?.let { ctx.getString(R.string.pet_arena_result_badge, GameStrings.arenaBadgeName(ctx, it)) }
        ?: ctx.getString(R.string.pet_arena_result_trainer_won, GameStrings.arenaTrainerName(ctx, r.trainerId))
    r.trainerId != null -> ctx.getString(R.string.pet_arena_result_trainer_lost, GameStrings.arenaTrainerName(ctx, r.trainerId))
    r.wiped             -> ctx.getString(R.string.pet_arena_result_wiped, r.wins)
    else                -> ctx.getString(R.string.pet_arena_result_wins, r.wins)
}

/** Why an arena start failed, or which treats auto-feed spent on one that went ahead; null when there's nothing to say. */
internal fun petArenaStartMessage(ctx: Context, start: PetBattleStart, ultimate: Boolean): String? = when (start.result) {
    PetBattleStartResult.SUCCESS -> start.fed.takeIf { it.isNotEmpty() }?.let { fed ->
        ctx.getString(R.string.pet_arena_auto_fed, fed.entries.joinToString(", ") { (key, qty) -> "${"%,d".format(qty)} ${GameStrings.itemName(ctx, key)}" })
    }
    PetBattleStartResult.NO_TEAM          -> ctx.getString(if (ultimate) R.string.pet_arena_ultimate_need_team else R.string.pet_arena_no_team)
    PetBattleStartResult.NEEDS_REST       -> ctx.getString(if (ultimate) R.string.pet_arena_ultimate_needs_rest else R.string.pet_arena_needs_rest)
    PetBattleStartResult.ALREADY_BATTLING -> ctx.getString(R.string.pet_arena_already_battling)
    PetBattleStartResult.MAINLAND_ONLY    -> ctx.getString(R.string.pet_arena_mainland_only)
    PetBattleStartResult.LOCKED,
    PetBattleStartResult.UNKNOWN          -> ctx.getString(R.string.pet_arena_locked_action)
}

data class ArenaTrainerUi(val trainer: ArenaTrainer, val unlocked: Boolean, val beaten: Boolean, val creatures: List<ArenaCreature> = emptyList())

data class ArenaActiveUi(
    val trainerId: String?,
    val zoneId: String?,
    val ultimateId: String? = null,
    val startedAt: Long,
    val endsAt: Long,
    val completed: Boolean,
    /** Wins banked by the end of each simulated minute, for the live counter. */
    val winsByMinute: List<Int>,
    val wiped: Boolean,
    /** No fight is in the slot, only queued fights collected in the background waiting for Collect. */
    val banked: Boolean = false,
) {
    val running: Boolean get() = !completed && !banked
}

/** A fight waiting in the arena queue; [count] fights in a row for a trainer run, each typically [fightMs] long. */
data class ArenaQueuedUi(val key: String, val emoji: String, val name: String, val count: Int = 1, val fightMs: Long? = null)

/** A pet treat: how many are owned, what it does, and the crop and Cooking level it is cooked from. */
data class ArenaTreatUi(val key: String, val owned: Int, val treat: ArenaTreat, val rawItem: String? = null, val cookingLevel: Int = 0)

data class PetArenaUiState(
    val isLoading: Boolean = true,
    val needsStarter: Boolean = false,
    val pets: List<ArenaPetUi> = emptyList(),
    val team: List<String> = emptyList(),
    val zones: List<ArenaZoneUi> = emptyList(),
    val trainers: List<ArenaTrainerUi> = emptyList(),
    val badgeCount: Int = 0,
    val active: ArenaActiveUi? = null,
    val treats: List<ArenaTreatUi> = emptyList(),
    val snackbarMessage: String? = null,
    /** A collected session waiting on its results dialog. */
    val result: PetArenaCollectResult? = null,
    val ultimate: ArenaUltimateUi? = null,
    val autoFeed: Boolean = false,
    /** Treats auto-feed leaves alone, and its eating order (combat food order keys). */
    val treatsExcluded: Set<String> = emptySet(),
    val treatOrder: String = "descending",
    val queue: List<ArenaQueuedUi> = emptyList(),
    val queueMax: Int = 0,
    /** The trainer run in progress, [ArenaQueuedUi.count] being the fights still to start. */
    val run: ArenaQueuedUi? = null,
    /** Estimated length of everything waiting to start (the run and the queue). */
    val queueMs: Long = 0L,
    val showEndTime: Boolean = true,
)


@HiltViewModel
class PetArenaViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playerRepo: PlayerRepository,
    private val sessionRepo: SessionRepository,
    private val arenaRepo: PetArenaRepository,
    private val gameData: GameDataRepository,
    private val json: Json,
    private val saveSlotRepo: SaveSlotRepository,
) : ViewModel() {

    private val _extra = MutableStateFlow(PetArenaUiState())

    val uiState: StateFlow<PetArenaUiState> = combine(
        playerRepo.playerFlow,
        sessionRepo.activeWorkerSessionFlow(PetArenaRepository.PET_ARENA_SLOT),
        _extra,
    ) { player, session, extra ->
        if (player == null) return@combine extra
        val flags: PlayerFlags = try { json.decodeFromString(player.flags) } catch (_: Exception) { PlayerFlags() }
        val owned: List<OwnedPet> = try { json.decodeFromString(player.pets) } catch (_: Exception) { emptyList() }
        val inventory: Map<String, Int> = try { json.decodeFromString(player.inventory) } catch (_: Exception) { emptyMap() }
        val ctx = context.withAppLocale()
        val team = flags.petTeam.filter { id -> owned.any { it.id == id } }
        val pets = owned.mapNotNull { pet ->
            val data = gameData.pets[pet.id] ?: return@mapNotNull null
            val level = PetBattle.level(pet.xp)
            val f = PetBattle.petFighter(data, pet.xp, ascension = pet.ascension)
            val floor = XpTable.xpForLevel(level)
            val next = if (level >= PetBattle.MAX_LEVEL) floor else XpTable.xpForLevel(level + 1)
            ArenaPetUi(
                id            = pet.id,
                emoji         = data.emoji,
                name          = GameStrings.petStageName(ctx, pet.id, PetBattle.stage(level)),
                level         = level,
                stage         = PetBattle.stage(level),
                xp            = pet.xp,
                xpToNext      = (next - pet.xp).coerceAtLeast(0L),
                levelProgress = if (next > floor) ((pet.xp - floor).toFloat() / (next - floor)).coerceIn(0f, 1f) else 1f,
                type          = data.battleType,
                rarity        = data.rarity,
                attack        = f.attack,
                defense       = f.defense,
                hp            = f.maxHp,
                boostPercent  = PetBattle.boostPercent(data.boostPercent, pet.xp),
                boostedSkill  = data.boostedSkill,
                effectType    = data.effectType,
                onTeam        = pet.id in team,
                hpFraction    = pet.hpFraction,
                hpAt          = pet.hpAt,
                wellFed       = pet.wellFed,
                onChallenge   = pet.id in flags.petChallengeTeam,
                ascension     = pet.ascension,
                maxAscension  = PetBattle.maxAscension(data),
                battleRarity  = PetBattle.battleRarity(data, pet.ascension),
                singleSource  = data.singleSource,
            )
        }.sortedWith(compareByDescending<ArenaPetUi> { it.onTeam }.thenByDescending { it.level }.thenBy { it.name })
        val arena = gameData.petArena
        val queue = flags.petArenaQueue.map { entry ->
            val key = PetArenaRepository.entryKey(entry)
            queuedUi(ctx, key).copy(count = PetArenaRepository.entryCount(entry), fightMs = fightMs(key, flags, owned))
        }
        val run = flags.petArenaRunKey?.takeIf { flags.petArenaRunLeft > 0 }?.let { key ->
            queuedUi(ctx, key).copy(count = flags.petArenaRunLeft, fightMs = fightMs(key, flags, owned))
        }
        val active = session?.let { s ->
            val frames: List<SessionFrame> = try { json.decodeFromString(s.frames) } catch (_: Exception) { emptyList() }
            var running = 0
            ArenaActiveUi(
                trainerId    = PetArenaRepository.trainerIdOf(s.activityKey),
                zoneId       = PetArenaRepository.zoneIdOf(s.activityKey),
                ultimateId   = PetArenaRepository.ultimateIdOf(s.activityKey),
                startedAt    = s.startedAt,
                endsAt       = s.endsAt,
                completed    = s.completed,
                winsByMinute = frames.map { running += it.kills; running },
                wiped        = frames.any { it.died },
            )
        } ?: flags.petArenaBanked?.let { b ->
            ArenaActiveUi(
                trainerId    = PetArenaRepository.trainerIdOf(b.lastKey),
                zoneId       = PetArenaRepository.zoneIdOf(b.lastKey),
                ultimateId   = PetArenaRepository.ultimateIdOf(b.lastKey),
                startedAt    = 0L,
                endsAt       = 0L,
                completed    = true,
                winsByMinute = listOf(b.wins),
                wiped        = b.wiped,
                banked       = true,
            )
        }
        extra.copy(
            isLoading    = false,
            needsStarter = owned.isNotEmpty() && flags.petArenaStarter == null,
            pets         = pets,
            team         = team,
            zones        = arena.zones.map { z ->
                ArenaZoneUi(z, PetArenaRepository.zoneUnlocked(z, flags.petBadges), z.creatures.mapNotNull { arena.creatures[it] })
            },
            trainers     = arena.trainers.mapIndexed { i, t ->
                ArenaTrainerUi(t, PetArenaRepository.trainerUnlocked(arena.trainers, i, flags.petBadges), t.id in flags.petBadges,
                    t.team.mapNotNull { arena.creatures[it] })
            },
            badgeCount   = arena.trainers.count { it.id in flags.petBadges },
            active       = active,
            treats       = arena.treats.map { (key, treat) ->
                val recipe = gameData.cookingRecipes.values.firstOrNull { it.cookedItem == key }
                ArenaTreatUi(key, inventory[key] ?: 0, treat, recipe?.rawItem, recipe?.levelRequired ?: 0)
            },
            ultimate     = arena.ultimate?.let { u ->
                ArenaUltimateUi(u, PetArenaRepository.ultimateUnlocked(arena.trainers, flags.petBadges), flags.petUltimateWins,
                    flags.petChallengeTeam.filter { id -> owned.any { it.id == id } })
            },
            autoFeed     = flags.petAutoFeed,
            treatsExcluded = flags.petTreatsExcluded,
            treatOrder   = flags.petTreatOrder,
            queue        = queue,
            queueMax     = playerRepo.maxQueueSize(flags),
            run          = run,
            queueMs      = (listOfNotNull(run) + queue).sumOf { (it.fightMs ?: 0L) * it.count },
            showEndTime  = flags.showSessionEndTime,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PetArenaUiState())

    init {
        viewModelScope.launch { arenaRepo.completeIfExpired(retryPausedQueue = true) }
    }

    private val fightMsCache = HashMap<String, Long?>()

    /** The estimate is seeded, so it only changes with the team; cached since the player flow emits often. */
    private fun fightMs(key: String, flags: PlayerFlags, owned: List<OwnedPet>): Long? {
        val xp = owned.associate { it.id to it.xp }
        val cacheKey = "$key|${flags.petTeam.map { "$it=${xp[it]}" }}|${flags.petChallengeTeam.map { "$it=${xp[it]}" }}"
        fightMsCache[cacheKey]?.let { return it }
        if (fightMsCache.size > 64) fightMsCache.clear()
        return arenaRepo.estimateFightMs(key, flags, owned).also { fightMsCache[cacheKey] = it }
    }

    private fun queuedUi(ctx: Context, key: String): ArenaQueuedUi {
        val arena = gameData.petArena
        PetArenaRepository.zoneIdOf(key)?.let { id ->
            return ArenaQueuedUi(key, arena.zones.firstOrNull { it.id == id }?.emoji ?: "🐾", GameStrings.arenaZoneName(ctx, id))
        }
        PetArenaRepository.trainerIdOf(key)?.let { id ->
            return ArenaQueuedUi(key, arena.trainers.firstOrNull { it.id == id }?.emoji ?: "🐾", GameStrings.arenaTrainerName(ctx, id))
        }
        val id = PetArenaRepository.ultimateIdOf(key) ?: key
        return ArenaQueuedUi(key, arena.ultimate?.emoji ?: "🐾", GameStrings.arenaCreatureName(ctx, id))
    }

    private fun message(text: String) = _extra.update { it.copy(snackbarMessage = text) }
    fun snackbarConsumed() = _extra.update { it.copy(snackbarMessage = null) }
    fun resultConsumed() = _extra.update { it.copy(result = null) }
    val petEmoji: Map<String, String> = gameData.pets.mapValues { it.value.emoji }
    val petData: Map<String, PetData> = gameData.pets
    private fun str(id: Int, vararg args: Any) = context.withAppLocale().getString(id, *args)

    fun chooseStarter(petId: String) {
        viewModelScope.launch { playerRepo.choosePetArenaStarter(petId) }
    }

    fun toggleTeam(petId: String) {
        val current = uiState.value.team
        val next = when {
            petId in current                    -> current - petId
            current.size >= PetBattle.MAX_TEAM -> { message(str(R.string.pet_arena_team_full, PetBattle.MAX_TEAM)); return }
            else                                -> current + petId
        }
        viewModelScope.launch { playerRepo.setPetTeam(next) }
    }

    /** Called when the countdown reaches zero, so the finished battle shows as collectable. */
    fun refreshCompletion() {
        viewModelScope.launch { arenaRepo.completeIfExpired() }
    }

    private fun start(activityKey: String, count: Int = 1) {
        viewModelScope.launch {
            val start = arenaRepo.start(activityKey, count = count)
            petArenaStartMessage(context.withAppLocale(), start, PetArenaRepository.ultimateIdOf(activityKey) != null)?.let(::message)
        }
    }

    fun startZone(zoneId: String) = start(PetArenaRepository.zoneKey(zoneId))

    fun toggleChallenge(petId: String) {
        val ult = uiState.value.ultimate ?: return
        val size = ult.ultimate.teamSize
        val current = ult.challengeTeam
        val next = when {
            petId in current     -> current - petId
            current.size >= size -> { message(str(R.string.pet_arena_challenge_full, size)); return }
            else                 -> current + petId
        }
        viewModelScope.launch { playerRepo.setPetChallengeTeam(next, size) }
    }

    fun startUltimate() {
        gameData.petArena.ultimate?.let { start(PetArenaRepository.ultimateKey(it.id)) }
    }

    fun startTrainer(trainerId: String, count: Int = 1) = start(PetArenaRepository.trainerKey(trainerId), count)

    /** The results dialog's Battle again: the same zone, trainer or Ultimate as [activityKey]. */
    fun battleAgain(activityKey: String) {
        resultConsumed()
        start(activityKey)
    }

    fun queue(activityKey: String, count: Int = 1) {
        viewModelScope.launch {
            if (!arenaRepo.enqueue(activityKey, count)) {
                val s = uiState.value
                message(str(R.string.pet_arena_queue_full, s.queue.size, s.queueMax))
            }
        }
    }

    fun removeQueued(index: Int) {
        viewModelScope.launch { arenaRepo.removeQueued(index) }
    }

    fun endRun() {
        viewModelScope.launch { arenaRepo.endRun() }
    }

    fun abandon() {
        viewModelScope.launch { arenaRepo.abandon() }
    }

    fun setAutoFeed(on: Boolean) {
        viewModelScope.launch { arenaRepo.setAutoFeed(on) }
    }

    fun setTreatUsed(treatKey: String, use: Boolean) {
        viewModelScope.launch { arenaRepo.setTreatUsed(treatKey, use) }
    }

    fun setTreatOrder(order: String) {
        viewModelScope.launch { arenaRepo.setTreatOrder(order) }
    }

    fun collect() {
        viewModelScope.launch {
            val result = saveSlotRepo.collectOrNull { arenaRepo.collect() } ?: return@launch
            _extra.update { it.copy(result = result) }
        }
    }

    /** Feeds [qty] treats; heals the pet and makes it Well Fed for its next battle. */
    fun feed(petId: String, treatKey: String, qty: Int) {
        val treat = gameData.petArena.treats[treatKey] ?: return
        viewModelScope.launch {
            if (!playerRepo.feedPetTreat(petId, treatKey, qty, treat)) return@launch
            val ctx = context.withAppLocale()
            val pet = uiState.value.pets.firstOrNull { it.id == petId }
            message(ctx.getString(R.string.pet_arena_fed, qty, GameStrings.itemName(ctx, treatKey), pet?.name ?: GameStrings.petName(ctx, petId)))
        }
    }
}
