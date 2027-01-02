package com.fantasyidler.repository

import com.fantasyidler.data.json.SiegeData
import com.fantasyidler.data.model.OwnedPet
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.data.model.SessionFrame
import com.fantasyidler.data.model.SiegeLoadout
import com.fantasyidler.data.model.SiegeRecord
import com.fantasyidler.data.model.SiegeWarband
import com.fantasyidler.data.model.SkillSession
import com.fantasyidler.data.model.Skills
import com.fantasyidler.simulator.ArrowStats
import com.fantasyidler.simulator.PetBattle
import com.fantasyidler.simulator.SiegeSimulator
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random

/** What one tick of the siege schedule did, for the alarm's notification. */
data class SiegeTick(val sighted: SiegeWarband? = null, val started: SiegeWarband? = null)

enum class SiegeStartResult { SUCCESS, NO_WARBAND, ALREADY_RUNNING, ON_ISLE, LOCKED }

/** What one collected siege paid out, for the results dialog. */
data class SiegeCollectResult(
    val factionId: String,
    val threat: Int,
    val outcome: SiegeSimulator.Outcome,
    /** Loot from the kills (halved after a breach) and the coins among it. */
    val loot: Map<String, Int>,
    val coins: Long,
    val lootHalved: Boolean,
    val newThreat: Int,
    val petDrop: PlayerRepository.PetDrop? = null,
    /** Guardian pieces handed over (the whole set the first time, any lost ones after). */
    val guardianPieces: List<String> = emptyList(),
    /** This was the first Void Herald slain: the set has just been earned. */
    val guardianFirst: Boolean = false,
) {
    val held: Boolean get() = outcome.held
}

/**
 * Best available supply: highest power, ties to the stack owned most (issue #2325). The supply
 * pickers list options in the same (power, owned) order, so the pick is the last one shown.
 */
internal fun bestSiegeSupply(options: Map<String, Int>, inventory: Map<String, Int>, minOwned: Int = 1): String? =
    options.filterKeys { (inventory[it] ?: 0) >= minOwned }
        .maxWithOrNull(compareBy<Map.Entry<String, Int>> { it.value }.thenBy { inventory[it.key] ?: 0 })?.key

/**
 * Town Sieges (2.2.0). Once the Palisade stands, a warband is sighted each daily-reset day and
 * reaches the walls [SiegeData.arrivalHours] later (or whenever the player meets it early). The
 * siege then runs in its own session slot ([SIEGE_SLOT]) through the worker-slot plumbing the Pet
 * Arena uses, so timers, offline completion, alarms and save exports all work as they do there.
 * Only one warband exists at a time: until a siege is collected no new one is sighted, so time
 * away never piles them up. Nothing here trains a skill: the town spends the supplies the player
 * picked, and pays loot.
 */
