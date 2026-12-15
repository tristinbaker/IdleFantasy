package com.fantasyidler.repository

import com.fantasyidler.data.json.ArenaTrainer
import com.fantasyidler.data.json.ArenaZone
import com.fantasyidler.data.model.OwnedPet
import com.fantasyidler.data.model.PetArenaBanked
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.data.model.SessionFrame
import com.fantasyidler.data.model.SkillSession
import com.fantasyidler.simulator.PetBattle
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/** [MAINLAND_ONLY]: new fights start from the mainland town; queued ones still run while on the isle. */
enum class PetBattleStartResult { SUCCESS, NO_TEAM, NEEDS_REST, LOCKED, ALREADY_BATTLING, UNKNOWN, MAINLAND_ONLY }

/** Where the arena stands after a fight ends: still fighting, stuck with fights waiting (usually resting), or done. */
enum class PetArenaQueueState { RUNNING, PAUSED, IDLE }

/** A start attempt and the treats auto-feed spent first (empty when it was off or nobody was hurt). */
data class PetBattleStart(val result: PetBattleStartResult, val fed: Map<String, Int> = emptyMap())

/** What one collected arena session paid out, for the result banner. */
data class PetArenaCollectResult(
    val wins: Int,
    val wiped: Boolean,
    val trainerId: String?,
    val badgeEarned: String?,
    val items: Map<String, Int>,
    val coins: Long,
    val levelChanges: List<PlayerRepository.PetLevelChange>,
    /** The Ultimate Challenge was fought (win or loss). */
    val ultimate: Boolean = false,
    /** A pet that dropped and joined the collection (the Aether Hatchling). */
    val petFound: String? = null,
    /** The team was knocked out in the wild, so half the hour's loot and coins were lost. */
    val lootHalved: Boolean = false,
    /** Each pet's HP share when the battle ended. */
    val hpEnd: Map<String, Double> = emptyMap(),
    /** The latest fight's activity key (zone:, trainer:, ultimate:), for Battle again. */
    val activityKey: String = "",
    /** Fights in this result; more than 1 when queued fights were collected along the way. */
    val fights: Int = 1,
    /** Every badge earned across [fights]. */
    val badges: List<String> = listOfNotNull(badgeEarned),
    val ultimateWon: Boolean = ultimate && wins > 0,
)

/** Adds one collected fight to the background-collected summary. */
internal fun PetArenaBanked?.addFight(r: PetArenaCollectResult): PetArenaBanked {
    val b = this ?: PetArenaBanked()
    val items = b.items.toMutableMap()
    for ((key, qty) in r.items) items[key] = (items[key] ?: 0) + qty
    val xpBefore = b.xpBefore.toMutableMap()
    for (c in r.levelChanges) xpBefore.putIfAbsent(c.petId, c.oldXp)
    return PetArenaBanked(
        fights      = b.fights + r.fights,
        wins        = b.wins + r.wins,
        wiped       = b.wiped || r.wiped,
        lootHalved  = b.lootHalved || r.lootHalved,
        items       = items,
        coins       = b.coins + r.coins,
        badges      = b.badges + r.badges,
        ultimateWon = b.ultimateWon || r.ultimateWon,
        petFound    = b.petFound ?: r.petFound,
        xpBefore    = xpBefore,
        xpAfter     = b.xpAfter + r.levelChanges.associate { it.petId to it.newXp },
        hpEnd       = b.hpEnd + r.hpEnd,
        lastKey     = r.activityKey,
    )
}

internal fun PetArenaBanked.toResult(): PetArenaCollectResult = PetArenaCollectResult(
    wins         = wins,
    wiped        = wiped,
    trainerId    = PetArenaRepository.trainerIdOf(lastKey),
    badgeEarned  = badges.lastOrNull(),
    items        = items,
    coins        = coins,
    levelChanges = xpAfter.map { (id, after) ->
        val before = xpBefore[id] ?: after
        PlayerRepository.PetLevelChange(id, PetBattle.level(before), PetBattle.level(after), before, after)
    },
    ultimate     = PetArenaRepository.ultimateIdOf(lastKey) != null,
    petFound     = petFound,
    lootHalved   = lootHalved,
    hpEnd        = hpEnd,
    activityKey  = lastKey,
    fights       = fights,
    badges       = badges,
    ultimateWon  = ultimateWon,
)

