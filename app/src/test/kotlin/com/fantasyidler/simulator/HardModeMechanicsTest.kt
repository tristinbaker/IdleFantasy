package com.fantasyidler.simulator

import com.fantasyidler.data.json.AlwaysDrop
import com.fantasyidler.data.json.AwakenedMechanics
import com.fantasyidler.data.json.AwakenedPhase
import com.fantasyidler.data.json.BossCombatStats
import com.fantasyidler.data.json.BossCommonLoot
import com.fantasyidler.data.json.BossData
import com.fantasyidler.data.json.BossDefensiveStats
import com.fantasyidler.data.json.DungeonAffix
import com.fantasyidler.data.json.DungeonData
import com.fantasyidler.data.json.EnemyCombatStats
import com.fantasyidler.data.json.EnemyData
import com.fantasyidler.data.json.EnemyDefensiveStats
import com.fantasyidler.data.json.EnemySpawn
import com.fantasyidler.data.model.SessionFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Hard Mode affixes and Awakened boss mechanics: each one moves the outcome the way it's
 * meant to, and leaves the fight untouched where it doesn't apply. Most dungeon checks run
 * in a safe zone so every session lasts the full hour and totals compare like for like.
 */
class HardModeMechanicsTest {

    private fun enemy(key: String, hp: Int) = EnemyData(
        name = key, displayName = key, hp = hp,
        combatStats = EnemyCombatStats(60, 60, 60, 80, 60),
        defensiveStats = EnemyDefensiveStats(80, 80, 80, 80),
        xpDrops = mapOf("combat" to 10),
        alwaysDrops = listOf(AlwaysDrop("bones", 1)),
    )
    private val enemies = mapOf("grunt" to enemy("grunt", 120), "grunt_risen" to enemy("grunt_risen", 60))
    private val food = mapOf("manta_ray" to 300)
    private val heal = mapOf("manta_ray" to 22)

    private fun dungeon(affix: DungeonAffix?, safe: Boolean = true) = DungeonData(
        "test", "Test", "", 1, 0.5, listOf(EnemySpawn("grunt", 1)), safeZone = safe, affix = affix,
    )

    private fun run(affix: DungeonAffix?, style: String = "strength", seed: Int, safe: Boolean = true, atk: Int = 120) =
        CombatSimulator.simulateDungeon(
            dungeon = dungeon(affix, safe), enemies = enemies,
            playerAttack = 80, playerStrength = 80, playerDefence = 150, playerHp = 80,
            weaponAttackBonus = atk, weaponStrengthBonus = 100, combatStyle = style,
            playerMagic = 80, spellMaxHit = 25,
            equippedFood = food, foodHealValues = heal, random = Random(seed),
        ).frames

    private fun total(affix: DungeonAffix?, style: String = "strength", atk: Int = 120, f: (List<SessionFrame>) -> Int) =
        (1..30).sumOf { f(run(affix, style, it, atk = atk)) }

    private val enemyDamage = { fs: List<SessionFrame> -> fs.sumOf { it.enemyHits.sum() } }
    private val playerDamage = { fs: List<SessionFrame> -> fs.sumOf { it.playerHits.sum() } }
    private val kills = { fs: List<SessionFrame> -> fs.sumOf { it.kills } }

    @Test fun `stampede pairs hit about twice as hard`() {
        val base = total(null, f = enemyDamage)
        val paired = total(DungeonAffix(DungeonAffix.STAMPEDE), f = enemyDamage)
        assertTrue("$paired vs $base", paired > base * 1.7)
    }

    @Test fun `hexfire dodges melee about half the time but never magic`() {
        val affix = DungeonAffix(DungeonAffix.HEXFIRE, magnitude = 0.5)
        val base = total(null, f = playerDamage)
        val dodged = total(affix, f = playerDamage)
        assertTrue("$dodged vs $base", dodged < base * 0.6)
        for (seed in 1..5) assertEquals(run(null, "magic", seed), run(affix, "magic", seed))
    }

    @Test fun `ambush makes each enemy's opening attacks hit harder`() {
        val base = total(null, f = enemyDamage)
        val ambushed = total(DungeonAffix(DungeonAffix.AMBUSH, magnitude = 2.0, period = 3), f = enemyDamage)
        assertTrue("$ambushed vs $base", ambushed > base * 1.1)
    }

    @Test fun `venom halves food healing`() {
        val venom = DungeonAffix(DungeonAffix.VENOM, magnitude = 0.5)
        val fs = run(venom, seed = 1, safe = false)
        val eaten = fs.sumOf { it.foodConsumed.values.sum() }
        assertTrue(eaten > 0)
        assertTrue(fs.sumOf { it.playerHeals.sum() } <= eaten * 11)
    }

