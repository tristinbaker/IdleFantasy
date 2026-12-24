package com.fantasyidler.data.model

import com.fantasyidler.data.json.EquipmentData
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.roundToInt

class TemperingTest {
    private val equipment: Map<String, EquipmentData> by lazy {
        val f = listOf("src/main/assets/data/equipment.json", "app/src/main/assets/data/equipment.json").map(::File).first { it.exists() }
        Json { ignoreUnknownKeys = true }.decodeFromString(f.readText())
    }

    @Test fun `weapons and armor can be Tempered, tools heirlooms Elder gear and the signet can't`() {
        assertTrue(Tempering.canTemper(equipment.getValue("void_reaver")))
        assertTrue(Tempering.canTemper(equipment.getValue("guardian_platebody")))
        assertFalse(Tempering.canTemper(equipment.getValue("bronze_pickaxe")))
        assertFalse(Tempering.canTemper(equipment.getValue("heirloom_blade")))
        assertFalse(Tempering.canTemper(equipment.getValue("elder_platebody")))
        assertFalse(Tempering.canTemper(equipment.getValue("ancient_signet")))
    }

    @Test fun `each tier adds 10 percent to the item's own combat bonuses`() {
        val plate = equipment.getValue("guardian_platebody")
        assertEquals((plate.defenseBonus * 1.3).roundToInt(), Tempering.applyToItem(plate, 3).defenseBonus)
        assertEquals((plate.strengthBonus * 1.1).roundToInt(), Tempering.applyToItem(plate, 1).strengthBonus)
        assertSame(plate, Tempering.applyToItem(plate, 0))
        assertEquals(Tempering.applyToItem(plate, 3), Tempering.applyToItem(plate, 9))
    }

    @Test fun `ranged and magic damage Temper at their own scales`() {
        val bow = equipment.getValue("elven_longbow")
        val staff = equipment.getValue("trident_of_the_seas")
        val rangedMult = Enchanting.scaledDamageMult(1.3, Enchanting.TEMPER_RANGED_DAMAGE_SCALE)
        val magicMult = Enchanting.scaledDamageMult(1.3, Enchanting.TEMPER_MAGIC_DAMAGE_SCALE)
        assertEquals((bow.rangedStrengthBonus!! * rangedMult).roundToInt(), Tempering.applyToItem(bow, 3).rangedStrengthBonus)
        assertEquals((bow.rangedAttackBonus!! * 1.3).roundToInt(), Tempering.applyToItem(bow, 3).rangedAttackBonus)
        assertEquals((staff.magicDamageBonus!! * magicMult).roundToInt(), Tempering.applyToItem(staff, 3).magicDamageBonus)
    }

    @Test fun `applyAll ignores items that can't be Tempered`() {
        val out = Tempering.applyAll(equipment, mapOf("heirloom_blade" to 3, "guardian_platebody" to 2, "no_such_item" to 1))
        assertSame(equipment.getValue("heirloom_blade"), out.getValue("heirloom_blade"))
        assertEquals(Tempering.applyToItem(equipment.getValue("guardian_platebody"), 2), out.getValue("guardian_platebody"))
    }

    @Test fun `enchants multiply the Tempered stats`() {
        val plate = equipment.getValue("guardian_platebody")
        val defense20 = mapOf("guardian_platebody" to listOf(EnchantLine(EnchantEffect.DEFENSE.key, "mythic", 20, 1f)))
        val both = Enchanting.applyAll(Tempering.applyAll(equipment, mapOf("guardian_platebody" to 3)), defense20)
        val tempered = (plate.defenseBonus * 1.3).roundToInt()
        assertEquals((tempered * 1.2).roundToInt(), both.getValue("guardian_platebody").defenseBonus)
    }

    @Test fun `the next tier's stone is the one for that tier`() {
        assertEquals("cinder_whetstone", Tempering.stoneForNext(0))
        assertEquals("forgefire_whetstone", Tempering.stoneForNext(1))
        assertEquals("starsteel_whetstone", Tempering.stoneForNext(2))
        assertEquals(null, Tempering.stoneForNext(3))
    }
}
