package com.fantasyidler.data.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HatsTest {
    private val summit = 1000

    @Test fun `before the picker is used the old crown switch decides`() {
        val none = HatsState()
        assertEquals(Hats.TOWER, Hats.worn(none, PlayerFlags(towerBestFloor = summit, showCrown = true)))
        assertNull(Hats.worn(none, PlayerFlags(towerBestFloor = summit, showCrown = false)))
        assertNull(Hats.worn(none, PlayerFlags(towerBestFloor = summit - 1, showCrown = true)))
    }

    @Test fun `a picked hat wins, and bare is a real choice`() {
        val flags = PlayerFlags(towerBestFloor = summit, showCrown = true)
        assertEquals(Hats.SANTA, Hats.worn(HatsState(equipped = Hats.SANTA, chosen = true), flags))
        assertNull(Hats.worn(HatsState(equipped = null, chosen = true), flags))
    }

    @Test fun `a hat that isn't owned is never worn`() {
        val flags = PlayerFlags(towerBestFloor = 10)
        assertNull(Hats.worn(HatsState(equipped = "crown_balrog", chosen = true), flags))
        assertNull(Hats.worn(HatsState(equipped = Hats.TOWER, chosen = true), flags))
        assertEquals("crown_balrog", Hats.worn(HatsState(owned = setOf("crown_balrog"), equipped = "crown_balrog", chosen = true), flags))
    }

    @Test fun `the Tower Crown stays out of the picker until floor 1000, crowns show unowned`() {
        val low = Hats.pickerOptions(HatsState(), summit - 1)
        assertFalse(low.any { it.first.id == Hats.TOWER })
        assertTrue(low.first { it.first.id == Hats.SANTA }.second)
        assertFalse(low.first { it.first.id == "crown_kurzul" }.second)
        assertTrue(Hats.pickerOptions(HatsState(), summit).first { it.first.id == Hats.TOWER }.second)
    }

    @Test fun `every regular boss but Last Elder and every Awakened boss has a crown at its own rate`() {
        val f = listOf("src/main/assets/data/raid_bosses.json", "app/src/main/assets/data/raid_bosses.json").map(::File).first { it.exists() }
        val bosses = Json.parseToJsonElement(f.readText()).let { (it as kotlinx.serialization.json.JsonObject).keys }
        for (key in bosses - "last_elder") assertEquals(key, Hats.BOSS_CROWN_CHANCE, Hats.crownDrop(key)!!.second, 0.0)
        assertNull(Hats.crownDrop("last_elder"))
        for (aw in HardMode.AWAKENED) {
            val (def, chance) = Hats.crownDrop(aw.awakenedKey)!!
            assertEquals("crown_awakened_${aw.bossKey}", def.id)
            assertEquals(Hats.AWAKENED_CROWN_CHANCE, chance, 0.0)
        }
    }

    @Test fun `every hat sprite ships`() {
        val assets = listOf("src/main/assets", "app/src/main/assets").map(::File).first { it.exists() }
        for (def in Hats.ALL) assertTrue(def.sprite, File(assets, def.sprite).exists())
        assertEquals(Hats.ALL.size, Hats.ALL.map { it.id }.toSet().size)
    }
}
