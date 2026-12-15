package com.fantasyidler.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fantasyidler.data.db.AppDatabase
import com.fantasyidler.data.model.OwnedPet
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.simulator.PetBattle
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Pet Arena queue hand-off (background collect, then the next fight) and auto-feed at start. */
@RunWith(AndroidJUnit4::class)
@Config(manifest = Config.NONE, sdk = [34])
class PetArenaQueueTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var playerRepo: PlayerRepository
    private lateinit var sessionRepo: SessionRepository
    private lateinit var arenaRepo: PetArenaRepository
    private val json = Json { ignoreUnknownKeys = true }
    private val zone = PetArenaRepository.zoneKey("sunny_meadow")

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val gameData = GameDataRepository(context, json)
        playerRepo = PlayerRepository(
            db.playerDao(), db.questProgressDao(), db.farmingPatchDao(), json,
            DailyQuestRepository(gameData), WeeklyQuestRepository(gameData), BuffNotificationScheduler(context),
            gameData, BoostRepository(gameData), db,
        )
        sessionRepo = SessionRepository(db.skillSessionDao(), context, json, gameData, db.playerDao(), playerRepo, StoryRepository(playerRepo))
        arenaRepo = PetArenaRepository(playerRepo, sessionRepo, gameData, json)
    }

    @After
    fun tearDown() {
        db.close()
    }

    /** A max-level team pet, so Sunny Meadow can't knock it out and pause the queue. */
    private suspend fun seed(
        hp: Double = 1.0, inventory: String = "{}", autoFeed: Boolean = false, queue: List<String> = emptyList(),
        xp: Long = PetBattle.MAX_XP, badges: Set<String> = emptySet(), onIsle: Boolean = false,
    ) {
        val now = System.currentTimeMillis()
        db.playerDao().upsert(playerRepo.getOrCreatePlayer().copy(
            pets      = json.encodeToString<List<OwnedPet>>(listOf(OwnedPet(id = "rock_golem", xp = xp, hpFraction = hp, hpAt = now))),
            inventory = inventory,
            flags     = json.encodeToString<PlayerFlags>(PlayerFlags(
                petArenaStarter = "rock_golem", petTeam = listOf("rock_golem"), petAutoFeed = autoFeed, petArenaQueue = queue,
                petBadges = badges, onElderIsle = onIsle,
            )),
        ))
    }

    private suspend fun finishRunning() {
        sessionRepo.markCompleted(arenaRepo.activeSession()!!.sessionId)
    }

    @Test
    fun `a finished fight is banked and the next queued fight starts`() = runBlocking {
        seed()
        assertEquals(PetBattleStartResult.SUCCESS, arenaRepo.start(zone).result)
        val first = arenaRepo.activeSession()!!.sessionId
        assertTrue(arenaRepo.enqueue(zone))
        finishRunning()

        assertTrue(arenaRepo.advanceQueue())

        val next = arenaRepo.activeSession()
        assertNotNull(next)
        assertNotEquals(first, next!!.sessionId)
        assertFalse(next.completed)
        val flags = playerRepo.getFlags()
        assertTrue(flags.petArenaQueue.isEmpty())
        assertEquals(1, flags.petArenaBanked?.fights)

        finishRunning()
        val result = arenaRepo.collect()!!
        assertEquals(2, result.fights)
        assertEquals(zone, result.activityKey)
        assertNull(playerRepo.getFlags().petArenaBanked)
        assertNull(arenaRepo.activeSession())
    }

    @Test
    fun `the queue waits while the team is knocked out and has no treats`() = runBlocking {
        seed(hp = 0.0, queue = listOf(zone))

        assertFalse(arenaRepo.advanceQueue(retryPaused = true))

        assertNull(arenaRepo.activeSession())
        assertEquals(listOf(zone), playerRepo.getFlags().petArenaQueue)
    }

    @Test
    fun `auto-feed heals the team with the best treats before the fight starts`() = runBlocking {
        seed(hp = 0.1, inventory = """{"starfruit_treat":1,"carrot_treat":10}""", autoFeed = true)

        val start = arenaRepo.start(zone)

        assertEquals(PetBattleStartResult.SUCCESS, start.result)
        assertEquals(mapOf("starfruit_treat" to 1, "carrot_treat" to 2), start.fed)
        val inventory: Map<String, Int> = json.decodeFromString(playerRepo.getOrCreatePlayer().inventory)
        assertEquals(mapOf("carrot_treat" to 8), inventory)
    }

    @Test
    fun `auto-feed skips the treats the player turned off and follows their order`() = runBlocking {
        seed(hp = 0.1, inventory = """{"starfruit_treat":5,"pumpkin_treat":9,"carrot_treat":9}""", autoFeed = true)
        arenaRepo.setTreatUsed("starfruit_treat", use = false)
        arenaRepo.setTreatOrder("ascending")

        val start = arenaRepo.start(zone)

        assertEquals(PetBattleStartResult.SUCCESS, start.result)
        assertEquals(mapOf("carrot_treat" to 6), start.fed)
        val inventory: Map<String, Int> = json.decodeFromString(playerRepo.getOrCreatePlayer().inventory)
        assertEquals(5, inventory["starfruit_treat"])
    }

    @Test
    fun `duplicate pet drops raise its tier until it fights at legendary strength`() = runBlocking {
        seed()
        suspend fun ent() = playerRepo.getOwnedPets().first { it.id == "ent" }

        assertEquals(PlayerRepository.PetDrop.NEW, playerRepo.awardPet("ent"))
        assertEquals(0, ent().ascension)
        assertEquals(PlayerRepository.PetDrop.ASCENDED, playerRepo.awardPet("ent", count = 3))
        assertEquals(3, ent().ascension)
        assertEquals(PlayerRepository.PetDrop.ASCENDED, playerRepo.awardPet("ent", count = 5))
        assertEquals("common climbs 4 tiers to legendary", 4, ent().ascension)
        assertEquals(PlayerRepository.PetDrop.DUPLICATE, playerRepo.awardPet("ent"))

        assertEquals(PlayerRepository.PetDrop.NEW, playerRepo.awardPet("golden_goose", count = 2))
        assertEquals("single-source pets never ascend", 0, playerRepo.getOwnedPets().first { it.id == "golden_goose" }.ascension)
    }

    @Test
    fun `auto-feed off leaves the treats alone`() = runBlocking {
        seed(hp = 0.5, inventory = """{"starfruit_treat":1}""")

        assertTrue(arenaRepo.start(zone).fed.isEmpty())

        val inventory: Map<String, Int> = json.decodeFromString(playerRepo.getOrCreatePlayer().inventory)
        assertEquals(mapOf("starfruit_treat" to 1), inventory)
    }

    @Test
    fun `the queue stops at its size cap`() = runBlocking {
        seed()
        val cap = playerRepo.maxQueueSize(playerRepo.getFlags())
        repeat(cap) { assertTrue(arenaRepo.enqueue(zone)) }
        assertFalse(arenaRepo.enqueue(zone))
        assertEquals(cap, playerRepo.getFlags().petArenaQueue.size)
    }

    private val pip = PetArenaRepository.trainerKey("pip")

    @Test
    fun `a trainer run starts its next fights on its own until the count is used up`() = runBlocking {
        seed()
        assertEquals(PetBattleStartResult.SUCCESS, arenaRepo.start(pip, count = 3).result)
        assertEquals(2, playerRepo.getFlags().petArenaRunLeft)

        finishRunning()
        assertTrue(arenaRepo.advanceQueue())
        assertEquals(1, playerRepo.getFlags().petArenaRunLeft)

        finishRunning()
        assertTrue(arenaRepo.advanceQueue())
        assertNull(playerRepo.getFlags().petArenaRunKey)

        finishRunning()
        assertFalse(arenaRepo.advanceQueue())
        val result = arenaRepo.collect()!!
        assertEquals(3, result.fights)
        assertEquals(3, result.wins)
    }

    @Test
    fun `a queued trainer run takes one slot and becomes the run when it starts`() = runBlocking {
        seed()
        assertEquals(PetBattleStartResult.SUCCESS, arenaRepo.start(zone).result)
        assertTrue(arenaRepo.enqueue(pip, 25))
        assertEquals(listOf("$pip#25"), playerRepo.getFlags().petArenaQueue)
        assertEquals(25, PetArenaRepository.queuedFights(playerRepo.getFlags()))

        finishRunning()
        assertTrue(arenaRepo.advanceQueue())

        val flags = playerRepo.getFlags()
        assertTrue(flags.petArenaQueue.isEmpty())
        assertEquals(pip, flags.petArenaRunKey)
        assertEquals(24, flags.petArenaRunLeft)
        assertEquals(pip, arenaRepo.activeSession()!!.activityKey)
    }

    @Test
    fun `a lost fight ends the trainer run`() = runBlocking {
        val orrin = PetArenaRepository.trainerKey("orrin")
        seed(xp = 0L, badges = setOf("pip", "marla", "brannoc", "sable", "ignatia", "corvin", "thalassa"))
        assertEquals(PetBattleStartResult.SUCCESS, arenaRepo.start(orrin, count = 5).result)

        finishRunning()
        assertFalse(arenaRepo.advanceQueue())

        val flags = playerRepo.getFlags()
        assertNull(flags.petArenaRunKey)
        assertEquals(0, flags.petArenaRunLeft)
        assertNull(arenaRepo.activeSession())
        assertEquals(0, flags.petArenaBanked?.wins)
    }

    @Test
    fun `ending a run leaves the running fight alone`() = runBlocking {
        seed()
        arenaRepo.start(pip, count = 10)
        arenaRepo.endRun()

        assertNull(playerRepo.getFlags().petArenaRunKey)
        assertNotNull(arenaRepo.activeSession())
    }

    @Test
    fun `abandoning pays nothing, ends the run and starts the next queued fight`() = runBlocking {
        seed()
        arenaRepo.start(pip, count = 5)
        val abandoned = arenaRepo.activeSession()!!.sessionId
        assertTrue(arenaRepo.enqueue(zone))

        assertTrue(arenaRepo.abandon())

        val flags = playerRepo.getFlags()
        assertNull(flags.petArenaRunKey)
        assertEquals(0L, flags.petArenaWins)
        assertTrue(flags.petBadges.isEmpty())
        assertNull(flags.petArenaBanked)
        assertTrue(flags.petArenaQueue.isEmpty())
        val next = arenaRepo.activeSession()!!
        assertNotEquals(abandoned, next.sessionId)
        assertEquals(zone, next.activityKey)
    }

    @Test
    fun `a finished fight can't be abandoned`() = runBlocking {
        seed()
        arenaRepo.start(pip)
        finishRunning()

        assertFalse(arenaRepo.abandon())
        assertNotNull(arenaRepo.collect())
    }

    @Test
    fun `on the isle new fights can't start or be queued, but queued ones still run`() = runBlocking {
        seed(queue = listOf(zone), onIsle = true)

        assertEquals(PetBattleStartResult.MAINLAND_ONLY, arenaRepo.start(pip).result)
        assertFalse(arenaRepo.enqueue(zone))
        assertTrue(arenaRepo.advanceQueue(retryPaused = true))
        assertEquals(zone, arenaRepo.activeSession()!!.activityKey)
    }

    @Test
    fun `fight length estimates follow how each fight ends`() = runBlocking {
        seed()
        val flags = playerRepo.getFlags()
        val pets: List<OwnedPet> = json.decodeFromString(playerRepo.getOrCreatePlayer().pets)

        // A max-level team never wipes in Sunny Meadow, so it fights the whole hour.
        assertEquals(60 * 60_000L, arenaRepo.estimateFightMs(zone, flags, pets))
        val trainerMs = arenaRepo.estimateFightMs(pip, flags, pets)!!
        assertTrue("trainer fight should end early, was $trainerMs", trainerMs < 60 * 60_000L)
        assertNull(arenaRepo.estimateFightMs(zone, flags.copy(petTeam = emptyList()), pets))
    }

    private val hour = 60 * 60_000L

    /** Moves the running fight so it started at [startedAt], as if the app had been away since. */
    private suspend fun moveRunningFight(startedAt: Long) {
        val s = arenaRepo.activeSession()!!
        sessionRepo.deleteSession(s.sessionId)
        sessionRepo.insertSession(s.copy(startedAt = startedAt, endsAt = startedAt + (s.endsAt - s.startedAt), startElapsedMs = null))
    }

    @Test
    fun `fights missed while away run back to back from when each one ended`() = runBlocking {
        seed(queue = listOf(zone, zone))
        arenaRepo.start(zone)
        val firstEnd = System.currentTimeMillis() - 90 * 60_000L
        moveRunningFight(firstEnd - hour)

        assertTrue(arenaRepo.advanceQueue())

        // Fight 2 ran from 90 to 30 minutes ago; fight 3 started 30 minutes ago and is still going.
        val running = arenaRepo.activeSession()!!
        assertFalse(running.completed)
        assertEquals(firstEnd + hour, running.startedAt)
        val flags = playerRepo.getFlags()
        assertEquals(2, flags.petArenaBanked?.fights)
        assertTrue(flags.petArenaQueue.isEmpty())
    }

    @Test
    fun `a catch-up stops at the fight that is still running`() = runBlocking {
        seed(queue = listOf(zone))
        arenaRepo.start(zone)
        val firstEnd = System.currentTimeMillis() - 30 * 60_000L
        moveRunningFight(firstEnd - hour)

        assertTrue(arenaRepo.advanceQueue())

        val running = arenaRepo.activeSession()!!
        assertFalse(running.completed)
        assertEquals(firstEnd, running.startedAt)
        assertEquals(1, playerRepo.getFlags().petArenaBanked?.fights)
    }
}
