package com.fantasyidler.repository

import android.app.AlarmManager
import android.content.Context
import android.os.SystemClock
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fantasyidler.data.db.AppDatabase
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(AndroidJUnit4::class)
@Config(manifest = Config.NONE, sdk = [34], instrumentedPackages = ["com.fantasyidler.repository.BackupScheduler"])
class BackupAlarmTimeTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var playerRepo: PlayerRepository
    private lateinit var scheduler: BackupScheduler

    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val gameData = GameDataRepository(context, json)
        playerRepo = PlayerRepository(
            db.playerDao(),
            db.questProgressDao(),
            db.farmingPatchDao(),
            json,
            DailyQuestRepository(gameData),
            WeeklyQuestRepository(gameData),
            BuffNotificationScheduler(context),
            gameData,
            BoostRepository(gameData),
            db,
        )
        val sessionRepo = SessionRepository(db.skillSessionDao(), context, json, gameData, db.playerDao(), playerRepo, StoryRepository(playerRepo))
        scheduler = BackupScheduler(context, sessionRepo, GlobalStateRepository(db.globalStateDao()))
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `daily alarm firing just before 5am schedules the next day`() = runBlocking {
        val fiveAm = todayAtFiveAm()
        SystemClock.setCurrentTimeMillis(fiveAm.timeInMillis - 595)

        scheduler.performBackup(playerRepo, "daily")

        fiveAm.add(Calendar.DAY_OF_YEAR, 1)
        assertEquals(fiveAm.timeInMillis, nextAlarmAt())
    }

    @Test
    fun `manual backup just before 5am keeps the same day slot`() = runBlocking {
        val fiveAm = todayAtFiveAm()
        SystemClock.setCurrentTimeMillis(fiveAm.timeInMillis - 595)
        playerRepo.updateFlagsAtomically { it.copy(backupFrequency = "daily") }

        scheduler.performBackup(playerRepo)

        assertEquals(fiveAm.timeInMillis, nextAlarmAt())
    }

    @Test
    fun `weekly alarm firing just before Sunday 5am schedules the following Sunday`() = runBlocking {
        val sunday = todayAtFiveAm().apply { set(2030, Calendar.JANUARY, 6) }
        SystemClock.setCurrentTimeMillis(sunday.timeInMillis - 595)

        scheduler.performBackup(playerRepo, "weekly")

        sunday.add(Calendar.DAY_OF_YEAR, 7)
        assertEquals(sunday.timeInMillis, nextAlarmAt())
    }

    private fun todayAtFiveAm(): Calendar = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 5)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    private fun nextAlarmAt(): Long =
        Shadows.shadowOf(context.getSystemService(AlarmManager::class.java))
            .scheduledAlarms.single().triggerAtTime
}
