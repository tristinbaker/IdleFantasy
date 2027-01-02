package com.fantasyidler.data.model

import com.fantasyidler.data.json.DungeonAffix
import com.fantasyidler.data.json.DungeonData
import com.fantasyidler.data.json.EnemyData
import com.fantasyidler.data.json.EnemySpawn
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HardModeTest {

    private fun dungeon(quota: Int = 100, affix: DungeonAffix? = null) =
        DungeonData("hard_farm", "x", "", 85, 0.5, listOf(EnemySpawn("e", 1)), affix = affix, clearKills = quota)

    @Test fun `the ladder follows the main story's dungeon order`() {
        val story = listOf("farm") + MainStory.CHAPTERS.mapNotNull { it.dungeonKey }
        assertEquals(story.map { "hard_$it" }, HardMode.LADDER)
    }

    @Test fun `rung 1 is open and each later rung needs the previous Mark`() {
        val none = HardModeState()
        assertTrue(HardMode.isUnlocked(none, "hard_farm"))
        assertFalse(HardMode.isUnlocked(none, "hard_imp_cavern"))
        assertTrue(HardMode.isUnlocked(HardModeState(marks = setOf("hard_farm")), "hard_imp_cavern"))
        assertFalse(HardMode.isUnlocked(HardModeState(marks = setOf("hard_farm")), "hard_goblin_cave"))
        assertFalse(HardMode.isUnlocked(none, "farm"))
    }

    @Test fun `a clear needs survival and the kill quota`() {
        val d = dungeon(quota = 100)
        assertTrue(HardMode.isClear(d, died = false, kills = 100))
        assertFalse(HardMode.isClear(d, died = false, kills = 99))
        assertFalse(HardMode.isClear(d, died = true, kills = 500))
    }

    @Test fun `the 30th clear earns the Mark exactly once`() {
        val d = dungeon()
        var state = HardModeState()
        var marks = 0
        repeat(35) {
            val (s, r) = HardMode.record(state, d, died = false, kills = 150)
            state = s
            if (r.markEarned) marks++
            if (it == HardMode.MARK_CLEARS - 1) assertTrue(r.markEarned)
        }
        assertEquals(1, marks)
        assertEquals(35, state.clears["hard_farm"])
        assertEquals(setOf("hard_farm"), state.marks)
        assertEquals(150, state.bestKills["hard_farm"])
    }

    @Test fun `failed runs count as runs but not clears`() {
        val d = dungeon()
        val (s1, r1) = HardMode.record(HardModeState(), d, died = true, kills = 400)
        assertFalse(r1.cleared)
        val (s2, r2) = HardMode.record(s1, d, died = false, kills = 10)
        assertFalse(r2.cleared)
        assertEquals(2, s2.runs["hard_farm"])
        assertNull(s2.clears["hard_farm"])
        assertEquals(400, s2.bestKills["hard_farm"])
    }

    @Test fun `only Hellforged gets the day's immune style`() {
        val hell = dungeon(affix = DungeonAffix(DungeonAffix.HELLFORGED))
        val day = 20261223
        assertEquals(DungeonAffix.hellforgedStyleFor(day), HardMode.forStart(hell, day).affix?.immuneStyle)
        val venom = dungeon(affix = DungeonAffix(DungeonAffix.VENOM, magnitude = 0.5))
        assertEquals(venom, HardMode.forStart(venom, day))
        assertEquals(dungeon(), HardMode.forStart(dungeon(), day))
    }

    // ------------------------------------------------------------------
    // Shipped data
    // ------------------------------------------------------------------

    private val json = Json { ignoreUnknownKeys = true }
    private fun asset(name: String): File =
        listOf("src/main/assets/data/$name", "app/src/main/assets/data/$name").map(::File).first { it.exists() }
    private fun res(name: String): File =
        listOf("src/main/res/values/$name", "app/src/main/res/values/$name").map(::File).first { it.exists() }
    private val stringNames: Set<String> by lazy {
        val re = Regex("""<string name="([^"]+)"""")
        listOf("strings.xml", "strings_enemies.xml", "strings_items.xml").flatMap { f ->
            re.findAll(res(f).readText()).map { it.groupValues[1] }.toList()
        }.toSet()
    }
    private val hardDungeons: Map<String, DungeonData> by lazy {
        asset("dungeons_hard").listFiles()!!.filter { it.extension == "json" }
            .map { json.decodeFromString<DungeonData>(it.readText()) }.associateBy { it.name }
    }
    private val hardEnemies: Map<String, EnemyData> by lazy { json.decodeFromString(asset("enemies_hard.json").readText()) }

    @Test fun `every rung has data, an affix and a kill quota`() {
        assertEquals(HardMode.LADDER.toSet(), hardDungeons.keys)
        val known = setOf(DungeonAffix.STAMPEDE, DungeonAffix.HEXFIRE, DungeonAffix.AMBUSH, DungeonAffix.VENOM,
            DungeonAffix.CUTPURSE, DungeonAffix.RESTLESS, DungeonAffix.SHIELD_WALL, DungeonAffix.BLOODRAGE,
            DungeonAffix.SCORCHED, DungeonAffix.DRAGONFIRE, DungeonAffix.HELLFORGED, DungeonAffix.WARDED)
        val types = hardDungeons.values.map { assertNotNull(it.affix); it.affix!!.type }
        assertEquals(known, types.toSet())
        hardDungeons.values.forEach { assertTrue(it.name, it.clearKills > 0) }
    }

    @Test fun `every Hard enemy exists, Restless has risen forms, and nothing collides with normal content`() {
        val normalEnemies: Map<String, EnemyData> = json.decodeFromString(asset("enemies.json").readText())
        val normalDungeons = asset("dungeons").listFiles()!!.map { it.nameWithoutExtension }.toSet()
        for (d in hardDungeons.values) {
            for (spawn in d.enemySpawns) {
                assertTrue(spawn.enemy, spawn.enemy in hardEnemies)
                if (d.affix?.type == DungeonAffix.RESTLESS) assertTrue(spawn.enemy, "${spawn.enemy}_risen" in hardEnemies)
            }
        }
        assertTrue((hardEnemies.keys intersect normalEnemies.keys).isEmpty())
        assertTrue((hardDungeons.keys intersect normalDungeons).isEmpty())
    }

    @Test fun `every Hard dungeon, enemy, drop and affix has its English strings`() {
        for (d in hardDungeons.values) {
            assertTrue(d.name, "dungeon_${d.name}_name" in stringNames)
            assertTrue(d.name, "dungeon_${d.name}_desc" in stringNames)
            assertTrue(d.affix!!.type, "hard_affix_${d.affix!!.type}_name" in stringNames)
            assertTrue(d.affix!!.type, "hard_affix_${d.affix!!.type}_desc" in stringNames)
            d.rareDrops.forEach { assertTrue(it.item, "item_${it.item}_name" in stringNames) }
        }
        for ((key, e) in hardEnemies) {
            assertTrue(key, "enemy_${key}_name" in stringNames)
            e.dropTable.forEach { assertTrue(it.item, it.item == "coins" || "item_${it.item}_name" in stringNames) }
        }
    }

    // ------------------------------------------------------------------
    // Awakened bosses (Stage 3 data)
    // ------------------------------------------------------------------

    private val awakened: Map<String, com.fantasyidler.data.json.BossData> by lazy { json.decodeFromString(asset("raid_bosses_awakened.json").readText()) }
    private val normalBosses: Map<String, com.fantasyidler.data.json.BossData> by lazy { json.decodeFromString(asset("raid_bosses.json").readText()) }
    private val equipment: Map<String, com.fantasyidler.data.json.EquipmentData> by lazy { json.decodeFromString(asset("equipment.json").readText()) }
    private val pets: Map<String, com.fantasyidler.data.json.PetData> by lazy { json.decodeFromString(asset("pets.json").readText()) }

    @Test fun `every Awakened boss has data, mechanics and its Core and gem drops`() {
        assertEquals(HardMode.AWAKENED.map { it.awakenedKey }.toSet(), awakened.keys)
        assertTrue((awakened.keys intersect normalBosses.keys).isEmpty())
        for (aw in HardMode.AWAKENED) {
            assertTrue(aw.bossKey, aw.bossKey in normalBosses)
            val b = awakened.getValue(aw.awakenedKey)
            assertNotNull(b.awakened)
            assertEquals(1.0 / 400, b.rareDrops.single { it.item == aw.core }.chance, 1e-9)
            assertEquals(1.0 / 300, b.rareDrops.single { it.item == aw.gem }.chance, 1e-9)
        }
        assertEquals(1.0 / 200, awakened.getValue("awakened_king_black_dragon").rareDrops.single { it.item == "dragonbone_longbow" }.chance, 1e-9)
        val pet = awakened.getValue("awakened_void_sovereign").pet!!
        assertEquals(HardMode.NULLWING, pet.id)
        assertEquals(1.0 / 1000, pet.chance, 1e-9)
        assertEquals(setOf("ranged", "magic", null),
            awakened.values.map { it.awakened!!.weakStyle }.toSet())
    }

    @Test fun `Awakened items are their base item times their multiplier and everything has strings`() {
        for (aw in HardMode.AWAKENED) {
            val base = equipment.getValue(aw.baseItem)
            val up = equipment.getValue(aw.awakenedItem)
            val mult = when (aw.baseItem) { "amulet_of_fury", "gilded_platebody" -> 1.5; "void_reaver" -> 1.35; else -> 1.25 }
            assertEquals(aw.awakenedItem, Math.round(base.attackBonus * mult).toInt(), up.attackBonus)
            // The two-handed bow's defense stands in for a shield, so it's set rather than scaled.
            val def = if (aw.awakenedItem == "awakened_dragonbone_longbow") 250 else Math.round(base.defenseBonus * mult).toInt()
            assertEquals(aw.awakenedItem, def, up.defenseBonus)
            assertEquals(base.slot, up.slot)
            for (k in listOf(aw.effigy, aw.core, aw.gem, aw.baseItem, aw.awakenedItem)) assertTrue(k, "item_${k}_name" in stringNames)
            assertTrue(aw.awakenedKey, "boss_${aw.awakenedKey}_name" in stringNames)
            assertTrue(Tempering.canTemper(up))
        }
        assertEquals(115, equipment.getValue("dragonbone_longbow").rangedAttackBonus)
        assertEquals(90, equipment.getValue("dragonbone_longbow").rangedStrengthBonus)
        assertEquals(HardMode.AWAKENED.map { it.gem }.toSet(), HardMode.GEMS.map { it.key }.toSet())
    }

    @Test fun `Nullwing is a mythic arena pet with the best base stats and its strings`() {
        val n = pets.getValue(HardMode.NULLWING)
        assertEquals("mythic", n.rarity)
        val others = pets.values.filter { it.id != HardMode.NULLWING }
        assertTrue(others.all { it.baseAttack + it.baseDefense + it.baseHp < n.baseAttack + n.baseDefense + n.baseHp })
        for (suffix in listOf("name", "desc", "source", "lore", "stage2_name", "stage3_name"))
            assertTrue(suffix, "pet_nullwing_$suffix" in stringNames)
    }

    @Test fun `a gem adds its flat bonus to the piece`() {
        val plate = equipment.getValue("guardian_platebody")
        assertEquals(plate.defenseBonus + 15, HardMode.withGem(plate, "tanzanite").defenseBonus)
        assertEquals(plate.attackBonus + 6, HardMode.withGem(plate, "jade").attackBonus)
        assertEquals(plate, HardMode.withGem(plate, "opal"))
        assertEquals(plate, HardMode.withGem(plate, null))
    }

    /** Runs [outcomes] (true = clear, false = death) through [HardMode.record] from [start]. */
    private fun batch(start: HardModeState, outcomes: List<Boolean>, d: DungeonData = dungeon()): List<HardMode.RunResult> {
        var state = start
        return outcomes.map { clear ->
            val (s, r) = HardMode.record(state, d, died = !clear, kills = if (clear) 150 else 10)
            state = s
            r
        }
    }

    @Test fun `a batch crossing the Mark writes only the Mark line`() {
        val runs = batch(HardModeState(clears = mapOf("hard_farm" to 25)), List(10) { true })
        val summary = HardMode.summarize(runs).single()
        assertTrue(summary.markEarned)
        assertNull(summary.clears)
        assertEquals(0, summary.deaths)
        assertEquals(0, summary.shortRuns)
    }

    @Test fun `clears on an already marked dungeon write nothing`() {
        val marked = HardModeState(clears = mapOf("hard_farm" to 30), marks = setOf("hard_farm"))
        val summary = HardMode.summarize(batch(marked, List(10) { true })).single()
        assertFalse(summary.markEarned)
        assertNull(summary.clears)
        assertEquals(0, summary.deaths)
    }

    @Test fun `mixed clears and deaths fold into one progress and one death count`() {
        val runs = batch(HardModeState(clears = mapOf("hard_farm" to 3)), listOf(true, false, true, false, false))
        val summary = HardMode.summarize(runs).single()
        assertEquals(5, summary.clears)
        assertEquals(3, summary.deaths)
        assertEquals(0, summary.shortRuns)
    }

    @Test fun `short runs count separately from deaths and keep the lone run's kills`() {
        val d = dungeon()
        val (s1, short) = HardMode.record(HardModeState(), d, died = false, kills = 40)
        val one = HardMode.summarize(listOf(short)).single()
        assertEquals(1, one.shortRuns)
        assertEquals(40, one.shortKills)
        assertEquals(100, one.quota)
        val (_, short2) = HardMode.record(s1, d, died = false, kills = 60)
        assertEquals(2, HardMode.summarize(listOf(short, short2)).single().shortRuns)
    }

    @Test fun `two dungeons in one batch stay separate in first-seen order`() {
        val other = DungeonData("hard_imp_cavern", "x", "", 85, 0.5, listOf(EnemySpawn("e", 1)), clearKills = 100)
        val a = batch(HardModeState(), listOf(true))
        val b = batch(HardModeState(), listOf(true, true), other)
        val summary = HardMode.summarize(b + a)
        assertEquals(listOf("hard_imp_cavern", "hard_farm"), summary.map { it.dungeonKey })
        assertEquals(listOf(2, 1), summary.map { it.clears })
    }
}
