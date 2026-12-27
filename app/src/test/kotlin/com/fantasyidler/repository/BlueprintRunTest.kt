package com.fantasyidler.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fantasyidler.data.db.AppDatabase
import com.fantasyidler.data.model.Blueprint
import com.fantasyidler.data.model.BlueprintRun
import com.fantasyidler.data.model.BlueprintStep
import com.fantasyidler.data.model.Blueprints
import com.fantasyidler.data.model.SessionFrame
import com.fantasyidler.data.model.Skills
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A blueprint run end to end: steps chain, finished steps stay hidden, and one collect settles it. */
@RunWith(AndroidJUnit4::class)
@Config(manifest = Config.NONE, sdk = [34])
class BlueprintRunTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var json: Json
    private lateinit var playerRepo: PlayerRepository
    private lateinit var sessionRepo: SessionRepository
    private lateinit var blueprintRepo: BlueprintRepository
    private lateinit var starter: QueuedSessionStarter

    private val planks = Blueprint(
        id = "bp_planks",
        name = "Planks",
        steps = listOf(BlueprintStep(Skills.WOODCUTTING, "oak_tree"), BlueprintStep(Skills.FLETCHING, "oak_plank")),
    )

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        json = Json { ignoreUnknownKeys = true }
        val gameData = GameDataRepository(context, json)
        val boostRepo = BoostRepository(gameData)
        playerRepo = PlayerRepository(
            db.playerDao(), db.questProgressDao(), db.farmingPatchDao(), json,
            DailyQuestRepository(gameData), WeeklyQuestRepository(gameData),
            BuffNotificationScheduler(context), gameData, boostRepo, db,
        )
        sessionRepo = SessionRepository(db.skillSessionDao(), context, json, gameData, db.playerDao(), playerRepo, StoryRepository(playerRepo))
        val townRepo = TownRepository(gameData, playerRepo, QuestRepository(db.questProgressDao(), gameData), boostRepo)
        blueprintRepo = BlueprintRepository(playerRepo, sessionRepo, gameData, boostRepo, townRepo, json)
        starter = QueuedSessionStarter(
            boostRepo, context, playerRepo, sessionRepo, townRepo, gameData,
            MercenaryRepository(playerRepo, gameData), blueprintRepo, json,
        )
        runBlocking {
            val player = playerRepo.getOrCreatePlayer()
            val levels = Skills.DEFAULT_LEVELS + mapOf(Skills.WOODCUTTING to 20, Skills.FLETCHING to 20)
            db.playerDao().upsert(player.copy(
                coins = 1_000_000L,
                skillLevels = json.encodeToString(serializer<Map<String, Int>>(), levels),
            ))
        }
    }

    @After
    fun tearDown() = db.close()

    private suspend fun inventory(): Map<String, Int> =
        json.decodeFromString(playerRepo.getOrCreatePlayer().inventory)

    /** Ends whatever step is running and lets the starter move the run on. */
    private suspend fun finishStep() {
        sessionRepo.getActiveSession()?.takeIf { !it.completed }?.let { sessionRepo.markCompleted(it.sessionId) }
        starter.startNextQueued()
    }

    @Test
    fun `run chains steps, hides them, and one collect settles the stash`() = runBlocking {
        assertTrue(blueprintRepo.save(planks))
        assertEquals(1_000_000L - Blueprints.CREATE_COST, playerRepo.getOrCreatePlayer().coins)

        assertEquals(QueueRunResult.QUEUED, blueprintRepo.queueRun(planks, target = 10, useStock = false, workerSlot = null))
        starter.startNextQueued()
        val first = sessionRepo.getActiveSession()!!
        assertEquals(Skills.WOODCUTTING, first.skillName)

        finishStep()
        // The woodcutting session is parked, and nothing is collectible yet.
        assertEquals(Skills.FLETCHING, sessionRepo.getActiveSession()!!.skillName)
        assertTrue(sessionRepo.getAllCompletedSessions().isEmpty())
        val midRun = blueprintRepo.state().activeRun(Blueprints.PLAYER_RUN)!!
        assertEquals(10, midRun.stashConsumed["oak_log"])

        finishStep()
        val run = blueprintRepo.state().runs.values.single()
        assertEquals(BlueprintRun.STATUS_FINISHED, run.status)
        val collectible = sessionRepo.getAllCompletedSessions()
        assertEquals(2, collectible.size)

        // Stand in for HomeViewModel's collect: grant every session's items, then settle.
        val granted = mutableMapOf<String, Int>()
        for (s in collectible) for (f in json.decodeFromString<List<SessionFrame>>(s.frames)) for ((k, v) in f.items) granted[k] = (granted[k] ?: 0) + v
        playerRepo.addItems(granted)
        val settled = blueprintRepo.settleCollected(collectible.mapTo(mutableSetOf()) { it.sessionId })
        assertEquals(listOf("Planks"), settled.runNames)

        val bag = inventory()
        assertEquals(10, bag["oak_plank"])
        assertEquals((granted["oak_log"] ?: 0) - 10, bag["oak_log"] ?: 0)
        assertTrue(blueprintRepo.state().runs.isEmpty())
        assertEquals(1_000_000L - Blueprints.CREATE_COST - Blueprints.RUN_COST, playerRepo.getOrCreatePlayer().coins)
    }

    @Test
    fun `stock toggle crafts straight from the bag and skips gathering`() = runBlocking {
        playerRepo.addItems(mapOf("oak_log" to 25))
        blueprintRepo.save(planks)
        blueprintRepo.queueRun(planks, target = 10, useStock = true, workerSlot = null)
        starter.startNextQueued()
        assertEquals(Skills.FLETCHING, sessionRepo.getActiveSession()!!.skillName)
        assertEquals(15, inventory()["oak_log"])
    }

    @Test
    fun `missing from-stock input pauses the run`() = runBlocking {
        val fromStock = Blueprint("bp_stock", "Stock planks", listOf(BlueprintStep(Skills.FLETCHING, "oak_plank")), fromStock = setOf("oak_log"))
        blueprintRepo.save(fromStock)
        blueprintRepo.queueRun(fromStock, target = 5, useStock = false, workerSlot = null)
        starter.startNextQueued()
        val run = blueprintRepo.state().activeRun(Blueprints.PLAYER_RUN)!!
        assertEquals(BlueprintRun.STATUS_PAUSED, run.status)
        assertEquals(BlueprintRun.PAUSE_STOCK, run.pauseReason)
        assertEquals("oak_log", run.pauseDetail)
    }

    @Test
    fun `cancel mid-step refunds the step and releases what was made`() = runBlocking {
        blueprintRepo.save(planks)
        blueprintRepo.queueRun(planks, target = 10, useStock = false, workerSlot = null)
        starter.startNextQueued()
        finishStep()
        val run = blueprintRepo.state().activeRun(Blueprints.PLAYER_RUN)!!
        blueprintRepo.cancel(run.id)

        val after = blueprintRepo.state().runs.values.single()
        assertEquals(BlueprintRun.STATUS_FINISHED, after.status)
        assertTrue(after.stashConsumed.isEmpty())
        // Only the woodcutting session was made; the fletching step was abandoned.
        assertEquals(listOf(Skills.WOODCUTTING), sessionRepo.getAllCompletedSessions().map { it.skillName })
        assertNull(blueprintRepo.state().activeRun(Blueprints.PLAYER_RUN))
    }

    @Test
    fun `unaffordable blueprint is not saved`() = runBlocking {
        val player = playerRepo.getOrCreatePlayer()
        db.playerDao().upsert(player.copy(coins = 10L))
        assertTrue(!blueprintRepo.save(planks))
        assertTrue(blueprintRepo.state().blueprints.isEmpty())
    }

    @Test
    fun `share codes round trip into a new unsaved blueprint`() {
        val withAsh = planks.copy(
            steps = planks.steps + BlueprintStep(Skills.RUNECRAFTING, "air_rune", catalyst = "oak_ashes"),
            fromStock = setOf("rune_essence"),
        )
        val code = blueprintRepo.shareCode(withAsh)
        assertTrue(code.startsWith(BlueprintRepository.SHARE_PREFIX))
        val back = blueprintRepo.fromShareCode(code)!!
        assertEquals(withAsh.name, back.name)
        assertEquals(withAsh.steps, back.steps)
        assertEquals(withAsh.fromStock, back.fromStock)
        assertTrue(back.id != withAsh.id)
        assertNull(blueprintRepo.fromShareCode("not a code"))
        assertNull(blueprintRepo.fromShareCode(BlueprintRepository.SHARE_PREFIX + "%%%"))
    }
}
