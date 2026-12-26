package com.fantasyidler.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fantasyidler.data.db.AppDatabase
import com.fantasyidler.data.model.FarmingPatch
import com.fantasyidler.data.model.FeatureState
import com.fantasyidler.data.model.OwnedPet
import com.fantasyidler.data.model.PlayerExport
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.data.model.Tempering
import com.fantasyidler.data.model.QuestProgress
import com.fantasyidler.data.model.SkillSession
import com.fantasyidler.data.model.SkillSessionExport
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import javax.inject.Provider

@RunWith(AndroidJUnit4::class)
@Config(manifest = Config.NONE, sdk = [34])
class SaveRoundTripTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var json: Json
    private lateinit var gameData: GameDataRepository
    private lateinit var playerRepo: PlayerRepository
    private lateinit var sessionRepo: SessionRepository
    private lateinit var saveSlotRepo: SaveSlotRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        json = Json { ignoreUnknownKeys = true }
        gameData = GameDataRepository(context, json)
        val dailyQuestRepo = DailyQuestRepository(gameData)
        val weeklyQuestRepo = WeeklyQuestRepository(gameData)
        val boostRepo = BoostRepository(gameData)
        val buffNotifScheduler = BuffNotificationScheduler(context)
        playerRepo = PlayerRepository(
            db.playerDao(),
            db.questProgressDao(),
            db.farmingPatchDao(),
            json,
            dailyQuestRepo,
            weeklyQuestRepo,
            buffNotifScheduler,
            gameData,
            boostRepo,
            db,
        )
        sessionRepo = SessionRepository(db.skillSessionDao(), context, json, gameData, db.playerDao(), playerRepo, StoryRepository(playerRepo))
        val backupScheduler = BackupScheduler(context, sessionRepo, GlobalStateRepository(db.globalStateDao()))
        val questRepo = QuestRepository(db.questProgressDao(), gameData)
        val globalStateRepo = GlobalStateRepository(db.globalStateDao())
        val townRepo = TownRepository(gameData, playerRepo, questRepo, boostRepo)
        val mercRepo = MercenaryRepository(playerRepo, gameData)
        val queuedSessionStarter = QueuedSessionStarter(
            boostRepo, context, playerRepo, sessionRepo, townRepo, gameData, mercRepo, BlueprintRepository(playerRepo, sessionRepo, gameData, boostRepo, townRepo, json), json,
        )
        val workerStarter = WorkerQueuedSessionStarter(boostRepo, playerRepo, sessionRepo, gameData, BlueprintRepository(playerRepo, sessionRepo, gameData, boostRepo, townRepo, json), json)
        val seasonalEventRepo = SeasonalEventRepository(playerRepo, gameData, dailyQuestRepo, context)
        val farmingRepo = FarmingRepository(
            context, db, db.farmingPatchDao(), playerRepo, gameData,
            seasonalEventRepo, globalStateRepo, json, boostRepo,
        )
        val guildRepo = GuildRepository(playerRepo, db.questProgressDao(), gameData, Provider { townRepo })
        saveSlotRepo = SaveSlotRepository(
            context, playerRepo, sessionRepo, questRepo, farmingRepo, guildRepo,
            globalStateRepo, queuedSessionStarter, workerStarter, backupScheduler,
            buffNotifScheduler, json, PetArenaRepository(playerRepo, sessionRepo, gameData, json),
            SiegeRepository(playerRepo, sessionRepo, gameData, MercenaryRepository(playerRepo, gameData), SiegeAlarmScheduler(context), json),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun seedCharacter(now: Long) {
        db.playerDao().upsert(
            playerRepo.getOrCreatePlayer().copy(
                skillLevels = """{"mining":42,"fishing":17}""",
                skillXp = """{"mining":123456,"fishing":4321}""",
                inventory = """{"iron_ore":99,"raw_shrimp":7,"bronze_pickaxe":1}""",
                equipped = """{"head":"bronze_helm","weapon_atk":null}""",
                pets = """[{"id":"rock_golem","boost_percent":5}]""",
                coins = 777_777L,
                flags = json.encodeToString<PlayerFlags>(PlayerFlags(currentHp = 66, foodEatThresholdPct = 77)),
            )
        )
        db.questProgressDao().upsert(QuestProgress("sheep_shearer", progress = 3))
        db.questProgressDao().upsert(
            QuestProgress("cooks_assistant", progress = 1, completed = true, completedAt = now)
        )
        db.farmingPatchDao().upsert(FarmingPatch(patchNumber = 0, cropType = "guam_seed", plantedAt = now))
        db.farmingPatchDao().upsert(FarmingPatch(patchNumber = 2))
        sessionRepo.insertSession(
            SkillSession(
                sessionId = "completed_main",
                skillName = "woodcutting",
                startedAt = now - 7_200_000L,
                endsAt = now - 3_600_000L,
                frames = """[{"i":1}]""",
                completed = true,
                activityKey = "oak_tree",
                levelAtStart = 40,
            )
        )
        sessionRepo.insertSession(
            SkillSession(
                sessionId = "active_main",
                skillName = "mining",
                startedAt = now,
                endsAt = now + 3_600_000L,
                frames = """[{"i":2}]""",
                completed = false,
                activityKey = "iron_ore",
            )
        )
        sessionRepo.insertSession(
            SkillSession(
                sessionId = "completed_worker1",
                skillName = "fishing",
                startedAt = now - 3_000_000L,
                endsAt = now - 600_000L,
                frames = "[]",
                completed = true,
                activityKey = "raw_shrimp",
                isWorkerSession = true,
                efficiencyMultiplier = 1.25f,
                workerSlot = 1,
            )
        )
        sessionRepo.insertSession(
            SkillSession(
                sessionId = "active_worker2",
                skillName = "mining",
                startedAt = now,
                endsAt = now + 1_800_000L,
                frames = "[]",
                completed = false,
                activityKey = "coal_ore",
                isWorkerSession = true,
                efficiencyMultiplier = 1.5f,
                workerSlot = 2,
            )
        )
    }

    @Test
    fun `export wipe then frozen import restores player quests patches and shifts session end times`() = runBlocking {
        val now = System.currentTimeMillis()
        seedCharacter(now)

        val exported = saveSlotRepo.exportFullSave()
        val parsed = json.decodeFromString<PlayerExport>(exported)
        assertEquals(4, parsed.sessions.size)
        assertEquals(777_777L, parsed.coins)

        playerRepo.resetProgression()
        db.questProgressDao().deleteAll()
        db.farmingPatchDao().clearAll()
        sessionRepo.deleteAllSessions()
        sessionRepo.deleteAllWorkerSessions()
        assertEquals(0L, playerRepo.getOrCreatePlayer().coins)
        assertTrue(db.questProgressDao().getAllProgress().isEmpty())
        assertTrue(db.farmingPatchDao().getAllPatches().all { it.cropType == null && it.plantedAt == null })

        val beforeImport = System.currentTimeMillis()
        val ironmanDemoted = saveSlotRepo.importFullSave(exported, freezeSessionTimers = true)
        val afterImport = System.currentTimeMillis()

        assertFalse(ironmanDemoted)

        val player = playerRepo.getOrCreatePlayer()
        assertEquals("""{"mining":42,"fishing":17}""", player.skillLevels)
        assertEquals("""{"mining":123456,"fishing":4321}""", player.skillXp)
        assertEquals("""{"iron_ore":99,"raw_shrimp":7,"bronze_pickaxe":1}""", player.inventory)
        assertEquals("""{"head":"bronze_helm","weapon_atk":null}""", player.equipped)
        assertEquals(listOf(OwnedPet("rock_golem", 5)), json.decodeFromString<List<OwnedPet>>(player.pets))
        assertEquals(777_777L, player.coins)
        val restoredFlags = json.decodeFromString<PlayerFlags>(player.flags)
        assertEquals(66, restoredFlags.currentHp)
        assertEquals(77, restoredFlags.foodEatThresholdPct)

        val expectedQuests = listOf(
            QuestProgress("cooks_assistant", progress = 1, completed = true, completedAt = now),
            QuestProgress("sheep_shearer", progress = 3),
        ).sortedBy { it.questId }
        assertEquals(expectedQuests, db.questProgressDao().getAllProgress().sortedBy { it.questId })

        val expectedPatches = listOf(
            FarmingPatch(patchNumber = 0, cropType = "guam_seed", plantedAt = now),
            FarmingPatch(patchNumber = 2),
        ).sortedBy { it.patchNumber }
        assertEquals(expectedPatches, db.farmingPatchDao().getAllPatches().sortedBy { it.patchNumber })

        val importedById = buildMap<String, SkillSession> {
            sessionRepo.getActiveSession()?.let { put(it.sessionId, it) }
            sessionRepo.getAllCompletedSessions().forEach { put(it.sessionId, it) }
            for (slot in 1..2) {
                sessionRepo.getActiveWorkerSession(slot)?.let { put(it.sessionId, it) }
                sessionRepo.getAllCompletedWorkerSessions(slot)?.forEach { put(it.sessionId, it) }
            }
        }
        assertEquals(parsed.sessions.map { it.sessionId }.toSet(), importedById.keys)

        for (exportedSession in parsed.sessions) {
            val restored = importedById.getValue(exportedSession.sessionId)
            assertSameExceptEndsAt(exportedSession, restored)
            if (exportedSession.completed) {
                assertEquals(exportedSession.endsAt, restored.endsAt)
            } else {
                val remainingMs = exportedSession.endsAt - parsed.exportedAt
                assertTrue(remainingMs > 0L)
                val shiftedLow = beforeImport + remainingMs
                val shiftedHigh = afterImport + remainingMs
                assertTrue(restored.endsAt in shiftedLow..shiftedHigh)
            }
        }
    }

    private fun assertSameExceptEndsAt(expected: SkillSessionExport, actual: SkillSession) {
        assertEquals(expected.skillName, actual.skillName)
        assertEquals(expected.activityKey, actual.activityKey)
        assertEquals(expected.startedAt, actual.startedAt)
        assertEquals(expected.frames, actual.frames)
        assertEquals(expected.completed, actual.completed)
        assertEquals(expected.isWorkerSession, actual.isWorkerSession)
        assertEquals(expected.efficiencyMultiplier, actual.efficiencyMultiplier)
        assertEquals(expected.workerSlot, actual.workerSlot)
    }

    // ------------------------------------------------------------------
    // Player.featureState (per-feature state that replaced growing PlayerFlags)
    // ------------------------------------------------------------------

    private val demoSerializer = MapSerializer(String.serializer(), Int.serializer())

    private suspend fun writeDemoFeature(value: Map<String, Int>) {
        assertTrue(playerRepo.updateFeature("demo", demoSerializer, emptyMap()) { value })
    }

    private suspend fun demoFeature(): Map<String, Int> = playerRepo.getFeature("demo", demoSerializer, emptyMap())

    /** The export JSON with feature_state removed, as an app version from before it would write it. */
    private fun withoutFeatureState(exported: String): String {
        val root = json.parseToJsonElement(exported).jsonObject
        return json.encodeToString(JsonObject.serializer(), JsonObject(root - "feature_state"))
    }

    @Test
    fun `feature state survives export, wipe and import`() = runBlocking {
        seedCharacter(System.currentTimeMillis())
        writeDemoFeature(mapOf("clears" to 7))
        val exported = saveSlotRepo.exportFullSave()

        playerRepo.resetProgression()
        assertEquals(FeatureState.EMPTY, playerRepo.getOrCreatePlayer().featureState)

        saveSlotRepo.importFullSave(exported, freezeSessionTimers = true)
        assertEquals(mapOf("clears" to 7), demoFeature())
    }

    @Test
    fun `a save from before feature state imports with it empty`() = runBlocking {
        seedCharacter(System.currentTimeMillis())
        val legacy = withoutFeatureState(saveSlotRepo.exportFullSave())
        writeDemoFeature(mapOf("clears" to 1))

        saveSlotRepo.importFullSave(legacy, freezeSessionTimers = true)
        val player = playerRepo.getOrCreatePlayer()
        assertEquals(FeatureState.EMPTY, player.featureState)
        assertEquals(777_777L, player.coins)
    }

    @Test
    fun `an ironman save signed before feature state existed still verifies`() = runBlocking {
        playerRepo.resetProgression(ironman = true)
        val legacy = withoutFeatureState(saveSlotRepo.exportFullSave())
        assertFalse(saveSlotRepo.importFullSave(legacy, freezeSessionTimers = true))
        assertTrue(json.decodeFromString<PlayerFlags>(playerRepo.getOrCreatePlayer().flags).ironman)
    }

    @Test
    fun `an ironman save with feature state verifies and editing that state demotes it`() = runBlocking {
        playerRepo.resetProgression(ironman = true)
        writeDemoFeature(mapOf("clears" to 3))
        val exported = saveSlotRepo.exportFullSave()

        assertFalse(saveSlotRepo.importFullSave(exported, freezeSessionTimers = true))
        assertEquals(mapOf("clears" to 3), demoFeature())

        val root = json.parseToJsonElement(exported).jsonObject
        val tampered = json.encodeToString(JsonObject.serializer(),
            JsonObject(root + ("feature_state" to JsonPrimitive("{\"demo\":{\"clears\":99}}"))))
        assertTrue(saveSlotRepo.importFullSave(tampered, freezeSessionTimers = true))
        assertFalse(json.decodeFromString<PlayerFlags>(playerRepo.getOrCreatePlayer().flags).ironman)
    }

    @Test
    fun `feature state follows its character through a slot switch`() = runBlocking {
        seedCharacter(System.currentTimeMillis())
        writeDemoFeature(mapOf("clears" to 5))

        saveSlotRepo.switchTo(2)
        assertEquals(FeatureState.EMPTY, playerRepo.getOrCreatePlayer().featureState)
        assertFalse(saveSlotRepo.switchTo(1))
        assertEquals(mapOf("clears" to 5), demoFeature())
    }

    @Test
    fun `Hard Mode clears and Marks record through the repository and survive export and import`() = runBlocking {
        val rung1 = com.fantasyidler.data.model.HardMode.LADDER.first()
        repeat(com.fantasyidler.data.model.HardMode.MARK_CLEARS) { playerRepo.recordHardRun(rung1, died = false, kills = 100_000) }
        assertEquals(null, playerRepo.recordHardRun("farm", died = false, kills = 5))
        val before = playerRepo.getHardModeState()
        assertTrue(rung1 in before.marks)
        val exported = saveSlotRepo.exportFullSave()
        playerRepo.resetProgression()
        assertTrue(playerRepo.getHardModeState().marks.isEmpty())
        saveSlotRepo.importFullSave(exported, freezeSessionTimers = true)
        assertEquals(before, playerRepo.getHardModeState())
    }

    @Test
    fun `Tempering spends the right stone, raises live stats, stops at III and survives export`() = runBlocking {
        val key = "guardian_platebody"
        val baseDef = gameData.baseEquipment.getValue(key).defenseBonus
        db.playerDao().upsert(playerRepo.getOrCreatePlayer().copy(inventory = """{"$key":1,"cinder_whetstone":1,"forgefire_whetstone":2}"""))
        assertEquals(PlayerRepository.TemperResult.NOT_OWNED, playerRepo.temperItem("void_reaver"))
        assertEquals(PlayerRepository.TemperResult.NOT_TEMPERABLE, playerRepo.temperItem("heirloom_blade"))
        assertEquals(PlayerRepository.TemperResult.TEMPERED, playerRepo.temperItem(key))
        assertEquals(PlayerRepository.TemperResult.TEMPERED, playerRepo.temperItem(key))
        // Tier II -> III needs a Starsteel Whetstone; the spare Forgefire one doesn't count.
        assertEquals(PlayerRepository.TemperResult.NO_STONE, playerRepo.temperItem(key))
        assertEquals(2, playerRepo.getHardModeState().tempers[key])
        val inv: Map<String, Int> = json.decodeFromString(playerRepo.getOrCreatePlayer().inventory)
        assertEquals(null, inv["cinder_whetstone"])
        assertEquals(1, inv["forgefire_whetstone"])

        playerRepo.syncEnchantOverlay()
        assertEquals(kotlin.math.round(baseDef * 1.2).toInt(), gameData.equipment.getValue(key).defenseBonus)

        db.playerDao().upsert(playerRepo.getOrCreatePlayer().copy(inventory = """{"$key":1,"starsteel_whetstone":3}"""))
        assertEquals(PlayerRepository.TemperResult.TEMPERED, playerRepo.temperItem(key))
        assertEquals(PlayerRepository.TemperResult.MAXED, playerRepo.temperItem(key))

        val exported = saveSlotRepo.exportFullSave()
        playerRepo.resetProgression()
        saveSlotRepo.importFullSave(exported, freezeSessionTimers = true)
        assertEquals(3, playerRepo.getHardModeState().tempers[key])
    }

    private suspend fun setInventory(inv: String, equipped: String? = null) {
        val p = playerRepo.getOrCreatePlayer()
        db.playerDao().upsert(p.copy(inventory = inv, equipped = equipped ?: p.equipped))
    }
    private suspend fun inventory(): Map<String, Int> = json.decodeFromString(playerRepo.getOrCreatePlayer().inventory)

    @Test
    fun `an Awakened fight costs one Effigy and normal bosses cost nothing`() = runBlocking {
        setInventory("""{"dragon_effigy":1}""")
        assertTrue(playerRepo.consumeEffigy("awakened_king_black_dragon"))
        assertFalse(playerRepo.consumeEffigy("awakened_king_black_dragon"))
        assertEquals(null, inventory()["dragon_effigy"])
        assertTrue(playerRepo.consumeEffigy("king_black_dragon"))
    }

    @Test
    fun `awakening spends a Core and the unique, and a worn unique becomes the Awakened one`() = runBlocking {
        val aw = com.fantasyidler.data.model.HardMode.awakenedFor("balrog")!!
        setInventory("""{"ember_core":1}""", equipped = """{"weapon_atk":"balrog_whip"}""")
        assertFalse(playerRepo.awakenItem(aw))
        setInventory("""{"ember_core":1,"balrog_whip":1}""", equipped = """{"weapon_atk":"balrog_whip"}""")
        assertTrue(playerRepo.awakenItem(aw))
        assertEquals(mapOf("awakened_balrog_whip" to 1), inventory())
        assertEquals("awakened_balrog_whip", playerRepo.getEquipped()["weapon_atk"])
    }

    @Test
    fun `sockets need Tempered III, swap gems back, and gems reach live stats and HP`() = runBlocking {
        val key = "guardian_platebody"
        setInventory("""{"$key":1,"tanzanite":1,"opal":1,"cinder_whetstone":1,"forgefire_whetstone":1,"starsteel_whetstone":1}""",
            equipped = """{"body":"$key"}""")
        assertEquals(PlayerRepository.SocketResult.NOT_TEMPERED_III, playerRepo.socketGem(key, "tanzanite"))
        repeat(3) { assertEquals(PlayerRepository.TemperResult.TEMPERED, playerRepo.temperItem(key)) }
        assertEquals(PlayerRepository.SocketResult.NO_GEM, playerRepo.socketGem(key, "jade"))
        assertEquals(PlayerRepository.SocketResult.DONE, playerRepo.socketGem(key, "tanzanite"))
        playerRepo.syncEnchantOverlay()
        val tempered = Tempering.applyToItem(gameData.baseEquipment.getValue(key), 3).defenseBonus
        assertEquals(tempered + 15, gameData.equipment.getValue(key).defenseBonus)

        assertEquals(PlayerRepository.SocketResult.DONE, playerRepo.socketGem(key, "opal"))
        assertEquals(1, inventory()["tanzanite"])
        assertEquals(null, inventory()["opal"])
        playerRepo.syncEnchantOverlay()
        assertEquals(tempered, gameData.equipment.getValue(key).defenseBonus)
        assertEquals(2, gameData.activeEnchants.hpLevels)

        assertEquals(PlayerRepository.SocketResult.DONE, playerRepo.socketGem(key, null))
        assertEquals(1, inventory()["opal"])
        assertEquals(emptyMap<String, String>(), playerRepo.getHardModeState().sockets)
    }

    @Test
    fun `Nullwing shortens player sessions only, and never for ironmen`() = runBlocking {
        val boostRepo = BoostRepository(gameData)
        db.playerDao().upsert(playerRepo.getOrCreatePlayer().copy(pets = """[{"id":"nullwing","boost_percent":0}]"""))
        playerRepo.syncEnchantOverlay()
        assertEquals(1.0, gameData.petSessionMinutesOff, 1e-9)
        val flags = playerRepo.getFlags()
        assertEquals(1.0, boostRepo.sessionFloorReductionMin(flags), 1e-9)
        assertEquals(0.0, boostRepo.sessionFloorReductionMin(flags, includePets = false), 1e-9)
        assertEquals(0.0, boostRepo.sessionFloorReductionMin(flags.copy(ironman = true)), 1e-9)
        // At max agility a 1-minute Nullwing takes a session from 40 to 39 minutes.
        assertEquals(39 * 60_000L, com.fantasyidler.simulator.SkillSimulator.sessionDurationMs(99, 1.0))
        assertEquals(28 * 60_000L, com.fantasyidler.simulator.SkillSimulator.sessionDurationMs(99, 12.0))
        assertEquals(28 * 60_000L, com.fantasyidler.simulator.SkillSimulator.sessionDurationMs(99, 20.0))
    }
}
