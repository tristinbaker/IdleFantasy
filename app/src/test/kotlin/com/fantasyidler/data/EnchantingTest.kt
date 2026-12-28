package com.fantasyidler.data

import com.fantasyidler.data.json.EquipmentData
import com.fantasyidler.data.model.EnchantEffect
import com.fantasyidler.data.model.EnchantLine
import com.fantasyidler.data.model.EnchantTier
import com.fantasyidler.data.model.Enchanting
import com.fantasyidler.data.model.EquipSlot
import com.fantasyidler.data.model.Skills
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnchantingTest {

    private val whip = EquipmentData(name = "balrog_whip", displayName = "Whip", slot = EquipSlot.WEAPON, combatStyle = "attack", attackBonus = 85, strengthBonus = 95)
    private val bow = EquipmentData(name = "elven_longbow", displayName = "Bow", slot = EquipSlot.WEAPON, combatStyle = "ranged", rangedAttackBonus = 100)
    private val body = EquipmentData(name = "guardian_platebody", displayName = "Body", slot = EquipSlot.BODY, attackBonus = 9, strengthBonus = 13, defenseBonus = 325)
    private val pick = EquipmentData(name = "dragon_pickaxe", displayName = "Pick", slot = EquipSlot.PICKAXE, miningEfficiency = 2.0f)
    private val elderBody = body.copy(name = "elder_platebody")
    private val heirloom = whip.copy(name = "heirloom_blade", heirloomSkill = Skills.ATTACK)

    @Test fun empoweredRaisesToolEfficiency() {
        val hook = EquipmentData(name = "divine_grappling_hook", displayName = "Hook", slot = EquipSlot.GRAPPLING_HOOK, agilityEfficiency = 3.5f)
        val empowered = Enchanting.applyToItem(hook, listOf(EnchantLine(EnchantEffect.EMPOWERED.key, "legendary", 30, 0.5f)))
        assertEquals(4.55f, empowered.agilityEfficiency!!, 0.0001f)
    }

    @Test fun onlyEmpoweredRaisesCapeXpBonus() {
        val cape = EquipmentData(name = "mining_cape", displayName = "Cape", slot = EquipSlot.CAPE, defenseBonus = 10, capeSkill = Skills.MINING, capeBonus = 0.10f)
        val empowered = Enchanting.applyToItem(cape, listOf(EnchantLine(EnchantEffect.EMPOWERED.key, "legendary", 30, 0.5f)))
        assertEquals(0.13f, empowered.capeBonus, 0.0001f)
        val defense = Enchanting.applyToItem(cape, listOf(EnchantLine(EnchantEffect.DEFENSE.key, "legendary", 22, 1f)))
        assertEquals(0.10f, defense.capeBonus, 0.0001f)
    }

    @Test fun heirloomAndElderGearCanNeverBeEnchanted() {
        assertFalse(Enchanting.canEnchant(heirloom))
        assertFalse(Enchanting.canEnchant(elderBody))
        assertNull(Enchanting.roll(heirloom, EnchantTier.LEGENDARY, ironman = false))
        assertNull(Enchanting.roll(elderBody, EnchantTier.LEGENDARY, ironman = false))
        assertTrue(Enchanting.canEnchant(whip) && Enchanting.canEnchant(body) && Enchanting.canEnchant(pick))
    }

    @Test fun lockedGearNoteCoversTheSignet() {
        val signet = EquipmentData(name = "ancient_signet", displayName = "Ancient Signet", slot = EquipSlot.SIGNET)
        assertFalse(Enchanting.canEnchant(signet))
        assertTrue(Enchanting.enchantLocked(signet))
        assertFalse(Enchanting.enchantLocked(whip))
        assertFalse(Enchanting.enchantLocked(body))
    }

    @Test fun ironmenNeverRollWisdom() {
        val random = Random(7)
        repeat(500) {
            val line = Enchanting.roll(pick, EnchantTier.MYTHIC, ironman = true, random = random)!!
            assertTrue(line.effect != EnchantEffect.WISDOM.key)
        }
        assertTrue(EnchantEffect.WISDOM in Enchanting.pool(pick, ironman = false))
    }

    @Test fun conservationOnlyForRangedOrMagicWeapons() {
        assertFalse(EnchantEffect.CONSERVATION in Enchanting.pool(whip, ironman = false))
        assertTrue(EnchantEffect.CONSERVATION in Enchanting.pool(bow, ironman = false))
    }

    @Test fun rollsStayInsideTheirTierRange() {
        val random = Random(42)
        for (tier in EnchantTier.entries) repeat(300) {
            val line = Enchanting.roll(body, tier, ironman = false, random = random)!!
            val effect = EnchantEffect.forKey(line.effect)!!
            val (min, max) = Enchanting.range(effect, tier)
            assertTrue("$line outside $min..$max", line.value in min..max)
            if (effect == EnchantEffect.VITALITY) assertEquals(0, line.value % 10)
            if (effect == EnchantEffect.EMPOWERED) assertEquals(EnchantTier.LEGENDARY, tier)
        }
    }

    @Test fun masteryScalesRollsAndOpensTheSecondLine() {
        val random = Random(11)
        repeat(300) {
            val line = Enchanting.roll(body, EnchantTier.MYTHIC, ironman = false, random = random, strengthMult = 1.3)!!
            val effect = EnchantEffect.forKey(line.effect)!!
            val (_, max) = Enchanting.range(effect, EnchantTier.MYTHIC)
            assertTrue("$line", line.value <= Math.round(max * 1.3) + 10)
        }
        val legendary = listOf(EnchantLine(EnchantEffect.EMPOWERED.key, EnchantTier.LEGENDARY.key, 30, 0.5f))
        val mythic = listOf(EnchantLine(EnchantEffect.POWER.key, EnchantTier.MYTHIC.key, 15, 0.5f))
        assertTrue(Enchanting.secondLineOpen(legendary, extraLineOwned = true))
        assertFalse(Enchanting.secondLineOpen(legendary, extraLineOwned = false))
        assertFalse(Enchanting.secondLineOpen(mythic, extraLineOwned = true))
    }

    @Test fun gemsLiftTheQualityFloor() {
        val random = Random(3)
        for ((gem, floor) in Enchanting.GEM_FLOORS) repeat(300) {
            val line = Enchanting.roll(body, EnchantTier.GRAND, ironman = false, random = random, gemKey = gem)!!
            val (lo, hi) = Enchanting.range(EnchantEffect.forKey(line.effect)!!, EnchantTier.GRAND)
            val step = if (line.effect == EnchantEffect.VITALITY.key) 10 else 1
            val lowest = lo + Math.round(floor * (hi - lo) / step) * step
            assertTrue("$gem rolled ${line.value}, lowest $lowest", line.value >= lowest)
        }
    }

    @Test fun everyValueInTheRangeIsEquallyLikely() {
        val random = Random(5)
        val counts = IntArray(41)
        var empowered = 0
        while (empowered < 32_000) {
            val line = Enchanting.roll(whip, EnchantTier.LEGENDARY, ironman = false, random = random)!!
            if (line.effect != EnchantEffect.EMPOWERED.key) continue
            counts[line.value]++
            empowered++
        }
        // 16 values at 2,000 each expected; the old rounding gave 25 and 40 about 1,000.
        for (v in 25..40) assertTrue("$v rolled ${counts[v]} times", counts[v] in 1_750..2_250)
    }

    @Test fun percentEffectsScaleTheItemsOwnBonuses() {
        val empowered = Enchanting.applyToItem(whip, listOf(EnchantLine(EnchantEffect.EMPOWERED.key, "legendary", 40, 1f)))
        assertEquals(119, empowered.attackBonus)
        assertEquals(133, empowered.strengthBonus)
        val faster = Enchanting.applyToItem(pick, listOf(EnchantLine(EnchantEffect.EFFICIENCY.key, "grand", 10, 0.5f)))
        assertEquals(2.2f, faster.miningEfficiency!!, 0.001f)
    }

    @Test fun wornGearDrivesHpAmmoAndXp() {
        val base = mapOf(body.name to body, bow.name to bow, pick.name to pick)
        val enchants = mapOf(
            body.name to listOf(EnchantLine(EnchantEffect.VITALITY.key, "mythic", 60, 0.5f)),
            bow.name  to listOf(EnchantLine(EnchantEffect.CONSERVATION.key, "grand", 14, 0.5f)),
            pick.name to listOf(EnchantLine(EnchantEffect.WISDOM.key, "grand", 6, 0.5f)),
        )
        val worn = mapOf(EquipSlot.BODY to body.name, EquipSlot.WEAPON_RANGED to bow.name, EquipSlot.PICKAXE to pick.name)
        val bonuses = Enchanting.activeBonuses(worn, enchants, base)
        assertEquals(6, bonuses.hpLevels)
        assertEquals(0.14, bonuses.arrowSave, 1e-9)
        assertEquals(6, bonuses.xpPctBySkill[Skills.MINING])
        assertEquals(0, Enchanting.activeBonuses(emptyMap(), enchants, base).hpLevels)
        assertNotNull(Enchanting.applyAll(base, enchants)[body.name])
    }
}
