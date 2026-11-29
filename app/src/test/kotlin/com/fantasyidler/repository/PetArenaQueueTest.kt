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
    private suspend fun seed(hp: Double = 1.0, inventory: String = "{}", autoFeed: Boolean = false, queue: List<String> = emptyList()) {
        val now = System.currentTimeMillis()
        db.playerDao().upsert(playerRepo.getOrCreatePlayer().copy(
            pets      = json.encodeToString<List<OwnedPet>>(listOf(OwnedPet(id = "rock_golem", xp = PetBattle.MAX_XP, hpFraction = hp, hpAt = now))),
            inventory = inventory,
            flags     = json.encodeToString<PlayerFlags>(PlayerFlags(
                petArenaStarter = "rock_golem", petTeam = listOf("rock_golem"), petAutoFeed = autoFeed, petArenaQueue = queue,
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
}
