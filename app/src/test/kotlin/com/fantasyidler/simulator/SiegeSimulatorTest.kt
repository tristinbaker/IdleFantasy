package com.fantasyidler.simulator

import com.fantasyidler.data.json.EnemyData
import com.fantasyidler.data.json.SiegeData
import com.fantasyidler.data.json.SpellData
import com.fantasyidler.data.json.TownBuildingData
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Town Sieges (2.2.0): the simulator, the shipped siege data, and the difficulty curve. */
class SiegeSimulatorTest {

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    private fun dataFile(name: String): File =
        listOf("src/main/assets/data/$name", "app/src/main/assets/data/$name")
            .map(::File).firstOrNull { it.exists() }
            ?: error("Could not locate asset $name from ${File(".").absolutePath}")

    private val data: SiegeData by lazy { json.decodeFromString(dataFile("siege.json").readText()) }
    private val enemies: Map<String, EnemyData> by lazy { json.decodeFromString(dataFile("enemies.json").readText()) }
    private val spells: Map<String, SpellData> by lazy { json.decodeFromString(dataFile("spells.json").readText()) }
    private val buildings: Map<String, TownBuildingData> by lazy { json.decodeFromString(dataFile("buildings.json").readText()) }

    /** A reference town: defense tiers, the player's levels and what's in stock. */
    private data class Town(
        val walls: Int, val barracks: Int, val archer: Int = 0, val cauldron: Int = 0, val pit: Int = 0, val mage: Int = 0,
        val level: Int, val arrow: String? = null, val rune: String? = null, val log: String? = null, val spike: String? = null,
        val food: Pair<String, Int>? = null, val repair: String? = null, val mercs: List<SiegeSimulator.Defender> = emptyList(),
        val stock: Int = 5_000,
    )

    private fun merc(tier: String): SiegeSimulator.Defender = when (tier) {
        "elite"    -> SiegeSimulator.Defender("elite", "merc", "melee", 195, 57, 95, 3_800)
        "seasoned" -> SiegeSimulator.Defender("seasoned", "merc", "melee", 122, 27, 65, 1_800)
        else       -> SiegeSimulator.Defender("cheap", "merc", "melee", 60, 11, 35, 1_000)
    }

    private fun setup(t: Town, threat: Int, seed: Long): SiegeSimulator.Setup {
        val wall = data.walls[t.walls - 1]
        val archer = data.archerTower.getOrNull(t.archer - 1)
        val mage = data.mageTower.getOrNull(t.mage - 1)
        val cauldron = data.oilCauldron.getOrNull(t.cauldron - 1)
        val pit = data.spikePit.getOrNull(t.pit - 1)
        val b = data.barracks[t.barracks]
        val melee = t.level
        val spell = t.rune?.let { r -> spells.values.filter { it.runeType == r && it.magicLevelRequired <= t.level }.maxBy { it.maxHit } }
        val garrison = t.mercs.take(b.slots).toMutableList()
        while (garrison.size < b.slots) garrison += SiegeSimulator.Defender(
            "guard", "guard", "melee", b.guardAttack + melee / 3, b.guardMaxHit + melee / 15, b.guardDefense + melee / 3, b.guardHp + melee * 3)
        val faction = SiegeSimulator.factionFor(data, threat)
        return SiegeSimulator.Setup(
            seed = seed, factionId = faction.id, threat = threat, warlord = SiegeSimulator.hasWarlord(threat),
            wallHp = wall.hp, repairsPerBreak = wall.repairsPerBreak,
            towerAttacks = archer?.attacks ?: 0, towerAccuracy = t.level + 8 + (archer?.accuracyBonus ?: 0),
            towerEffRanged = t.level + 8, towerStrength = archer?.strengthBonus ?: 0,
            mageAttacks = mage?.attacks ?: 0, mageAccuracy = t.level + 8 + (mage?.accuracyBonus ?: 0), spell = spell?.name,
            burnMult = cauldron?.damageMult ?: 1.0, pitTraps = pit?.traps ?: 0,
            arrows = t.arrow?.takeIf { archer != null }?.let { SiegeSimulator.Supply(it, ArrowStats.STRENGTH_BONUS.getValue(it), minOf(t.stock, archer!!.supplyCap)) },
            runes  = spell?.takeIf { mage != null }?.let { SiegeSimulator.Supply(it.runeType, it.maxHit, minOf(t.stock, mage!!.supplyCap), it.runeCost) },
            logs   = t.log?.takeIf { cauldron != null }?.let { SiegeSimulator.Supply(it, data.cauldronLogs.getValue(it), minOf(t.stock, cauldron!!.supplyCap), cauldron.logsPerPour) },
            spikes = t.spike?.takeIf { pit != null }?.let { SiegeSimulator.Supply(it, data.spikes.getValue(it), t.stock) },
            food   = t.food?.let { SiegeSimulator.Supply(it.first, it.second * data.foodHealMult, minOf(t.stock, b.foodCap)) },
            repair = t.repair?.let { SiegeSimulator.Supply(it, ((data.repairs.getValue(it)) * (1 + t.level / 100.0)).toInt(), t.stock) },
            garrison = garrison,
            mealsPerBreak = data.mealsPerBreak,
        )
    }

