package com.fantasyidler.repository

import com.fantasyidler.data.model.SigilStones
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Bonuses page reads [SigilStones]; the payout reads [sigilBonusesOf]. They must agree. */
class SigilBonusesTest {

    private val embedded = mapOf(
        "elder_helm"       to SigilStones.SAPPHIRE,
        "elder_platebody"  to SigilStones.SAPPHIRE,
        "elder_platelegs"  to SigilStones.RUBY,
        "elder_boots"      to SigilStones.EMERALD,
        "elder_cape"       to SigilStones.AMETHYST,
        "elder_shield"     to SigilStones.TOPAZ,
        "elder_amulet"     to SigilStones.TOPAZ,
        "elder_signet_ring" to SigilStones.TOPAZ,
    )

    @Test
    fun `payout multipliers stack five percent per stone`() {
        val b = sigilBonusesOf(embedded)
        assertEquals(1.10, b.xpMult, 1e-9)
        assertEquals(1.05, b.coinMult, 1e-9)
        assertEquals(1.05, b.lootMult, 1e-9)
        assertEquals(1.05, b.essenceMult, 1e-9)
        assertEquals(1.15, b.sigilMult, 1e-9)
        assertEquals(1.0, b.boneMult, 1e-9)
    }

    @Test
    fun `page percentages match the payout for every stone`() {
        val b = sigilBonusesOf(embedded)
        val payout = mapOf(
            SigilStones.SAPPHIRE to b.xpMult,
            SigilStones.RUBY     to b.coinMult,
            SigilStones.EMERALD  to b.lootMult,
            SigilStones.AMETHYST to b.essenceMult,
            SigilStones.TOPAZ    to b.sigilMult,
            SigilStones.DIAMOND  to b.boneMult,
        )
        for (stone in SigilStones.ALL) {
            val pagePct = SigilStones.count(embedded, stone) * SigilStones.PCT_PER_STONE
            assertEquals(stone, payout.getValue(stone), 1.0 + pagePct / 100.0, 1e-9)
        }
    }

    @Test
    fun `isle xp and mainland xp read the same sapphire stack`() {
        assertEquals(sigilBonusesOf(embedded).xpMult, isleXpMult(1, embedded), 1e-9)
        assertEquals(1.0, sigilBonusesOf(emptyMap()).xpMult, 1e-9)
    }
}
