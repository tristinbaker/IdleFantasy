package com.fantasyidler.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fantasyidler.data.db.AppDatabase
import com.fantasyidler.data.model.PlayerFlags
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.Calendar

/** Changing the daily reset hour must never hand out an extra reset of anything. */
@RunWith(AndroidJUnit4::class)
@Config(manifest = Config.NONE, sdk = [34])
class ResetHourChangeTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var playerRepo: PlayerRepository
    private lateinit var dailyRepo: DailyQuestRepository
    private lateinit var weeklyRepo: WeeklyQuestRepository
    private val json = Json { ignoreUnknownKeys = true }
    private val hour = 3_600_000L

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val gameData = GameDataRepository(context, json)
        dailyRepo = DailyQuestRepository(gameData)
        weeklyRepo = WeeklyQuestRepository(gameData)
        playerRepo = PlayerRepository(
            db.playerDao(), db.questProgressDao(), db.farmingPatchDao(), json,
            dailyRepo, weeklyRepo, BuffNotificationScheduler(context),
            gameData, BoostRepository(gameData), db,
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun at(day: Int, hourOfDay: Int, minute: Int = 0): Long = Calendar.getInstance().apply {
        set(2026, Calendar.DECEMBER, day, hourOfDay, minute, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test fun anUnchangedHourResetsOncePerDay() {
        // Mon Dec 14 06:00 reset fires a little late; the next is Tue 06:00.
        assertEquals(at(15, 6), dailyRepo.scheduledNextResetMs(at(14, 6, 5), at(14, 6), 6))
        // Opened late at night: still Tue 06:00, not pushed a day.
        assertEquals(at(15, 6), dailyRepo.scheduledNextResetMs(at(14, 23), at(14, 6), 6))
        // First set ever: just the next occurrence.
        assertEquals(at(14, 6), dailyRepo.scheduledNextResetMs(at(14, 1), 0L, 6))
    }

    @Test fun movingTheHourLaterCantComeRoundTwice() {
        // Reset ran at 02:00; moving the hour to 03:00 must not reset again an hour later.
        assertEquals(at(15, 3), dailyRepo.scheduledNextResetMs(at(14, 2, 1), at(14, 2), 3))
    }

    @Test fun movingTheHourEarlierWaitsAtLeastTwentyHours() {
        val next = dailyRepo.scheduledNextResetMs(at(14, 6), at(14, 6), 2)
        assertEquals(at(15, 2), next)
        assertTrue(next - at(14, 6) >= DailyQuestRepository.MIN_RESET_GAP_MS)
    }

    @Test fun weekliesStayWeekly() {
        // Mon Dec 14 06:00 weekly reset with the hour now 07:00: next is Mon Dec 21 07:00.
        assertEquals(at(21, 7), weeklyRepo.scheduledNextResetMs(at(14, 6, 1), at(14, 6), 7))
    }

    @Test fun changingTheHourKeepsSchedulesAndUsedLimits() = runBlocking {
        val oldHour = 6
        val today = playerRepo.gameDay(oldHour)
        val siegeDay = SiegeRepository.dayStart(System.currentTimeMillis(), oldHour)
        val before = PlayerFlags(
            dailyResetHour        = oldHour,
            dailyQuestNextResetAt = 111L,
            weeklyQuestNextResetAt = 222L,
            guildDailyNextResetAt = 333L,
            bossCoinDay           = today,
            monumentTouchDay      = today,
            seasonalBossTokenDay  = 20250101,
            siegeLastSightedDay   = siegeDay,
        )
        db.playerDao().upsert(playerRepo.getOrCreatePlayer().copy(flags = json.encodeToString(before)))

        for (newHour in listOf(0, 23)) {
            playerRepo.setDailyResetHour(newHour)
            val after = playerRepo.getFlags()
            assertEquals(newHour, after.dailyResetHour)
            assertEquals(111L, after.dailyQuestNextResetAt)
            assertEquals(222L, after.weeklyQuestNextResetAt)
            assertEquals(333L, after.guildDailyNextResetAt)
            assertEquals(playerRepo.gameDay(newHour), after.bossCoinDay)
            assertEquals(playerRepo.gameDay(newHour), after.monumentTouchDay)
            // A stamp from another day isn't today's, so it stays as it was.
            assertEquals(20250101, after.seasonalBossTokenDay)
            assertTrue(after.siegeLastSightedDay >= SiegeRepository.dayStart(System.currentTimeMillis(), newHour))
        }
    }
}
