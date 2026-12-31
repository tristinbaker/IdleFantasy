package com.fantasyidler.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fantasyidler.data.db.AppDatabase
import com.fantasyidler.data.model.PlayerExport
import com.fantasyidler.data.model.SyncBundle
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.inject.Provider

/** Cloud save sync end to end against an in-memory server: upload, download, conflicts, recovery. */
@RunWith(AndroidJUnit4::class)
@Config(manifest = Config.NONE, sdk = [34])
class CloudSyncRepositoryTest {

    /** The sync server's rules, in memory. */
    private class FakeServer : CloudSyncApi() {
        val keys = mutableSetOf<String>()
        var revision = 0L
        var data: ByteArray? = null
        var device = ""
        val pairs = mutableMapOf<String, String>()
        var offline = false
        val serversUsed = mutableSetOf<String>()
        /** Addresses that answer the health check. */
        val healthy = mutableSetOf(OFFICIAL_SERVER)

        private fun check(server: String, key: String) {
            serversUsed += server
            if (offline) throw java.io.IOException("offline")
            if (key !in keys) throw HttpException(401)
        }

        override fun health(server: String): Boolean = server in healthy
        override fun createKey(server: String): String { serversUsed += server; return "KEY${keys.size}".padEnd(20, 'A').also { keys += it } }
        override fun meta(server: String, key: String): RemoteMeta? { check(server, key); return data?.let { RemoteMeta(revision, 1_000L, device) } }
        override fun download(server: String, key: String): RemoteSave? { check(server, key); return data?.let { RemoteSave(RemoteMeta(revision, 1_000L, device), it) } }
        override fun upload(server: String, key: String, baseRevision: Long, device: String, data: ByteArray): UploadResult {
            check(server, key)
            if (baseRevision != revision) return UploadResult.Conflict(RemoteMeta(revision, 1_000L, this.device))
            revision++
            this.data = data
            this.device = device
            return UploadResult.Stored(revision, 1_000L)
        }
        override fun delete(server: String, key: String) { check(server, key); keys -= key; data = null }
        override fun createPairCode(server: String, key: String): PairCode { check(server, key); pairs["ABCDEFGH"] = key; return PairCode("ABCD-EFGH", 0L) }
        override fun claimPairCode(server: String, code: String): String? = pairs.remove(code)
    }

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private val json = Json { ignoreUnknownKeys = true }
    private lateinit var playerRepo: PlayerRepository
    private lateinit var saveSlots: SaveSlotRepository
    private lateinit var server: FakeServer
    private lateinit var sync: CloudSyncRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val gameData = GameDataRepository(context, json)
        val dailyQuestRepo = DailyQuestRepository(gameData)
        val boostRepo = BoostRepository(gameData)
        val buffNotifScheduler = BuffNotificationScheduler(context)
        playerRepo = PlayerRepository(
            db.playerDao(), db.questProgressDao(), db.farmingPatchDao(), json,
            dailyQuestRepo, WeeklyQuestRepository(gameData), buffNotifScheduler, gameData, boostRepo, db,
        )
        val sessionRepo = SessionRepository(db.skillSessionDao(), context, json, gameData, db.playerDao(), playerRepo, StoryRepository(playerRepo))
        val globalStateRepo = GlobalStateRepository(db.globalStateDao())
        val questRepo = QuestRepository(db.questProgressDao(), gameData)
        val townRepo = TownRepository(gameData, playerRepo, questRepo, boostRepo)
        val queuedSessionStarter = QueuedSessionStarter(
            boostRepo, context, playerRepo, sessionRepo, townRepo, gameData, MercenaryRepository(playerRepo, gameData), BlueprintRepository(playerRepo, sessionRepo, gameData, boostRepo, townRepo, json), json,
        )
        val farmingRepo = FarmingRepository(
            context, db, db.farmingPatchDao(), playerRepo, gameData,
            SeasonalEventRepository(playerRepo, gameData, dailyQuestRepo, context), globalStateRepo, json, boostRepo,
        )
        saveSlots = SaveSlotRepository(
            context, playerRepo, sessionRepo, questRepo, farmingRepo,
            GuildRepository(playerRepo, db.questProgressDao(), gameData, Provider { townRepo }),
            globalStateRepo, queuedSessionStarter, WorkerQueuedSessionStarter(boostRepo, playerRepo, sessionRepo, gameData, BlueprintRepository(playerRepo, sessionRepo, gameData, boostRepo, townRepo, json), json),
            BackupScheduler(context, sessionRepo, globalStateRepo), buffNotifScheduler, json, PetArenaRepository(playerRepo, sessionRepo, gameData, json),
            SiegeRepository(playerRepo, sessionRepo, gameData, MercenaryRepository(playerRepo, gameData), SiegeAlarmScheduler(context), json),
        )
        server = FakeServer()
        sync = CloudSyncRepository(context, server, saveSlots, globalStateRepo, json)
        slotsDir().listFiles()?.forEach { it.delete() }
    }

    @After
    fun tearDown() {
        slotsDir().listFiles()?.forEach { it.delete() }
        db.close()
    }

    private fun slotsDir() = File(context.filesDir, "save_slots").apply { mkdirs() }

    private suspend fun setCoins(coins: Long) = db.playerDao().upsert(playerRepo.getOrCreatePlayer().copy(coins = coins, skillLevels = """{"mining":42}"""))

    private fun uploaded(): SyncBundle =
        json.decodeFromString(SyncBundle.serializer(), GZIPInputStream(ByteArrayInputStream(server.data!!)).use { it.readBytes() }.decodeToString())

    /** Another device's upload: this bundle with the live slot's coins changed. */
    private fun otherDeviceUploads(from: SyncBundle, coins: Long) {
        val export: PlayerExport = json.decodeFromString(from.slots.getValue(from.activeSlot))
        val changed = from.copy(slots = from.slots + (from.activeSlot to json.encodeToString(PlayerExport.serializer(), export.copy(coins = coins))))
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(json.encodeToString(SyncBundle.serializer(), changed).toByteArray()) }
        server.data = out.toByteArray()
        server.revision++
        server.device = "PC (steamdeck)"
    }

    @Test
    fun `turning sync on uploads every slot`() = runBlocking {
        setCoins(500L)
        File(slotsDir(), "slot_2.json").writeText(saveSlots.exportFullSave())

        assertTrue(sync.turnOn())

        assertEquals(1L, server.revision)
        assertEquals(setOf(1, 2), uploaded().slots.keys)
        assertEquals(1L, sync.state.value.revision)
    }

    @Test
    fun `a fresh device links with a pairing code and takes the cloud saves`() = runBlocking {
        setCoins(500L)
        sync.turnOn()
        val cloud = uploaded()
        val key = sync.state.value.key
        sync.turnOff(deleteFromServer = false)
        db.playerDao().upsert(playerRepo.getOrCreatePlayer().copy(coins = 0L, skillLevels = "{}", skillXp = "{}"))
        otherDeviceUploads(cloud, coins = 9_999L)
        server.pairs["ABCDEFGH"] = key

        assertEquals(CloudSyncRepository.LinkResult.LINKED, sync.link("abcd-efgh"))

        assertEquals(9_999L, playerRepo.getOrCreatePlayer().coins)
        assertEquals(2L, sync.state.value.revision)
        assertNull(sync.conflict.value)
    }

    @Test
    fun `a wrong pairing code doesn't link`() = runBlocking {
        assertEquals(CloudSyncRepository.LinkResult.INVALID_CODE, sync.link("ZZZZ-ZZZZ"))
        assertFalse(sync.state.value.enabled)
    }

    @Test
    fun `after a background upload a newer cloud copy loads without asking`() = runBlocking {
        setCoins(500L)
        sync.turnOn()
        sync.sync(CloudSyncRepository.Trigger.BACKGROUND)
        assertFalse(sync.state.value.unpushed)
        otherDeviceUploads(uploaded(), coins = 7_000L)
        setCoins(501L)  // a background alarm changed something here

        sync.sync(CloudSyncRepository.Trigger.FOREGROUND)

        assertEquals(7_000L, playerRepo.getOrCreatePlayer().coins)
        assertNull(sync.conflict.value)
        assertTrue(saveSlots.hasSyncBackup())
    }

    @Test
    fun `play on both sides asks, and keeping this device uploads it over the cloud`() = runBlocking {
        setCoins(500L)
        sync.turnOn()
        otherDeviceUploads(uploaded(), coins = 7_000L)
        setCoins(800L)

        sync.sync(CloudSyncRepository.Trigger.PERIODIC)
        val conflict = sync.conflict.value
        assertNotNull(conflict)
        conflict!!
        assertEquals("PC (steamdeck)", conflict.cloud.device)
        assertEquals(7_000L, conflict.cloud.slots.single().coins)
        assertEquals(800L, conflict.local.slots.single().coins)

        sync.resolveConflict(keepCloud = false)

        assertNull(sync.conflict.value)
        assertEquals(3L, server.revision)
        assertEquals(800L, (json.decodeFromString<PlayerExport>(uploaded().slots.getValue(1))).coins)
        // The cloud copy that lost is kept here for an undo.
        assertTrue(saveSlots.hasSyncBackup())
    }

    @Test
    fun `keeping the cloud in a conflict loads it, and undo puts this device's saves back`() = runBlocking {
        setCoins(500L)
        sync.turnOn()
        otherDeviceUploads(uploaded(), coins = 7_000L)
        setCoins(800L)
        sync.sync(CloudSyncRepository.Trigger.PERIODIC)

        sync.resolveConflict(keepCloud = true)
        assertEquals(7_000L, playerRepo.getOrCreatePlayer().coins)

        assertTrue(sync.undoLastDownload())
        assertEquals(800L, playerRepo.getOrCreatePlayer().coins)
    }

    @Test
    fun `a key deleted from another device unlinks this one`() = runBlocking {
        setCoins(500L)
        sync.turnOn()
        server.keys.clear()

        sync.sync(CloudSyncRepository.Trigger.FOREGROUND)

        assertFalse(sync.state.value.enabled)
    }

    @Test
    fun `offline keeps the link and reports it`() = runBlocking {
        setCoins(500L)
        sync.turnOn()
        server.offline = true

        assertFalse(sync.sync(CloudSyncRepository.Trigger.BACKGROUND))

        assertTrue(sync.state.value.enabled)
        assertEquals(CloudSyncRepository.ERROR_OFFLINE, sync.state.value.lastError)
    }

    @Test
    fun `an interrupted cloud download finishes on the next start`() = runBlocking {
        setCoins(500L)
        val export: PlayerExport = json.decodeFromString(saveSlots.exportFullSave())
        File(slotsDir(), "slot_2.json").writeText(json.encodeToString(PlayerExport.serializer(), export.copy(coins = 4_242L)))
        File(slotsDir(), "pending_sync.marker").writeText("2")

        assertTrue(saveSlots.recoverInterruptedSwitch())

        assertEquals(4_242L, playerRepo.getOrCreatePlayer().coins)
        assertEquals(2, saveSlots.activeSlot())
        assertFalse(File(slotsDir(), "pending_sync.marker").exists())
    }

    @Test
    fun `a self-hosted server must be https and answer, and is then used for everything`() = runBlocking {
        assertEquals(CloudSyncRepository.ServerResult.NOT_HTTPS, sync.setServer("http://192.168.1.5:8085"))
        assertEquals(CloudSyncRepository.ServerResult.UNREACHABLE, sync.setServer("https://nobody.example"))
        server.healthy += "https://sync.example.com"
        assertEquals(CloudSyncRepository.ServerResult.SAVED, sync.setServer("https://sync.example.com/"))

        setCoins(500L)
        sync.turnOn()

        assertEquals(setOf("https://sync.example.com"), server.serversUsed)
        assertEquals("https://sync.example.com", sync.state.value.server)
    }

    @Test
    fun `the server can't change while syncing, and turning sync off keeps the choice`() = runBlocking {
        server.healthy += "https://sync.example.com"
        sync.setServer("https://sync.example.com")
        setCoins(500L)
        sync.turnOn()

        assertEquals(CloudSyncRepository.ServerResult.SYNC_ON, sync.setServer(""))
        sync.turnOff(deleteFromServer = false)

        assertEquals("https://sync.example.com", sync.state.value.server)
        assertEquals(CloudSyncRepository.ServerResult.SAVED, sync.setServer(""))
        assertEquals("", sync.state.value.server)
    }

    @Test
    fun `a wiped save here asks instead of overwriting progress in the cloud`() = runBlocking {
        setCoins(500L)
        sync.turnOn()
        db.playerDao().upsert(playerRepo.getOrCreatePlayer().copy(coins = 0L, skillLevels = "{}", skillXp = "{}"))

        sync.sync(CloudSyncRepository.Trigger.BACKGROUND)

        assertEquals(1L, server.revision)
        assertNotNull(sync.conflict.value)
        sync.resolveConflict(keepCloud = true)
        assertEquals(500L, playerRepo.getOrCreatePlayer().coins)
    }

    /** What a server that kept a cut-off upload hands back. */
    private fun cloudCopyCutOff() {
        server.data = server.data!!.copyOf(server.data!!.size / 2)
        server.revision++
    }

    @Test
    fun `a cut-off cloud copy is replaced by a device with progress`() = runBlocking {
        setCoins(500L)
        sync.turnOn()
        sync.sync(CloudSyncRepository.Trigger.BACKGROUND)
        cloudCopyCutOff()

        assertTrue(sync.sync(CloudSyncRepository.Trigger.FOREGROUND))

        assertEquals(3L, server.revision)
        assertEquals(500L, json.decodeFromString<PlayerExport>(uploaded().slots.getValue(1)).coins)
        assertEquals("", sync.state.value.lastError)
    }

    @Test
    fun `a cut-off cloud copy doesn't ask even with play on this device`() = runBlocking {
        setCoins(500L)
        sync.turnOn()
        cloudCopyCutOff()
        setCoins(800L)

        assertTrue(sync.sync(CloudSyncRepository.Trigger.PERIODIC))

        assertNull(sync.conflict.value)
        assertEquals(800L, json.decodeFromString<PlayerExport>(uploaded().slots.getValue(1)).coins)
    }

    @Test
    fun `a wiped device leaves a cut-off cloud copy alone and reports it`() = runBlocking {
        setCoins(500L)
        sync.turnOn()
        cloudCopyCutOff()
        val cutOff = server.data
        db.playerDao().upsert(playerRepo.getOrCreatePlayer().copy(coins = 0L, skillLevels = "{}", skillXp = "{}"))

        assertFalse(sync.sync(CloudSyncRepository.Trigger.FOREGROUND))

        assertEquals(2L, server.revision)
        assertTrue(cutOff.contentEquals(server.data))
        assertEquals(CloudSyncRepository.ERROR_CORRUPT, sync.state.value.lastError)
        assertTrue(CloudSyncRepository.needsAttention(sync.state.value))
    }
}