    private val starter = Town(walls = 1, barracks = 0, level = 20, repair = "plank")
    private val early = Town(walls = 1, barracks = 1, archer = 1, level = 35, arrow = "iron_arrow", food = "trout" to 7, repair = "oak_plank")
    private val mid = Town(walls = 2, barracks = 2, archer = 2, cauldron = 1, pit = 1, mage = 1, level = 60, arrow = "mithril_arrow",
        rune = "fire_rune", log = "maple_log", spike = "steel_spikes", food = "swordfish" to 14, repair = "stone_block", mercs = List(2) { merc("seasoned") })
    private val late = Town(walls = 3, barracks = 3, archer = 3, cauldron = 2, pit = 2, mage = 2, level = 80, arrow = "adamantite_arrow",
        rune = "death_rune", log = "yew_log", spike = "mithril_spikes", food = "shark" to 20, repair = "stone_block", mercs = List(3) { merc("seasoned") })
    private val maxed = Town(walls = 4, barracks = 3, archer = 3, cauldron = 3, pit = 2, mage = 3, level = 99, arrow = "runite_arrow",
        rune = "blood_rune", log = "redwood_log", spike = "runite_spikes", food = "shark" to 20, repair = "stone_block", mercs = List(3) { merc("elite") })

    private fun holdRate(t: Town, threat: Int, seeds: Int = 30): Double =
        (1..seeds).count { SiegeSimulator.simulate(setup(t, threat, it.toLong()), data, enemies).outcome.held }.toDouble() / seeds

    /** Highest threat this town holds at least half the time. */
    private fun natural(t: Town): Int {
        var threat = 1
        while (threat < 150 && holdRate(t, threat + 1, 20) >= 0.5) threat++
        return threat
    }

    @Test
    fun `siege data references real enemies, warlords and items`() {
        assertTrue(data.factions.isNotEmpty())
        assertEquals("factions start at threat 1", 1, data.factions.first().threatMin)
        assertEquals("factions climb in order", data.factions.map { it.threatMin }.sorted(), data.factions.map { it.threatMin })
        for (f in data.factions) {
            assertTrue(f.id, f.enemies.isNotEmpty() && f.enemies.all { it in enemies })
            assertTrue("${f.id} warlord", f.warlord in data.warlords)
        }
        // Every defense tier in siege.json has a building tier and vice versa.
        assertEquals(data.walls.size, buildings.getValue("siege_walls").tiers.size)
        assertEquals(data.barracks.size - 1, buildings.getValue("siege_barracks").tiers.size)
        assertEquals(data.archerTower.size, buildings.getValue("siege_archer_tower").tiers.size)
        assertEquals(data.oilCauldron.size, buildings.getValue("siege_oil_cauldron").tiers.size)
        assertEquals(data.spikePit.size, buildings.getValue("siege_spike_pit").tiers.size)
        assertEquals(data.mageTower.size, buildings.getValue("siege_mage_tower").tiers.size)
        for (b in buildings.values) assertEquals(b.key, b.key.startsWith("siege_"), b.isDefense)
    }