    @Test fun `cutpurse takes loot only when it lands hits`() {
        val bones = { fs: List<SessionFrame> -> fs.sumOf { it.items["bones"] ?: 0 } }
        val base = total(null, f = bones)
        val robbed = total(DungeonAffix(DungeonAffix.CUTPURSE, magnitude = 0.5), f = bones)
        assertTrue("$robbed vs $base", robbed < base)
        // Combat is unaffected on average (the steal roll only reshuffles later random draws).
        val baseKills = total(null, f = kills)
        val robbedKills = total(DungeonAffix(DungeonAffix.CUTPURSE, magnitude = 0.5), f = kills)
        assertTrue("$robbedKills vs $baseKills", kotlin.math.abs(robbedKills - baseKills) < baseKills * 0.05)
    }

    @Test fun `restless raises melee kills once but not magic ones`() {
        val restless = DungeonAffix(DungeonAffix.RESTLESS, magnitude = 0.25)
        val fs = run(restless, seed = 1)
        assertTrue(fs.any { f -> "grunt_risen" in f.spawnsAfterKills })
        assertTrue(total(restless, f = kills) < total(null, f = kills))
        for (seed in 1..5) assertEquals(run(null, "magic", seed), run(restless, "magic", seed))
    }

    @Test fun `bloodrage hurts more as enemies weaken`() {
        val base = total(null, f = enemyDamage)
        val raged = total(DungeonAffix(DungeonAffix.BLOODRAGE, magnitude = 0.6), f = enemyDamage)
        assertTrue("$raged vs $base", raged > base)
    }

    @Test fun `scorched ground burns every tick`() {
        val fs = run(DungeonAffix(DungeonAffix.SCORCHED, magnitude = 3.0), seed = 1)
        assertTrue(fs.all { f -> f.enemyHits.all { it >= 3 } })
    }

    @Test fun `dragonfire lands unavoidable spikes`() {
        val fs = run(DungeonAffix(DungeonAffix.DRAGONFIRE, magnitude = 2.5, period = 6), seed = 1)
        val spike = fs.maxOf { f -> f.enemyHits.maxOrNull() ?: 0 }
        val base = run(null, seed = 1).maxOf { f -> f.enemyHits.maxOrNull() ?: 0 }
        assertTrue("$spike vs $base", spike > base)
    }

    @Test fun `hellforged blanks only the immune style`() {
        val immune = DungeonAffix(DungeonAffix.HELLFORGED, immuneStyle = "melee")
        val fs = run(immune, seed = 1)
        assertTrue(fs.all { f -> f.playerHits.all { it == 0 } })
        assertEquals(0, fs.sumOf { it.kills })
        for (seed in 1..5) assertEquals(run(null, "magic", seed), run(immune, "magic", seed))
    }

    @Test fun `hellforged rotates daily through all three styles`() {
        assertEquals(setOf("melee", "ranged", "magic"), (0..2).map { DungeonAffix.hellforgedStyleFor(20261223 + it) }.toSet())
        assertEquals(DungeonAffix.hellforgedStyleFor(5), DungeonAffix.hellforgedStyleFor(8))
    }

    @Test fun `warded punishes misses`() {
        val affix = DungeonAffix(DungeonAffix.WARDED, magnitude = 1.0)
        val base = total(null, atk = 10, f = enemyDamage)
        val warded = total(affix, atk = 10, f = enemyDamage)
        assertTrue("$warded vs $base", warded > base)
    }

    @Test fun `warded also strikes back on glancing blows, so perfect accuracy doesn't dodge it`() {
        val affix = DungeonAffix(DungeonAffix.WARDED, magnitude = 1.0)
        for (style in listOf("strength", "magic")) {
            val base = total(null, style, atk = 5000, f = enemyDamage)
            val warded = total(affix, style, atk = 5000, f = enemyDamage)
            assertTrue("$style $warded vs $base", warded > base)
        }
    }

    // ------------------------------------------------------------------
    // Awakened bosses
    // ------------------------------------------------------------------

    private fun boss(mech: AwakenedMechanics?, hp: Int = 6000) = BossData(
        id = "test_boss", displayName = "Test Boss", emoji = "", description = "",
        combatLevelRequired = 1, durationMinutes = 60, hp = hp,
        combatStats = BossCombatStats(80, 80, 80, 90, 70),
        defensiveStats = BossDefensiveStats(120, 120, 120, 120),
        xpRewards = mapOf("attack" to 100), commonLoot = BossCommonLoot(1, 2, emptyMap()),
        rareDrops = emptyList(), awakened = mech,
    )