/**
 * Pet Arena (2.1.0). Arena battles run in their own session slot ([PET_ARENA_SLOT]) beside the
 * player's own session, reusing the worker-slot plumbing for timers, offline completion and save
 * exports. Wild zones fill an hour with back-to-back battles; a trainer is a single fight whose
 * first win awards that trainer's badge. Everything paid out is earned by the player's own pets,
 * so it counts for ironmen.
 */
@Singleton
class PetArenaRepository @Inject constructor(
    private val playerRepo: PlayerRepository,
    private val sessionRepo: SessionRepository,
    private val gameData: GameDataRepository,
    private val json: Json,
) {
    companion object {
        /** Session slot for arena battles; town workers use 1 and 2, the player 0. */
        const val PET_ARENA_SLOT = 3
        const val SKILL_NAME = "pet_arena"
        /** Title for holding every badge (see TitleRepository). */
        const val CHAMPION_TITLE = "arena_champion"
        /** Title for beating the Ultimate Challenge. */
        const val ULTIMATE_TITLE = "first_beast_slayer"
        private const val ULTIMATE_PREFIX = "ultimate:"

        fun ultimateKey(id: String) = "$ULTIMATE_PREFIX$id"
        fun ultimateIdOf(activityKey: String): String? = activityKey.removePrefix(ULTIMATE_PREFIX).takeIf { activityKey.startsWith(ULTIMATE_PREFIX) }
        /** The Ultimate Challenge opens once every trainer's badge is held. */
        fun ultimateUnlocked(trainers: List<ArenaTrainer>, badges: Set<String>): Boolean = trainers.isNotEmpty() && trainers.all { it.id in badges }
        private const val ZONE_PREFIX = "zone:"
        private const val TRAINER_PREFIX = "trainer:"
        private const val MINUTE_MS = 60_000L
        private const val ESTIMATE_RUNS = 5
        /** Most fights one catch-up runs through, however long the app was away. */
        private const val MAX_CATCH_UP = 500

        /** Ladder rule: a trainer can be challenged once every trainer before it is beaten. */
        fun trainerUnlocked(trainers: List<ArenaTrainer>, index: Int, badges: Set<String>): Boolean =
            index in trainers.indices && trainers.take(index).all { it.id in badges }

        fun zoneUnlocked(zone: ArenaZone, badges: Set<String>): Boolean = badges.size >= zone.badgesRequired

        /** A wild wipe's penalty: half of every item stack (rounded down) and half the coins. */
        fun halveLoot(items: Map<String, Int>, coins: Long): Pair<Map<String, Int>, Long> =
            items.mapValues { it.value / 2 }.filterValues { it > 0 } to coins / 2

        fun zoneKey(id: String) = "$ZONE_PREFIX$id"
        fun trainerKey(id: String) = "$TRAINER_PREFIX$id"
        fun trainerIdOf(activityKey: String): String? = activityKey.removePrefix(TRAINER_PREFIX).takeIf { activityKey.startsWith(TRAINER_PREFIX) }
        fun zoneIdOf(activityKey: String): String? = activityKey.removePrefix(ZONE_PREFIX).takeIf { activityKey.startsWith(ZONE_PREFIX) }

        private const val RUN_SEP = '#'
        /** Queue entry for [count] fights of [activityKey] in a row; a plain key is a single fight. */
        fun runEntry(activityKey: String, count: Int) = if (count > 1) "$activityKey$RUN_SEP$count" else activityKey
        fun entryKey(entry: String) = entry.substringBefore(RUN_SEP)
        fun entryCount(entry: String) = entry.substringAfter(RUN_SEP, "").toIntOrNull()?.coerceAtLeast(1) ?: 1
        /** Fights waiting to start: every queued entry's count plus what's left of the run in progress. */
        fun queuedFights(flags: PlayerFlags) =
            flags.petArenaQueue.sumOf { entryCount(it) } + if (flags.petArenaRunKey != null) flags.petArenaRunLeft else 0
    }

    val arena get() = gameData.petArena

    /** Serialises start, collect and the queue hand-off so a double tap can neither start two battles nor pay one twice. */
    private val mutex = Mutex()

    suspend fun activeSession(): SkillSession? = sessionRepo.getActiveWorkerSession(PET_ARENA_SLOT)

    suspend fun queueState(): PetArenaQueueState = when {
        activeSession()?.completed == false        -> PetArenaQueueState.RUNNING
        queuedFights(playerRepo.getFlags()) > 0    -> PetArenaQueueState.PAUSED
        else                                       -> PetArenaQueueState.IDLE
    }

    /** A team member ready to fight: its stats (Well Fed folded in), HP going in, and HP share now. */
    private data class Entrant(val fighter: PetBattle.Fighter, val hp: Int, val fraction: Double)

    /** The team's pets that can fight right now: owned, and not knocked out (0 HP pets sit out until healed). */
    private fun entrants(teamIds: List<String>, pets: List<OwnedPet>, now: Long, wellFed: Boolean = true): List<Entrant>? {
        val owned = pets.associateBy { it.id }
        val team = teamIds.mapNotNull { id ->
            val pet = owned[id] ?: return@mapNotNull null
            val data = gameData.pets[id] ?: return@mapNotNull null
            val fraction = PetBattle.restedFraction(pet.hpFraction, pet.hpAt, now)
            val fighter = PetBattle.petFighter(data, pet.xp, if (wellFed) pet.wellFed else 0, pet.ascension)
            Entrant(fighter, (fraction * fighter.maxHp).toInt(), fraction)
        }
        return if (team.isEmpty()) null else team.filter { it.hp > 0 }
    }

    /** With auto-feed on, heals the team about to fight (the player's treats, in their order); returns the treats eaten. */
    private suspend fun autoFeed(ultimate: Boolean, now: Long): Map<String, Int> {
        val flags = playerRepo.getFlags()
        if (!flags.petAutoFeed) return emptyMap()
        val team = if (ultimate) flags.petChallengeTeam else flags.petTeam
        // An incomplete challenge team can't start, so don't spend treats on it.
        if (ultimate && team.size < (arena.ultimate?.teamSize ?: PetBattle.MAX_TEAM)) return emptyMap()
        return playerRepo.autoFeedPets(team, arena.treats, now)
    }

    private suspend fun begin(
        activityKey: String,
        seed: Long,
        ultimate: Boolean = false,
        /** When the fight starts: now, or when the one before ended during a catch-up. */
        startAt: Long = System.currentTimeMillis(),
        simulate: (List<PetBattle.Fighter>, Random, List<Int>, (PetBattle.Event) -> Unit) -> List<SessionFrame>,
    ): PetBattleStart {
        if (activeSession() != null) return PetBattleStart(PetBattleStartResult.ALREADY_BATTLING)
        val now = startAt
        val fed = autoFeed(ultimate, now)
        val player = playerRepo.getOrCreatePlayer()
        val flags: PlayerFlags = json.decodeFromString(player.flags)
        val pets: List<OwnedPet> = json.decodeFromString(player.pets)
        val ready: List<Entrant>
        if (ultimate) {
            // All 8 must be there and standing; Aetherion's aura cancels Well Fed, so it waits for the next battle.
            val size = arena.ultimate?.teamSize ?: PetBattle.MAX_TEAM
            val all = entrants(flags.petChallengeTeam, pets, now, wellFed = false) ?: return PetBattleStart(PetBattleStartResult.NO_TEAM, fed)
            if (flags.petChallengeTeam.size < size || flags.petChallengeTeam.any { id -> pets.none { it.id == id } }) return PetBattleStart(PetBattleStartResult.NO_TEAM, fed)
            if (all.size < size) return PetBattleStart(PetBattleStartResult.NEEDS_REST, fed)
            ready = all
        } else {
            ready = entrants(flags.petTeam, pets, now) ?: return PetBattleStart(PetBattleStartResult.NO_TEAM, fed)
            if (ready.isEmpty()) return PetBattleStart(PetBattleStartResult.NEEDS_REST, fed)
        }
        val team = ready.map { it.fighter }
        val startHp = ready.map { it.hp }
        // Frame 0 keeps the seed, starting team and starting HP so the battle screen can replay the fight.
        var endTick: Int? = null
        val frames = simulate(team, Random(seed), startHp) { e -> if (e is PetBattle.BattleEnd) endTick = e.tick }
            .let { f -> listOf(f[0].copy(petSeed = seed, petTeamStart = team, petStartHp = startHp)) + f.drop(1) }
        // The Well Fed bonus is spent (not in the Ultimate), and each pet's HP baseline is fixed for the battle.
        playerRepo.beginPetBattle(ready.associate { it.fighter.id to it.fraction }, now, spendWellFed = !ultimate)
        sessionRepo.startWorkerSession(
            workerSlot           = PET_ARENA_SLOT,
            skillName            = SKILL_NAME,
            activityKey          = activityKey,
            frames               = json.encodeToString(ListSerializer(SessionFrame.serializer()), frames),
            durationMs           = fightMs(frames.size, endTick),
            skillDisplayName     = "Pet Arena",
            efficiencyMultiplier = 1.0f,
            startedAt            = startAt,
        )
        return PetBattleStart(PetBattleStartResult.SUCCESS, fed)
    }

    /**
     * Starts the fight behind [activityKey] (a zone, trainer or Ultimate key). A [count] above 1
     * makes it a run: the next fights start on their own until the count is used up or one is lost.
     */
    suspend fun start(activityKey: String, seed: Long = Random.nextLong(), count: Int = 1): PetBattleStart = mutex.withLock {
        if (playerRepo.getFlags().onElderIsle) return@withLock PetBattleStart(PetBattleStartResult.MAINLAND_ONLY)
        val start = startUnlocked(activityKey, seed)
        if (start.result == PetBattleStartResult.SUCCESS && count > 1) setRun(activityKey, count - 1)
        start
    }

    suspend fun startZone(zoneId: String, seed: Long = Random.nextLong()): PetBattleStartResult = start(zoneKey(zoneId), seed).result

    suspend fun startTrainer(trainerId: String, seed: Long = Random.nextLong(), count: Int = 1): PetBattleStartResult =
        start(trainerKey(trainerId), seed, count).result

    suspend fun startUltimate(seed: Long = Random.nextLong()): PetBattleStartResult =
        arena.ultimate?.let { start(ultimateKey(it.id), seed).result } ?: PetBattleStartResult.UNKNOWN

    private suspend fun startUnlocked(activityKey: String, seed: Long, startAt: Long = System.currentTimeMillis()): PetBattleStart {
        val badges = playerRepo.getFlags().petBadges
        zoneIdOf(activityKey)?.let { id ->
            val zone = arena.zones.firstOrNull { it.id == id } ?: return PetBattleStart(PetBattleStartResult.UNKNOWN)
            if (!zoneUnlocked(zone, badges)) return PetBattleStart(PetBattleStartResult.LOCKED)
            return begin(activityKey, seed, startAt = startAt) { team, rnd, hp, ev -> PetBattle.simulateZone(team, zone, arena.creatures, rnd, hp, ev) }
        }
        trainerIdOf(activityKey)?.let { id ->
            val index = arena.trainers.indexOfFirst { it.id == id }
            if (index < 0) return PetBattleStart(PetBattleStartResult.UNKNOWN)
            if (!trainerUnlocked(arena.trainers, index, badges)) return PetBattleStart(PetBattleStartResult.LOCKED)
            val trainer = arena.trainers[index]
            return begin(activityKey, seed, startAt = startAt) { team, rnd, hp, ev -> PetBattle.simulateTrainer(team, trainer, arena.creatures, rnd, hp, ev) }
        }
        ultimateIdOf(activityKey)?.let { id ->
            val u = arena.ultimate?.takeIf { it.id == id } ?: return PetBattleStart(PetBattleStartResult.UNKNOWN)
            if (!ultimateUnlocked(arena.trainers, badges)) return PetBattleStart(PetBattleStartResult.LOCKED)
            return begin(activityKey, seed, ultimate = true, startAt = startAt) { team, rnd, hp, ev -> PetBattle.simulateUltimate(team, u, rnd, hp, ev) }
        }
        return PetBattleStart(PetBattleStartResult.UNKNOWN)
    }

    suspend fun setAutoFeed(on: Boolean) = playerRepo.updateFlagsAtomically { it.copy(petAutoFeed = on) }

    /** Lets auto-feed use [treatKey] again ([use]) or leaves it alone. */
    suspend fun setTreatUsed(treatKey: String, use: Boolean) = playerRepo.updateFlagsAtomically {
        it.copy(petTreatsExcluded = if (use) it.petTreatsExcluded - treatKey else it.petTreatsExcluded + treatKey)
    }

    suspend fun setTreatOrder(order: String) = playerRepo.updateFlagsAtomically { it.copy(petTreatOrder = order) }

    /** Adds [count] fights of [activityKey] to the end of the arena queue as one entry; false when the queue is full. */
    suspend fun enqueue(activityKey: String, count: Int = 1): Boolean {
        var added = false
        playerRepo.updateFlagsAtomically { f ->
            if (f.onElderIsle || f.petArenaQueue.size >= playerRepo.maxQueueSize(f)) f
            else { added = true; f.copy(petArenaQueue = f.petArenaQueue + runEntry(activityKey, count)) }
        }
        return added
    }

    private suspend fun setRun(activityKey: String?, left: Int) = playerRepo.updateFlagsAtomically { f ->
        if (activityKey == null || left <= 0) f.copy(petArenaRunKey = null, petArenaRunLeft = 0)
        else f.copy(petArenaRunKey = activityKey, petArenaRunLeft = left)
    }

    /** Stops the run in progress; the fight already running still finishes. */
    suspend fun endRun() = mutex.withLock { setRun(null, 0) }

    /**
     * Abandons the running fight: nothing is paid out and pets keep the HP they went in with, since
     * damage only lands on collect. Ends the trainer run and starts the next queued fight, like
     * abandoning any other session. True when a running fight was abandoned.
     */
    suspend fun abandon(): Boolean = mutex.withLock {
        val session = activeSession()?.takeIf { !it.completed } ?: return@withLock false
        sessionRepo.abandonSession(session.sessionId)
        setRun(null, 0)
        startNextQueued()
        true
    }

    /** A lost fight ends the run it belongs to, the same as a boss repeat. */
    private suspend fun endRunOnLoss(fight: PetArenaCollectResult) {
        val f = playerRepo.getFlags()
        if (f.petArenaRunKey != null && f.petArenaRunKey == fight.activityKey && fight.wins == 0) setRun(null, 0)
    }

    suspend fun removeQueued(index: Int) = playerRepo.updateFlagsAtomically { f ->
        if (index in f.petArenaQueue.indices) f.copy(petArenaQueue = f.petArenaQueue.filterIndexed { i, _ -> i != index }) else f
    }

    /**
     * Queue hand-off: once the running fight has finished, collects it in the background (banked
     * for the next results dialog, since HP and XP only land on collect) and starts the next queued
     * fight from the moment that one ended. Repeats through any time the app missed (another
     * character was active, the phone was off, an alarm came late) until a fight is still running,
     * as if every alarm had fired on time. With [retryPaused], a queue that stopped because the
     * team couldn't fight tries again. True when a fight started.
     */
    suspend fun advanceQueue(retryPaused: Boolean = false): Boolean = mutex.withLock {
        var started = false
        var retry = retryPaused
        repeat(MAX_CATCH_UP) {
            val now = System.currentTimeMillis()
            val session = activeSession()
            if (session != null && !session.completed) {
                if (session.endsAt > now || !sessionRepo.hasTrustedClock(session)) return@withLock started
                sessionRepo.markCompleted(session.sessionId)
            }
            if (session == null && !retry) return@withLock started
            if (queuedFights(playerRepo.getFlags()) == 0) return@withLock started
            val startAt = if (session != null) minOf(session.endsAt, now) else now
            if (session != null) {
                val fight = collectFinished() ?: return@withLock started
                endRunOnLoss(fight)
                playerRepo.updateFlagsAtomically { it.copy(petArenaBanked = it.petArenaBanked.addFight(fight)) }
            }
            if (!startNextQueued(startAt)) return@withLock started
            started = true
            retry = false
        }
        started
    }

    /**
     * Starts the next fight: the run in progress first, then the first queued entry. A fight the
     * team can't take yet stays first in line (paused).
     */
    private suspend fun startNextQueued(startAt: Long = System.currentTimeMillis()): Boolean {
        val flags = playerRepo.getFlags()
        val runKey = flags.petArenaRunKey
        if (runKey != null && flags.petArenaRunLeft > 0) {
            when (startUnlocked(runKey, Random.nextLong(), startAt).result) {
                PetBattleStartResult.SUCCESS -> { setRun(runKey, flags.petArenaRunLeft - 1); return true }
                PetBattleStartResult.LOCKED, PetBattleStartResult.UNKNOWN -> setRun(null, 0)
                else -> return false
            }
        }
        while (true) {
            val entry = playerRepo.getFlags().petArenaQueue.firstOrNull() ?: return false
            val key = entryKey(entry)
            when (startUnlocked(key, Random.nextLong(), startAt).result) {
                PetBattleStartResult.SUCCESS -> {
                    dropQueued(entry)
                    setRun(key, entryCount(entry) - 1)
                    return true
                }
                PetBattleStartResult.LOCKED, PetBattleStartResult.UNKNOWN -> dropQueued(entry)
                else -> return false
            }
        }
    }

    private suspend fun dropQueued(entry: String) = playerRepo.updateFlagsAtomically { f ->
        if (f.petArenaQueue.firstOrNull() == entry) f.copy(petArenaQueue = f.petArenaQueue.drop(1)) else f
    }

    /** Marks a finished arena session complete if its alarm was missed (reboot, battery saver), then hands off to the queue. */
    suspend fun completeIfExpired(retryPausedQueue: Boolean = false) {
        markIfExpired()
        advanceQueue(retryPausedQueue)
    }

    private suspend fun markIfExpired() {
        val session = activeSession() ?: return
        if (!session.completed && System.currentTimeMillis() >= session.endsAt && sessionRepo.hasTrustedClock(session)) {
            sessionRepo.markCompleted(session.sessionId)
        }
    }

    /**
     * Pays out a finished arena session and clears the slot, folding in any queued fights already
     * collected in the background; a paused queue then gets another try. Null when nothing is ready.
     */
    suspend fun collect(): PetArenaCollectResult? = mutex.withLock {
        markIfExpired()
        val fight = collectFinished()
        if (fight != null) endRunOnLoss(fight)
        val banked = playerRepo.getFlags().petArenaBanked
        if (fight == null && banked == null) return@withLock null
        if (banked != null) playerRepo.updateFlagsAtomically { it.copy(petArenaBanked = null) }
        startNextQueued()
        when {
            banked == null -> fight
            fight == null  -> banked.toResult()
            else           -> banked.addFight(fight).toResult()
        }
    }

    /**
     * Typical length of one fight behind [activityKey]: the median of a few seeded runs with the
     * team at full HP. A real fight is simulated when it starts, from the HP the last one left, so
     * this is only an estimate. Null when there's no team or no such fight.
     */
    fun estimateFightMs(activityKey: String, flags: PlayerFlags, pets: List<OwnedPet>): Long? {
        val ultimate = ultimateIdOf(activityKey)?.let { id -> arena.ultimate?.takeIf { it.id == id } }
        val zone = zoneIdOf(activityKey)?.let { id -> arena.zones.firstOrNull { it.id == id } }
        val trainer = trainerIdOf(activityKey)?.let { id -> arena.trainers.firstOrNull { it.id == id } }
        if (ultimate == null && zone == null && trainer == null) return null
        val owned = pets.associateBy { it.id }
        val team = (if (ultimate != null) flags.petChallengeTeam else flags.petTeam).mapNotNull { id ->
            val pet = owned[id] ?: return@mapNotNull null
            gameData.pets[id]?.let { PetBattle.petFighter(it, pet.xp, ascension = pet.ascension) }
        }
        if (team.isEmpty()) return null
        return (1..ESTIMATE_RUNS).map { seed ->
            val rnd = Random(seed)
            var endTick: Int? = null
            val onEvent: (PetBattle.Event) -> Unit = { e -> if (e is PetBattle.BattleEnd) endTick = e.tick }
            val frames = when {
                ultimate != null -> PetBattle.simulateUltimate(team, ultimate, rnd, onEvent = onEvent)
                zone != null     -> PetBattle.simulateZone(team, zone, arena.creatures, rnd, onEvent = onEvent)
                else             -> PetBattle.simulateTrainer(team, trainer!!, arena.creatures, rnd, onEvent = onEvent)
            }
            fightMs(frames.size, endTick)
        }.sorted()[ESTIMATE_RUNS / 2]
    }

    /**
     * Frames are whole minutes, but a fight that ends early stops at the tick it ended so the
     * timer doesn't run past the result. A fight that goes the full hour keeps its minutes.
     */
    private fun fightMs(frameCount: Int, endTick: Int?): Long =
        if (endTick != null && frameCount < PetBattle.FRAMES_PER_SESSION) (endTick + 1L) * MINUTE_MS / PetBattle.TICKS_PER_FRAME
        else frameCount.coerceAtLeast(1) * MINUTE_MS

    /** Pays out the finished fight in the arena slot and clears it; null when none has finished. */
    private suspend fun collectFinished(): PetArenaCollectResult? {
        val session = activeSession()?.takeIf { it.completed } ?: return null
        val frames: List<SessionFrame> = try { json.decodeFromString(session.frames) } catch (_: Exception) { emptyList() }
        val petXp = mutableMapOf<String, Long>()
        val items = mutableMapOf<String, Int>()
        for (f in frames) {
            for ((id, xp) in f.petXp) petXp[id] = (petXp[id] ?: 0L) + xp
            for ((k, q) in f.items) items[k] = (items[k] ?: 0) + q
        }
        val wins = frames.sumOf { it.kills }
        var coins = (items.remove("coins") ?: 0).toLong()
        // A wild wipe costs half of everything the hour dropped (XP is kept).
        val lootHalved = zoneIdOf(session.activityKey) != null && frames.any { it.died }
        if (lootHalved) {
            val (kept, keptCoins) = halveLoot(items, coins)
            items.clear()
            items.putAll(kept)
            coins = keptCoins
        }

        val trainerId = trainerIdOf(session.activityKey)
        val trainer = trainerId?.let { id -> arena.trainers.firstOrNull { it.id == id } }
        val badges = playerRepo.getFlags().petBadges
        val badge = trainer?.id?.takeIf { wins > 0 && it !in badges }
        if (badge != null) {
            coins += trainer.rewardCoins
            for ((k, q) in trainer.rewardItems) items[k] = (items[k] ?: 0) + q
        }
        // Wounds carry out of the arena: each pet's HP share at the end, resting from when the battle ended.
        val fighters = frames.firstOrNull()?.petTeamStart.orEmpty().associateBy { it.id }
        val hpEnd = frames.lastOrNull()?.petHpEnd.orEmpty().mapNotNull { (id, hp) ->
            fighters[id]?.let { f -> id to (hp.toDouble() / f.maxHp.coerceAtLeast(1)).coerceIn(0.0, 1.0) }
        }.toMap()
        // A pet drop joins the collection instead of the inventory.
        val ultimate = ultimateIdOf(session.activityKey) != null
        val petFound = items.keys.firstOrNull { it in gameData.pets }
        if (petFound != null) items.remove(petFound)
        val changes = playerRepo.applyPetArenaResults(
            petXp, items, coins, wins.toLong(), badge, hpEnd, minOf(session.endsAt, System.currentTimeMillis()),
            ultimateWin = ultimate && wins > 0,
            newPet = petFound?.let { id -> id to (gameData.pets[id]?.boostPercent ?: 0) },
        )
        sessionRepo.deleteSession(session.sessionId)
        return PetArenaCollectResult(
            wins = wins, wiped = frames.any { it.died }, trainerId = trainerId, badgeEarned = badge,
            items = items, coins = coins, levelChanges = changes, lootHalved = lootHalved, hpEnd = hpEnd,
            ultimate = ultimate, petFound = petFound, activityKey = session.activityKey,
        )
    }
}