@Singleton
class SiegeRepository @Inject constructor(
    private val playerRepo: PlayerRepository,
    private val sessionRepo: SessionRepository,
    private val gameData: GameDataRepository,
    private val mercRepo: MercenaryRepository,
    private val scheduler: SiegeAlarmScheduler,
    private val json: Json,
) {
    companion object {
        /** Session slot for sieges: the player 0, town workers 1 and 2, the Pet Arena 3. */
        const val SIEGE_SLOT = 4
        const val SKILL_NAME = "siege"
        const val WALLS = "siege_walls"
        const val BARRACKS = "siege_barracks"
        const val ARCHER_TOWER = "siege_archer_tower"
        const val OIL_CAULDRON = "siege_oil_cauldron"
        const val SPIKE_PIT = "siege_spike_pit"
        const val MAGE_TOWER = "siege_mage_tower"
        /** In unlock order, as the Defenses tab lists them. */
        val DEFENSES = listOf(WALLS, BARRACKS, ARCHER_TOWER, OIL_CAULDRON, SPIKE_PIT, MAGE_TOWER)
        const val HISTORY_SIZE = 10
        private const val HOUR_MS = 3_600_000L
        private const val MINUTE_MS = 60_000L

        /** Slaying this warlord (the Void Legion's) earns the Guardian armor set. */
        const val GUARDIAN_WARLORD = "void_herald"
        val GUARDIAN_SET = listOf("guardian_helm", "guardian_platebody", "guardian_platelegs", "guardian_boots", "guardian_shield")

        /** Highest threat held → title. */
        val TITLES = listOf(10 to "siege_watchman", 25 to "siege_warden", 50 to "siege_bulwark", 90 to "siege_lord_protector")

        /** Sieges begin once the Palisade (walls tier 1) is built. */
        fun unlocked(flags: PlayerFlags): Boolean = (flags.townBuildingTiers[WALLS] ?: 0) >= 1

        fun active(flags: PlayerFlags): Boolean = unlocked(flags) && !flags.siegesOff

        fun activityKey(warband: SiegeWarband) = "$SKILL_NAME:${warband.factionId}:${warband.threat}"

        /** Start of the daily-reset day containing [now]. */
        fun dayStart(now: Long, resetHour: Int): Long {
            val cal = Calendar.getInstance().apply {
                timeInMillis = now
                set(Calendar.HOUR_OF_DAY, resetHour.coerceIn(0, 23))
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (cal.timeInMillis > now) cal.add(Calendar.DAY_OF_YEAR, -1)
            return cal.timeInMillis
        }

        fun nextDayStart(now: Long, resetHour: Int): Long =
            Calendar.getInstance().apply { timeInMillis = dayStart(now, resetHour); add(Calendar.DAY_OF_YEAR, 1) }.timeInMillis

        /**
         * Threat gained for holding: a clean hold skips ahead so a strong town climbs past easy
         * warbands quickly, and the climb slows to 1 as holds get close. A breach always drops 1.
         */
        fun threatGain(outcome: SiegeSimulator.Outcome): Int = when {
            !outcome.held                               -> -1
            outcome.wallLeft * 4 >= outcome.wallMax * 3 -> 3
            outcome.wallLeft * 5 >= outcome.wallMax * 2 -> 2
            else                                        -> 1
        }

        /**
         * Threat after a siege at [threat]: a hold climbs by [threatGain] but stops at the next
         * warlord level, so a strong town can't hop past one and never meet its warlord.
         */
        fun nextThreat(threat: Int, outcome: SiegeSimulator.Outcome): Int {
            val gain = threatGain(outcome)
            if (gain < 0) return (threat + gain).coerceAtLeast(1)
            val nextWarlord = (threat / SiegeSimulator.WARLORD_EVERY + 1) * SiegeSimulator.WARLORD_EVERY
            return minOf(threat + gain, nextWarlord)
        }

        /** A breach keeps half of every stack (rounded down). */
        fun halveLoot(items: Map<String, Int>): Map<String, Int> = items.mapValues { it.value / 2 }.filterValues { it > 0 }
    }

    val data: SiegeData get() = gameData.siege

    /** Serialises the schedule, starts and collects, so a double tap or a racing alarm can't start or pay a siege twice. */
    private val mutex = Mutex()

    suspend fun activeSession(): SkillSession? = sessionRepo.getActiveWorkerSession(SIEGE_SLOT)

    /** How [session]'s siege ends (it is simulated up front), or null when it isn't a siege. */
    fun outcomeOf(session: SkillSession): SiegeSimulator.Outcome? =
        try { json.decodeFromString<List<SessionFrame>>(session.frames).lastOrNull()?.siegeOutcome } catch (_: Exception) { null }

    // ------------------------------------------------------------------ the schedule

    /**
     * Brings the schedule up to [now]: finishes a siege whose time is up, pauses or resumes the
     * clock around Elder Isle, starts a warband that reached the walls (backdated to when it got
     * there), and sights the day's warband. Re-arms the one alarm that drives all of this.
     */
    suspend fun tick(now: Long = System.currentTimeMillis()): SiegeTick = mutex.withLock { tickUnlocked(now) }

    private suspend fun tickUnlocked(now: Long): SiegeTick {
        val flags = playerRepo.getFlags()
        if (!unlocked(flags)) { scheduler.cancel(); return SiegeTick() }
        activeSession()?.let { s ->
            if (!s.completed && now >= s.endsAt && sessionRepo.hasTrustedClock(s)) sessionRepo.markCompleted(s.sessionId)
            // The session's own alarm ends it; nothing new happens until it is collected.
            scheduler.cancel()
            return SiegeTick()
        }
        var warband = flags.siegeWarband
        if (warband != null) {
            if (flags.onElderIsle) {
                // The clock stops while the player is away from the town.
                if (warband.pausedAt == null) playerRepo.updateFlagsAtomically { f ->
                    f.copy(siegeWarband = f.siegeWarband?.copy(pausedAt = minOf(now, warband!!.arrivesAt)))
                }
                scheduler.cancel()
                return SiegeTick()
            }
            warband.pausedAt?.let { paused ->
                val resumed = warband!!.copy(arrivesAt = warband!!.arrivesAt + (now - paused).coerceAtLeast(0L), pausedAt = null)
                playerRepo.updateFlagsAtomically { it.copy(siegeWarband = resumed) }
                warband = resumed
            }
            val wb = warband!!
            if (now >= wb.arrivesAt) {
                if (startUnlocked(wb, wb.arrivesAt, now)) return SiegeTick(started = wb)
                return SiegeTick()
            }
            scheduler.schedule(wb.arrivesAt)
            return SiegeTick()
        }
        if (flags.siegesOff || flags.onElderIsle) { scheduler.cancel(); return SiegeTick() }
        val day = dayStart(now, flags.dailyResetHour)
        if (flags.siegeLastSightedDay >= day) {
            scheduler.schedule(nextDayStart(now, flags.dailyResetHour))
            return SiegeTick()
        }
        // The first warband ever is sighted the moment the Palisade stands; later ones at the
        // day's reset, or when the last siege was collected if that came after it.
        val sightedAt = if (flags.siegeLastSightedDay == 0L) now else maxOf(day, flags.siegeLastCollectedAt).coerceAtMost(now)
        val threat = flags.siegeThreat.coerceAtLeast(1)
        val sighted = SiegeWarband(
            factionId = SiegeSimulator.factionFor(data, threat).id,
            threat    = threat,
            warlord   = SiegeSimulator.hasWarlord(threat),
            sightedAt = sightedAt,
            arrivesAt = sightedAt + data.arrivalHours * HOUR_MS,
            seed      = Random.nextLong(),
        )
        playerRepo.updateFlagsAtomically { it.copy(siegeWarband = sighted, siegeLastSightedDay = day) }
        if (now >= sighted.arrivesAt) {
            // Away all day: the warband already reached the walls while the app was closed.
            startUnlocked(sighted, sighted.arrivesAt, now)
            return SiegeTick(sighted = sighted, started = sighted)
        }
        scheduler.schedule(sighted.arrivesAt)
        return SiegeTick(sighted = sighted)
    }

    /** Re-arms the schedule's alarm after a reboot, an update or a save-slot switch. */
    suspend fun rescheduleAlarm() { tick() }

    /** The player meets the warband at the walls now instead of waiting for it. */
    suspend fun meetNow(): SiegeStartResult = mutex.withLock {
        val flags = playerRepo.getFlags()
        if (!unlocked(flags)) return@withLock SiegeStartResult.LOCKED
        if (flags.onElderIsle) return@withLock SiegeStartResult.ON_ISLE
        if (activeSession() != null) return@withLock SiegeStartResult.ALREADY_RUNNING
        val wb = flags.siegeWarband ?: return@withLock SiegeStartResult.NO_WARBAND
        val now = System.currentTimeMillis()
        if (startUnlocked(wb.copy(pausedAt = null), now, now)) SiegeStartResult.SUCCESS else SiegeStartResult.NO_WARBAND
    }

    // ------------------------------------------------------------------ starting a siege

    /**
     * Resolves the town as it stands into a [SiegeSimulator.Setup], simulates the whole siege,
     * spends exactly the supplies it used, and starts its session from [startAt]. One player-mutex
     * hold covers reading the inventory and spending from it.
     */
    private suspend fun startUnlocked(warband: SiegeWarband, startAt: Long, now: Long): Boolean = playerRepo.withLock {
        if (sessionRepo.getActiveWorkerSession(SIEGE_SLOT) != null) return@withLock false
        val player = playerRepo.getOrCreatePlayer()
        val flags: PlayerFlags = json.decodeFromString(player.flags)
        val inventory: Map<String, Int> = json.decodeFromString(player.inventory)
        val levels: Map<String, Int> = json.decodeFromString(player.skillLevels)
        val pets: List<OwnedPet> = try { json.decodeFromString(player.pets) } catch (_: Exception) { emptyList() }
        val setup = buildSetup(warband, flags, inventory, levels, pets, startAt)
        val run = SiegeSimulator.simulate(setup, data, gameData.enemies)
        if (run.outcome.used.isNotEmpty()) playerRepo.consumeItemsUnlocked(run.outcome.used)
        val frames = run.frames.mapIndexed { i, f -> if (i == 0) f.copy(siegeSetup = setup) else f }
        sessionRepo.startWorkerSession(
            workerSlot           = SIEGE_SLOT,
            skillName            = SKILL_NAME,
            activityKey          = activityKey(warband),
            frames               = json.encodeToString(ListSerializer(SessionFrame.serializer()), frames),
            durationMs           = frames.size.coerceAtLeast(1) * MINUTE_MS,
            skillDisplayName     = "Town Siege",
            efficiencyMultiplier = 1.0f,
            playerMutexHeld      = true,
            startedAt            = startAt,
        ).also { s ->
            // Caught up after the fact: it may already be over.
            if (now >= s.endsAt && sessionRepo.hasTrustedClock(s)) sessionRepo.markCompleted(s.sessionId)
        }
        // Re-read: spending supplies and starting the session both wrote the player since [flags] was read.
        playerRepo.updateFlagsUnlocked(playerRepo.getFlagsUnlocked().copy(siegeWarband = warband.copy(pausedAt = null, arrivesAt = startAt)))
        scheduler.cancel()
        true
    }

    /** Strongest owned option of [options] (power by key) when [choice] is BEST; [choice] itself when owned; else none. */
    private fun pick(choice: String?, options: Map<String, Int>, inventory: Map<String, Int>, minOwned: Int = 1): String? = when (choice) {
        null -> null
        SiegeLoadout.BEST -> bestSiegeSupply(options, inventory, minOwned)
        else -> choice.takeIf { it in options && (inventory[it] ?: 0) >= minOwned }
    }

    /** The best spell each rune type pays for at [magicLevel]: rune key → (spell key, max hit, runes per cast). */
    fun spellsByRune(magicLevel: Int): Map<String, Triple<String, Int, Int>> =
        gameData.spells.values.filter { it.magicLevelRequired <= magicLevel }
            .groupBy { it.runeType }
            .mapValues { (_, spells) -> spells.maxBy { it.maxHit }.let { Triple(it.name, it.maxHit, it.runeCost) } }

    /** Logs the Oil Cauldron can burn at [firemakingLevel], with their burn damage. */
    fun burnableLogs(firemakingLevel: Int): Map<String, Int> =
        data.cauldronLogs.filterKeys { (gameData.logs[it]?.levelRequired ?: 1) <= firemakingLevel }

    /** Wall HP one repair item restores at [constructionLevel]: +1% per level. */
    fun repairPower(item: String, constructionLevel: Int): Int =
        ((data.repairs[item] ?: 0) * (1.0 + constructionLevel / 100.0)).roundToInt()

    fun tierOf(flags: PlayerFlags, building: String): Int = flags.townBuildingTiers[building] ?: 0

    fun buildSetup(
        warband: SiegeWarband,
        flags: PlayerFlags,
        inventory: Map<String, Int>,
        levels: Map<String, Int>,
        pets: List<OwnedPet>,
        now: Long,
    ): SiegeSimulator.Setup {
        val loadout = flags.siegeLoadout
        fun level(skill: String) = levels[skill] ?: 1
        val ranged = level(Skills.RANGED)
        val magic = level(Skills.MAGIC)
        val construction = level(Skills.CONSTRUCTION)
        val melee = (level(Skills.ATTACK) + level(Skills.STRENGTH) + level(Skills.DEFENSE)) / 3
        val wall = data.walls[(tierOf(flags, WALLS) - 1).coerceIn(0, data.walls.lastIndex)]
        val archer = data.archerTower.getOrNull(tierOf(flags, ARCHER_TOWER) - 1)
        val mage = data.mageTower.getOrNull(tierOf(flags, MAGE_TOWER) - 1)
        val cauldron = data.oilCauldron.getOrNull(tierOf(flags, OIL_CAULDRON) - 1)
        val pit = data.spikePit.getOrNull(tierOf(flags, SPIKE_PIT) - 1)
        val barracks = data.barracks[tierOf(flags, BARRACKS).coerceIn(0, data.barracks.lastIndex)]
        // Each defense stocks at most its tier's cap for one siege, so a huge stack is never burned at once.
        fun supply(key: String?, power: Int, cost: Int = 1, cap: Int = Int.MAX_VALUE) =
            key?.let { SiegeSimulator.Supply(it, power, minOf(inventory[it] ?: 0, cap), cost) }

        val arrows = archer?.let { pick(loadout.arrows, ArrowStats.STRENGTH_BONUS, inventory) }
            ?.let { supply(it, ArrowStats.STRENGTH_BONUS.getValue(it), cap = archer.supplyCap) }
        val spells = spellsByRune(magic)
        // Only runes with at least one cast's worth count, so Best available falls back to the next
        // best spell instead of picking a rune the player holds too few of to cast (issue #2278).
        val castable = spells.filter { (rune, s) -> (inventory[rune] ?: 0) >= s.third }
        val rune = mage?.let { pick(loadout.runes, castable.mapValues { it.value.second }, inventory, minOwned = 1) }
        val runes = rune?.let { r -> spells.getValue(r).let { (_, hit, cost) -> supply(r, hit, cost, cap = mage.supplyCap * cost) } }
        val logKey = cauldron?.let { c -> pick(loadout.logs, burnableLogs(level(Skills.FIREMAKING)), inventory, minOwned = c.logsPerPour) }
        val logs = logKey?.let { supply(it, data.cauldronLogs.getValue(it), cauldron.logsPerPour, cap = cauldron.supplyCap) }
        val food = pick(loadout.food, gameData.foodHealValues, inventory)
            ?.let { supply(it, gameData.foodHealValues.getValue(it) * data.foodHealMult, cap = barracks.foodCap) }
        // Traps and repairs are spent per wave, so a siege can never use more than this many.
        val waves = SiegeSimulator.waveCount(warband.threat)
        val spikes = pit?.let { pick(loadout.spikes, data.spikes, inventory) }
            ?.let { supply(it, data.spikes.getValue(it), cap = pit.traps * waves) }
        val repairKey = pick(loadout.repair, data.repairs, inventory)
        val repair = repairKey?.let { supply(it, repairPower(it, construction), cap = wall.repairsPerBreak * (waves - 1)) }

        return SiegeSimulator.Setup(
            seed            = warband.seed,
            factionId       = warband.factionId,
            threat          = warband.threat,
            warlord         = warband.warlord,
            wallHp          = wall.hp,
            repairsPerBreak = wall.repairsPerBreak,
            towerAttacks    = archer?.attacks ?: 0,
            towerAccuracy   = ranged + 8 + (archer?.accuracyBonus ?: 0),
            towerEffRanged  = ranged + 8,
            towerStrength   = archer?.strengthBonus ?: 0,
            mageAttacks     = mage?.attacks ?: 0,
            mageAccuracy    = magic + 8 + (mage?.accuracyBonus ?: 0),
            spell           = rune?.let { spells.getValue(it).first },
            burnMult        = cauldron?.damageMult ?: 1.0,
            pitTraps        = pit?.traps ?: 0,
            arrows          = arrows,
            runes           = runes,
            logs            = logs,
            food            = food,
            spikes          = spikes,
            repair          = repair,
            garrison        = garrison(flags, pets, barracks.slots, melee, now),
            mealsPerBreak   = data.mealsPerBreak,
        )
    }

    /** The defenders at the gate: hired mercenaries first, then the guard pet, then town guards fill the slots. */
    fun garrison(flags: PlayerFlags, pets: List<OwnedPet>, slots: Int, meleeLevel: Int, now: Long): List<SiegeSimulator.Defender> {
        val out = mutableListOf<SiegeSimulator.Defender>()
        for ((m, _) in mercRepo.activeContracts(flags, now)) {
            if (out.size >= slots) break
            out += SiegeSimulator.Defender(
                id = m.id, kind = "merc", style = m.combatStyle.takeIf { it == "ranged" || it == "magic" } ?: "melee",
                attack = m.attackLevel + m.attackBonus, maxHit = mercRepo.toCombatant(m).maxHit,
                defense = m.defenseLevel, maxHp = m.hp * 10,
            )
        }
        flags.siegeGuardPet?.let { id ->
            val owned = pets.firstOrNull { it.id == id } ?: return@let
            val pd = gameData.pets[id] ?: return@let
            if (out.size >= slots) return@let
            val f = PetBattle.petFighter(pd, owned.xp, ascension = owned.ascension)
            out += SiegeSimulator.Defender(
                id = id, kind = "pet", style = pd.battleType,
                attack = f.attack, maxHit = max(1, 1 + f.attack * 72 / 640), defense = f.defense, maxHp = f.maxHp * 4,
            )
        }
        val b = data.barracks[tierOf(flags, BARRACKS).coerceIn(0, data.barracks.lastIndex)]
        while (out.size < slots) out += SiegeSimulator.Defender(
            id = "guard", kind = "guard", style = "melee",
            attack = b.guardAttack + meleeLevel / 3, maxHit = b.guardMaxHit + meleeLevel / 15,
            defense = b.guardDefense + meleeLevel / 3, maxHp = b.guardHp + meleeLevel * 3,
        )
        return out
    }

    // ------------------------------------------------------------------ collecting

    /** Pays out a finished siege, moves the threat level and clears the slot; null when none has finished. */
    suspend fun collect(): SiegeCollectResult? = mutex.withLock {
        val session = activeSession() ?: return@withLock null
        val now = System.currentTimeMillis()
        if (!session.completed) {
            if (now < session.endsAt || !sessionRepo.hasTrustedClock(session)) return@withLock null
            sessionRepo.markCompleted(session.sessionId)
        }
        val frames: List<SessionFrame> = try { json.decodeFromString(session.frames) } catch (_: Exception) { emptyList() }
        val outcome = frames.lastOrNull()?.siegeOutcome
        val setup = frames.firstOrNull()?.siegeSetup
        if (outcome == null || setup == null) {
            sessionRepo.deleteSession(session.sessionId)
            playerRepo.updateFlagsAtomically { it.copy(siegeWarband = null, siegeLastCollectedAt = now) }
            return@withLock null
        }
        val kills = mutableMapOf<String, Int>()
        for (f in frames) for ((k, q) in f.items) kills[k] = (kills[k] ?: 0) + q
        val loot = if (outcome.held) kills else halveLoot(kills)
        val coins = (loot["coins"] ?: 0).toLong() + outcome.chestCoins
        val items = (loot - "coins").toMutableMap()
        for ((k, q) in outcome.chestItems) items[k] = (items[k] ?: 0) + q
        if (items.isNotEmpty()) playerRepo.addItems(items)
        if (coins > 0) playerRepo.addCoins(coins)
        val petDrop = outcome.petDrop?.let { id -> playerRepo.awardPet(id, gameData.pets[id]?.boostPercent ?: 0) }
        // The Void Herald's fall earns the Guardian set; later kills replace any piece the player lost or sold.
        val heraldSlain = outcome.warlordSlain && data.factions.firstOrNull { it.id == setup.factionId }?.warlord == GUARDIAN_WARLORD
        val guardianFirst = heraldSlain && !playerRepo.getFlags().siegeGuardianEarned
        val guardianPieces = if (heraldSlain) {
            val owned = playerRepo.getInventory()
            GUARDIAN_SET.filter { (owned[it] ?: 0) <= 0 }.also { missing -> if (missing.isNotEmpty()) playerRepo.addItems(missing.associateWith { 1 }) }
        } else emptyList()
        val newThreat = nextThreat(setup.threat, outcome)
        playerRepo.updateFlagsAtomically { f ->
            f.copy(
                siegeThreat         = newThreat,
                siegeBestThreat     = if (outcome.held) maxOf(f.siegeBestThreat, setup.threat) else f.siegeBestThreat,
                siegeWins           = f.siegeWins + if (outcome.held) 1 else 0,
                siegeLosses         = f.siegeLosses + if (outcome.held) 0 else 1,
                siegeWarlordsSlain  = f.siegeWarlordsSlain + if (outcome.warlordSlain) 1 else 0,
                siegeSteadyHolds    = f.siegeSteadyHolds + if (outcome.held && outcome.wallLeft * 2 >= outcome.wallMax) 1 else 0,
                siegeHistory        = (listOf(SiegeRecord(session.endsAt, setup.factionId, setup.threat, outcome.held, outcome.kills, outcome.warlordSlain)) +
                    f.siegeHistory).take(HISTORY_SIZE),
                siegeWarband        = null,
                siegeLastCollectedAt = now,
                siegeLastReplay     = setup,
                siegeGuardianEarned = f.siegeGuardianEarned || heraldSlain,
            )
        }
        if (outcome.held) playerRepo.recordWeeklyProgress(SKILL_NAME, "any", 1)
        sessionRepo.deleteSession(session.sessionId)
        // A new day may already be due: sight its warband right away.
        tickUnlocked(now)
        SiegeCollectResult(
            factionId = setup.factionId, threat = setup.threat, outcome = outcome,
            loot = loot, coins = coins, lootHalved = !outcome.held && kills.isNotEmpty(),
            newThreat = newThreat, petDrop = petDrop, guardianPieces = guardianPieces, guardianFirst = guardianFirst,
        )
    }

    // ------------------------------------------------------------------ settings

    suspend fun setLoadout(update: (SiegeLoadout) -> SiegeLoadout) = playerRepo.updateFlagsAtomically { it.copy(siegeLoadout = update(it.siegeLoadout)) }

    suspend fun setGuardPet(petId: String?) = playerRepo.updateFlagsAtomically { it.copy(siegeGuardPet = petId) }

    /**
     * Turns sieges off or back on. Off drops a warband that hasn't reached the walls yet (nothing
     * is lost) and stops new ones; a siege already under way still finishes. The threat level is kept.
     */
    suspend fun setSiegesOff(off: Boolean) {
        mutex.withLock {
            val running = activeSession() != null
            playerRepo.updateFlagsAtomically { f ->
                f.copy(siegesOff = off, siegeWarband = if (off && !running) null else f.siegeWarband)
            }
        }
        tick()
    }
}