    private fun fight(mech: AwakenedMechanics?, seed: Int, style: String = "strength", hp: Int = 6000) =
        CombatSimulator.simulateBoss(
            boss = boss(mech, hp), bossKey = "test_boss",
            playerAttack = 99, playerStrength = 99, playerDefence = 400, playerHp = 99,
            weaponAttackBonus = 200, weaponStrBonus = 200, combatStyle = style,
            playerMagic = 99, spellMaxHit = 40,
            equippedFood = food, foodHealValues = heal, random = Random(seed),
        )

    @Test fun `enrage makes later minutes hit harder`() {
        val mech = AwakenedMechanics(enrageMinute = 2, enrageStep = 0.5)
        val late = { fs: List<SessionFrame> -> fs.drop(2).sumOf { it.enemyHits.sum() } }
        val base = (1..20).sumOf { late(fight(null, it, hp = 60_000)) }
        val enraged = (1..20).sumOf { late(fight(mech, it, hp = 60_000)) }
        assertTrue("$enraged vs $base", enraged > base)
    }

    @Test fun `minions soak hits and heal the boss, and the replay arithmetic still adds up`() {
        val mech = AwakenedMechanics(addEveryMinutes = 1, addHp = 300, addHealPerTick = 20)
        val fs = fight(mech, 1, hp = 60_000)
        assertTrue(fs.sumOf { it.addHits.sum() } > 0)
        assertTrue(fs.sumOf { it.bossHeals.sum() } > 0)
        val withAdds = (1..10).map { fight(mech, it).size }.average()
        val without = (1..10).map { fight(null, it).size }.average()
        assertTrue("$withAdds vs $without", withAdds > without)
        // Same arithmetic as the replay's boss bar: max HP minus hits plus heals.
        val won = fight(mech, 2)
        if (won.last().kills == 1) {
            assertTrue(6000 - won.sumOf { it.playerHits.sum() } + won.sumOf { it.bossHeals.sum() } <= 0)
        }
    }

    @Test fun `bursts land unavoidable big hits`() {
        val mech = AwakenedMechanics(burstEveryAttacks = 5, burstMult = 3.0)
        val biggest = fight(mech, 1, hp = 60_000).maxOf { it.enemyHits.maxOrNull() ?: 0 }
        val base = fight(null, 1, hp = 60_000).maxOf { it.enemyHits.maxOrNull() ?: 0 }
        assertTrue("$biggest vs $base", biggest > base)
    }

    @Test fun `phases resisting your style slow the kill, other styles are untouched`() {
        val resistMelee = AwakenedMechanics(phases = listOf(AwakenedPhase(100, "melee", 3.0)))
        val slow = (1..10).map { fight(resistMelee, it).size }.average()
        val base = (1..10).map { fight(null, it).size }.average()
        assertTrue("$slow vs $base", slow > base)
        val resistRanged = AwakenedMechanics(phases = listOf(AwakenedPhase(100, "ranged", 3.0)))
        for (seed in 1..5) assertEquals(fight(null, seed), fight(resistRanged, seed))
    }

    @Test fun `a weak style hits harder and kills faster, other styles are untouched`() {
        val weakToMagic = AwakenedMechanics(weakStyle = "magic", weakMult = 2.5)
        val fast = (1..10).map { fight(weakToMagic, it, "magic").size }.average()
        val base = (1..10).map { fight(null, it, "magic").size }.average()
        assertTrue("$fast vs $base", fast < base)
        for (seed in 1..5) assertEquals(fight(null, seed), fight(weakToMagic, seed))
    }

    @Test fun `rare drops only roll on runs that reach the kill quota`() {
        val drops = listOf(com.fantasyidler.data.json.DungeonRareDrop("whetstone", 1.0))
        fun runWith(quota: Int) = CombatSimulator.simulateDungeon(
            dungeon = DungeonData("test", "Test", "", 1, 0.5, listOf(EnemySpawn("grunt", 1)), safeZone = true,
                rareDrops = drops, clearKills = quota),
            enemies = enemies, playerAttack = 80, playerStrength = 80, playerDefence = 150, playerHp = 80,
            weaponAttackBonus = 120, weaponStrengthBonus = 100, combatStyle = "strength",
            equippedFood = food, foodHealValues = heal, random = Random(1),
        ).frames
        assertTrue(runWith(0).last().items.containsKey("whetstone"))
        assertTrue(runWith(1).last().items.containsKey("whetstone"))
        assertTrue(!runWith(100_000).last().items.containsKey("whetstone"))
    }
}
