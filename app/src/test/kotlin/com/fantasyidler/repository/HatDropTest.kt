package com.fantasyidler.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fantasyidler.data.db.AppDatabase
import com.fantasyidler.data.model.Hats
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
@Config(manifest = Config.NONE, sdk = [34])
class HatDropTest {

    private lateinit var db: AppDatabase
    private lateinit var playerRepo: PlayerRepository

    /** A roll that always lands, or never does. */
    private class FixedRandom(private val value: Double) : Random() {
        override fun nextBits(bitCount: Int): Int = 0
        override fun nextDouble(): Double = value
    }

    @Before
    fun setup() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val json = Json { ignoreUnknownKeys = true }
        val gameData = GameDataRepository(context, json)
        playerRepo = PlayerRepository(
            db.playerDao(), db.questProgressDao(), db.farmingPatchDao(), json,
            DailyQuestRepository(gameData), WeeklyQuestRepository(gameData), BuffNotificationScheduler(context), gameData, BoostRepository(gameData), db,
        )
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `a landed roll grants the crown once`() = runBlocking {
        assertEquals("crown_balrog", playerRepo.rollBossCrown("balrog", FixedRandom(0.0))?.id)
        assertNull(playerRepo.rollBossCrown("balrog", FixedRandom(0.0)))
        assertEquals(setOf("crown_balrog"), playerRepo.getHats().owned)
    }

    @Test
    fun `a missed roll or a crownless boss grants nothing`() = runBlocking {
        assertNull(playerRepo.rollBossCrown("balrog", FixedRandom(Hats.BOSS_CROWN_CHANCE)))
        assertNull(playerRepo.rollBossCrown("last_elder", FixedRandom(0.0)))
        assertTrue(playerRepo.getHats().owned.isEmpty())
    }

    @Test
    fun `an Awakened win grants the gold crown, not the base one`() = runBlocking {
        assertEquals("crown_awakened_balrog", playerRepo.rollBossCrown("awakened_balrog", FixedRandom(0.0))?.id)
        assertEquals(setOf("crown_awakened_balrog"), playerRepo.getHats().owned)
    }

    @Test
    fun `equipping marks the picker as used and the worn hat follows`() = runBlocking {
        playerRepo.rollBossCrown("kurzul", FixedRandom(0.0))
        playerRepo.equipHat("crown_kurzul")
        val player = playerRepo.getOrCreatePlayer()
        assertTrue(playerRepo.getHats().chosen)
        assertEquals("crown_kurzul", playerRepo.wornHat(player, playerRepo.getFlags()))
    }
}