    @Test
    fun `a siege is reproducible and replays the same events`() {
        val s = setup(mid, 20, 42)
        val a = SiegeSimulator.simulate(s, data, enemies)
        val b = SiegeSimulator.simulate(s, data, enemies)
        assertEquals(a.outcome, b.outcome)
        assertEquals(a.frames, b.frames)
        val events = SiegeSimulator.events(s, data, enemies)
        assertTrue(events.first() is SiegeSimulator.WaveStart)
        assertEquals(a.outcome.held, (events.last() as SiegeSimulator.End).held)
        assertEquals(a.outcome.kills, events.count { it is SiegeSimulator.FoeDown })
    }

    @Test
    fun `supplies spent never exceed what the town had`() {
        for (threat in listOf(5, 25, 60)) {
            val s = setup(late.copy(stock = 40), threat, 7)
            val used = SiegeSimulator.simulate(s, data, enemies).outcome.used
            for (supply in listOfNotNull(s.arrows, s.runes, s.logs, s.food, s.spikes, s.repair)) {
                assertTrue("${supply.item} at threat $threat", (used[supply.item] ?: 0) <= supply.count)
            }
        }
    }

    @Test
    fun `a breach ends the siege and pays no chest`() {
        val run = SiegeSimulator.simulate(setup(starter, 40, 3), data, enemies)
        assertFalse(run.outcome.held)
        assertEquals(0, run.outcome.wallLeft)
        assertEquals(0L, run.outcome.chestCoins)
        assertTrue(run.frames.last().died)
    }

    @Test
    fun `warlords lead every fifth threat and can drop the warhound`() {
        assertTrue(SiegeSimulator.hasWarlord(5) && SiegeSimulator.hasWarlord(50) && !SiegeSimulator.hasWarlord(6))
        val waves = SiegeSimulator.buildWaves(setup(mid, 25, 1), data, enemies, kotlin.random.Random(1))
        assertEquals(1, waves.flatten().count { it.warlord })
        assertTrue(waves.last().any { it.warlord })
        assertEquals("warhound", data.warlordPet)
    }

    @Test
    fun `better towns hold higher threats`() {
        val towns = listOf("starter" to starter, "early" to early, "mid" to mid, "late" to late, "maxed" to maxed)
        val levels = towns.map { (name, t) -> name to natural(t) }
        println("natural threat: $levels")
        for ((name, t) in towns) {
            val threat = levels.first { it.first == name }.second
            val run = SiegeSimulator.simulate(setup(t, threat, 11), data, enemies)
            println("$name @ $threat: held=${run.outcome.held} minutes=${run.frames.size} wall=${run.outcome.wallLeft}/${run.outcome.wallMax} kills=${run.outcome.kills} used=${run.outcome.used}")
        }
        val n = levels.map { it.second }
        assertEquals("each step up holds more", n.sorted(), n)
        // The curve the factions and titles were laid out for (threat climbs 1 a day while held).
        val bands = mapOf("starter" to 4..12, "early" to 14..30, "mid" to 28..48, "late" to 50..80, "maxed" to 85..130)
        for ((name, threat) in levels) assertTrue("$name holds $threat", threat in bands.getValue(name))
        assertTrue("a fully built town can earn the top title", levels.last().second >= com.fantasyidler.repository.SiegeRepository.TITLES.last().first)
    }
}
