package com.fantasyidler.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fantasyidler.data.db.AppDatabase
import com.fantasyidler.data.model.QueuedAction
import com.fantasyidler.data.model.RepeatStopped
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A death or loss that ends a repeat chain is remembered until one collect summary reports it (issue #2320). */
@RunWith(AndroidJUnit4::class)
@Config(manifest = Config.NONE, sdk = [34])
class RepeatStoppedTest {

    private lateinit var db: AppDatabase
    private lateinit var playerRepo: PlayerRepository

    @Before
    fun setup() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val json = Json { ignoreUnknownKeys = true }
        val gameData = GameDataRepository(context, json)
        val boostRepo = BoostRepository(gameData)
        playerRepo = PlayerRepository(
            db.playerDao(), db.questProgressDao(), db.farmingPatchDao(), json,
            DailyQuestRepository(gameData), WeeklyQuestRepository(gameData), BuffNotificationScheduler(context), gameData, boostRepo, db,
        )
    }

    @After
    fun tearDown() = db.close()

    private val farm = QueuedAction(skillName = "combat", activityKey = "hard_farm", skillDisplayName = "Farm (Hard)", repeatCount = 24)

    @Test
    fun `a death on run 1 of 24 reports 23 cancelled runs once`() = runBlocking {
        playerRepo.updateFlags(playerRepo.getFlags().copy(activeDungeonRepeatIndex = 1, activeDungeonRepeatTotal = 24, activeDungeonRepeatSnapshot = farm))

        playerRepo.withLock { playerRepo.stopDungeonRepeatOnDeathUnlocked() }

        assertNull(playerRepo.getFlags().activeDungeonRepeatSnapshot)
        assertEquals(RepeatStopped(dungeonRuns = 23), playerRepo.takeRepeatStopped())
        assertEquals(RepeatStopped(), playerRepo.takeRepeatStopped())
    }

    @Test
    fun `a boss loss reports the fights it cancelled`() = runBlocking {
        val boss = farm.copy(skillName = "boss", activityKey = "kraken", repeatCount = 10)
        playerRepo.updateFlags(playerRepo.getFlags().copy(activeBossRepeatIndex = 4, activeBossRepeatTotal = 10, activeBossRepeatSnapshot = boss))

        playerRepo.withLock { playerRepo.stopBossRepeatOnLossUnlocked() }

        assertNull(playerRepo.getFlags().activeBossRepeatSnapshot)
        assertEquals(RepeatStopped(bossFights = 6), playerRepo.takeRepeatStopped())
    }

    @Test
    fun `a death on the last run cancels nothing`() = runBlocking {
        playerRepo.updateFlags(playerRepo.getFlags().copy(activeDungeonRepeatIndex = 24, activeDungeonRepeatTotal = 24, activeDungeonRepeatSnapshot = farm))

        playerRepo.withLock { playerRepo.stopDungeonRepeatOnDeathUnlocked() }

        assertEquals(RepeatStopped(), playerRepo.takeRepeatStopped())
    }
}
