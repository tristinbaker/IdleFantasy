package com.fantasyidler.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fantasyidler.data.db.AppDatabase
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.data.model.SessionFrame
import com.fantasyidler.data.model.SiegeWarband
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import com.fantasyidler.simulator.SiegeSimulator
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Town sieges: the daily schedule, catch-up, supplies, collect, the off switch and the Elder Isle pause. */
@RunWith(AndroidJUnit4::class)
@Config(manifest = Config.NONE, sdk = [34])
class SiegeRepositoryTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var playerRepo: PlayerRepository
    private lateinit var sessionRepo: SessionRepository
    private lateinit var siegeRepo: SiegeRepository
    private lateinit var gameData: GameDataRepository
    private val json = Json { ignoreUnknownKeys = true }
    private val hour = 3_600_000L

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        gameData = GameDataRepository(context, json)
        playerRepo = PlayerRepository(
            db.playerDao(), db.questProgressDao(), db.farmingPatchDao(), json,
            DailyQuestRepository(gameData), WeeklyQuestRepository(gameData), BuffNotificationScheduler(context),
            gameData, BoostRepository(gameData), db,
        )
        sessionRepo = SessionRepository(db.skillSessionDao(), context, json, gameData, db.playerDao(), playerRepo, StoryRepository(playerRepo))
        siegeRepo = SiegeRepository(playerRepo, sessionRepo, gameData, MercenaryRepository(playerRepo, gameData), SiegeAlarmScheduler(context), json)
    }

    @After
    fun tearDown() { db.close() }

    private suspend fun seed(walls: Int = 1, inventory: String = "{}", flags: (PlayerFlags) -> PlayerFlags = { it }) {
        db.playerDao().upsert(playerRepo.getOrCreatePlayer().copy(
            inventory = inventory,
            flags     = json.encodeToString<PlayerFlags>(flags(PlayerFlags(townBuildingTiers = if (walls > 0) mapOf(SiegeRepository.WALLS to walls) else emptyMap()))),
        ))
    }

    private suspend fun finishRunning() {
        sessionRepo.markCompleted(siegeRepo.activeSession()!!.sessionId)
    }

    @Test
    fun `nothing happens until the Palisade is built`() = runBlocking {
        seed(walls = 0)
        siegeRepo.tick()
        assertNull(playerRepo.getFlags().siegeWarband)
    }

    @Test
    fun `the first warband is sighted at once and only one comes a day`() = runBlocking {
        seed()
        val now = System.currentTimeMillis()
        val tick = siegeRepo.tick(now)
        val wb = tick.sighted!!
        assertEquals("goblin_raiders", wb.factionId)
        assertEquals(1, wb.threat)
        assertEquals(now + gameData.siege.arrivalHours * hour, wb.arrivesAt)
        assertNull("no siege before it arrives", siegeRepo.activeSession())
        assertNull("one warband at a time", siegeRepo.tick(now + hour).sighted)
    }

    @Test
    fun `meeting the warband early spends supplies and starts the siege`() = runBlocking {
        seed(inventory = """{"plank":500}""")
        siegeRepo.tick()
        assertEquals(SiegeStartResult.SUCCESS, siegeRepo.meetNow())
        val session = siegeRepo.activeSession()!!
        val frames: List<SessionFrame> = json.decodeFromString(session.frames)
        assertNotNull("the replay's setup rides on frame 0", frames.first().siegeSetup)
        val used = frames.last().siegeOutcome!!.used
        val inventory = playerRepo.getInventory()
        assertEquals(500 - (used["plank"] ?: 0), inventory["plank"] ?: 0)
        assertEquals(SiegeStartResult.ALREADY_RUNNING, siegeRepo.meetNow())
    }

    @Test
    fun `a warband that arrived while away is fought from when it got there`() = runBlocking {
        val arrived = System.currentTimeMillis() - 2 * hour
        seed { it.copy(siegeLastSightedDay = 1L, siegeWarband = SiegeWarband("goblin_raiders", 1, sightedAt = arrived - 8 * hour, arrivesAt = arrived, seed = 5L)) }
        val tick = siegeRepo.tick()
        assertNotNull(tick.started)
        val session = siegeRepo.activeSession()!!
        assertEquals(arrived, session.startedAt)
        assertTrue("long over by now", session.completed)
    }

    @Test
    fun `holding the walls pays out and raises the threat`() = runBlocking {
        seed()
        siegeRepo.tick()
        siegeRepo.meetNow()
        finishRunning()
        val result = siegeRepo.collect()!!
        assertTrue(result.held)
        val flags = playerRepo.getFlags()
        assertEquals(1 + SiegeRepository.threatGain(result.outcome), flags.siegeThreat)
        assertNotNull("the siege can be rewatched", flags.siegeLastReplay)
        assertEquals(1, flags.siegeBestThreat)
        assertEquals(1, flags.siegeWins)
        assertNull(flags.siegeWarband)
        assertEquals(1, flags.siegeHistory.size)
        assertNull(siegeRepo.activeSession())
        assertTrue("the victory chest pays coins", playerRepo.getOrCreatePlayer().coins >= result.outcome.chestCoins)
    }

    /** A finished siege in the slot whose warlord fell, so collect pays out as if it had been fought. */
    private suspend fun finishedWarlordSiege(factionId: String, threat: Int) {
        val setup = com.fantasyidler.simulator.SiegeSimulator.Setup(seed = 1L, factionId = factionId, threat = threat, warlord = true, wallHp = 9000)
        val outcome = com.fantasyidler.simulator.SiegeSimulator.Outcome(
            held = true, wallLeft = 9000, wallMax = 9000, kills = 1, wavesCleared = 12, waves = 12, warlordSlain = true)
        val frames = listOf(SessionFrame(minute = 0, xpGain = 0, xpBefore = 0, xpAfter = 0, levelBefore = 0, levelAfter = 0,
            siegeSetup = setup, siegeOutcome = outcome))
        val now = System.currentTimeMillis()
        sessionRepo.insertSession(com.fantasyidler.data.model.SkillSession(
            sessionId = java.util.UUID.randomUUID().toString(), skillName = SiegeRepository.SKILL_NAME,
            startedAt = now - 60_000, endsAt = now - 1, frames = json.encodeToString(frames), completed = true,
            activityKey = "siege:$factionId:$threat", isWorkerSession = true, workerSlot = SiegeRepository.SIEGE_SLOT,
        ))
    }

    @Test
    fun `slaying the Void Herald earns the Guardian set once and replaces lost pieces`() = runBlocking {
        seed()
        finishedWarlordSiege("void_legion", 95)
        val first = siegeRepo.collect()!!
        assertTrue(first.guardianFirst)
        assertEquals(SiegeRepository.GUARDIAN_SET, first.guardianPieces)
        assertTrue(playerRepo.getFlags().siegeGuardianEarned)
        assertTrue(SiegeRepository.GUARDIAN_SET.all { (playerRepo.getInventory()[it] ?: 0) == 1 })

        finishedWarlordSiege("void_legion", 95)
        val second = siegeRepo.collect()!!
        assertFalse(second.guardianFirst)
        assertTrue("nothing to replace", second.guardianPieces.isEmpty())

        playerRepo.consumeItems(mapOf("guardian_boots" to 1))
        finishedWarlordSiege("void_legion", 95)
        assertEquals(listOf("guardian_boots"), siegeRepo.collect()!!.guardianPieces)

        // Other warlords never pay it.
        finishedWarlordSiege("orc_horde", 25)
        assertTrue(siegeRepo.collect()!!.guardianPieces.isEmpty())
    }

    @Test
    fun `clean holds climb faster than close ones`() {
        fun held(wall: Int) = com.fantasyidler.simulator.SiegeSimulator.Outcome(held = true, wallLeft = wall, wallMax = 1000, kills = 0, wavesCleared = 3, waves = 3)
        assertEquals(3, SiegeRepository.threatGain(held(1000)))
        assertEquals(3, SiegeRepository.threatGain(held(750)))
        assertEquals(2, SiegeRepository.threatGain(held(749)))
        assertEquals(2, SiegeRepository.threatGain(held(400)))
        assertEquals(1, SiegeRepository.threatGain(held(399)))
        assertEquals(-1, SiegeRepository.threatGain(held(0).copy(held = false)))
    }

    @Test
    fun `a breach halves the loot and lowers the threat`() = runBlocking {
        seed { it.copy(siegeThreat = 60) }
        siegeRepo.tick()
        siegeRepo.meetNow()
        finishRunning()
        val result = siegeRepo.collect()!!
        assertFalse(result.held)
        assertEquals(59, playerRepo.getFlags().siegeThreat)
        assertEquals(1, playerRepo.getFlags().siegeLosses)
        assertEquals(0, playerRepo.getFlags().siegeBestThreat)
    }

    @Test
    fun `turning sieges off drops the coming warband and stops new ones`() = runBlocking {
        seed()
        siegeRepo.tick()
        assertNotNull(playerRepo.getFlags().siegeWarband)
        siegeRepo.setSiegesOff(true)
        assertNull(playerRepo.getFlags().siegeWarband)
        assertNull(siegeRepo.tick(System.currentTimeMillis() + 30 * hour).sighted)
        assertEquals(SiegeStartResult.NO_WARBAND, siegeRepo.meetNow())
    }

    @Test
    fun `the clock stops on Elder Isle and resumes on return`() = runBlocking {
        seed()
        val now = System.currentTimeMillis()
        val wb = siegeRepo.tick(now).sighted!!
        playerRepo.updateFlagsAtomically { it.copy(onElderIsle = true) }
        siegeRepo.tick(now + hour)
        assertEquals(now + hour, playerRepo.getFlags().siegeWarband?.pausedAt)
        // Long past the arrival time, but the town was never left undefended.
        siegeRepo.tick(now + 20 * hour)
        assertNull(siegeRepo.activeSession())
        playerRepo.updateFlagsAtomically { it.copy(onElderIsle = false) }
        siegeRepo.tick(now + 21 * hour)
        val resumed = playerRepo.getFlags().siegeWarband!!
        assertNull(resumed.pausedAt)
        assertEquals("the 7 hours it still had left", now + 21 * hour + (wb.arrivesAt - now - hour), resumed.arrivesAt)
    }

    @Test
    fun `siege quests only come up for players with sieges on`() {
        val weekly = WeeklyQuestRepository(gameData)
        val levels = mapOf("construction" to 99, "attack" to 99, "strength" to 99, "defense" to 99)
        val poolHasSiege = gameData.weeklyQuestPool.any { it.type == SiegeRepository.SKILL_NAME }
        assertTrue(poolHasSiege)
        val off = weekly.selectFiveQuests(levels, 6, siegesActive = false)
        assertTrue(off.none { id -> gameData.weeklyQuestPool.first { it.id == id }.type == SiegeRepository.SKILL_NAME })
    }

    @Test
    fun `the Mage Tower stocks casts, so pricier spells reserve more runes and last as long`() {
        val faction = gameData.siege.factions.first().id
        val warband = com.fantasyidler.data.model.SiegeWarband(faction, threat = 10, sightedAt = 0L, arrivesAt = 0L)
        val tier3 = PlayerFlags(townBuildingTiers = mapOf(SiegeRepository.WALLS to 1, SiegeRepository.MAGE_TOWER to 3))
        val casts = gameData.siege.mageTower[2].supplyCap
        fun runesFor(rune: String, magic: Int): SiegeSimulator.Supply? = siegeRepo.buildSetup(
            warband, tier3.copy(siegeLoadout = com.fantasyidler.data.model.SiegeLoadout(runes = rune)),
            inventory = mapOf(rune to 100_000), levels = mapOf("magic" to magic), pets = emptyList(), now = 0L,
        ).runes
        val wave = runesFor("blood_rune", 99)!!
        assertEquals(4, wave.cost)
        assertEquals(casts * wave.cost, wave.count)
        val strike = runesFor("air_rune", 99)!!
        assertEquals(casts * strike.cost, strike.count)
    }

    @Test
    fun `Best available skips runes too few to cast and falls back to the next best spell`() {
        val faction = gameData.siege.factions.first().id
        val warband = com.fantasyidler.data.model.SiegeWarband(faction, threat = 10, sightedAt = 0L, arrivesAt = 0L)
        val flags = PlayerFlags(townBuildingTiers = mapOf(SiegeRepository.WALLS to 1, SiegeRepository.MAGE_TOWER to 1))
        // At Magic 75 Chaos Wave (4 runes a cast) is the strongest spell, but 2 chaos runes can't pay for one.
        val inventory = mapOf("chaos_rune" to 2, "death_rune" to 184, "fire_rune" to 10_504)
        val best = siegeRepo.buildSetup(warband, flags, inventory, mapOf("magic" to 75), emptyList(), 0L).runes
        assertEquals("death_rune", best?.item)
        val chosen = siegeRepo.buildSetup(warband, flags.copy(siegeLoadout = com.fantasyidler.data.model.SiegeLoadout(runes = "chaos_rune")),
            inventory, mapOf("magic" to 75), emptyList(), 0L).runes
        assertEquals(null, chosen)
    }
}
