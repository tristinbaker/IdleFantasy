package com.fantasyidler.simulator

import com.fantasyidler.data.json.DropEntry
import com.fantasyidler.data.json.EnemyData
import com.fantasyidler.data.json.SiegeData
import com.fantasyidler.data.json.SiegeFaction
import com.fantasyidler.data.model.SessionFrame
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Town Sieges (2.2.0): one warband attacking the town walls, simulated whole when it reaches
 * them, like every other session. Pure Kotlin and seeded, so the siege screen replays the exact
 * fight from the [Setup] stored on frame 0 instead of storing every blow.
 *
 * Each wave walks [APPROACH] rounds to the wall under fire from the Archer and Mage Towers,
 * springs the Spike Pit's traps on arrival, then fights at the wall: the garrison holds as many
 * attackers as it has defenders standing, the rest batter the wall, and the Oil Cauldron pours on
 * everyone at the wall every few rounds. Between waves the crews repair the wall and the garrison
 * eats. Hit chance and max hit use the same shapes as player combat, and attackers keep their real
 * enemies.json stats, so a faction's defenses decide whether arrows or spells work better on it.
 * The siege is lost the moment the wall falls.
 */
object SiegeSimulator {

    /** One round per 2.4 s, as in player combat. */
    const val TICKS_PER_FRAME = 25
    /** Rounds a wave spends walking up to the wall. */
    const val APPROACH = 8
    /** Rounds between waves (repairs and meals happen at the start). */
    const val BREAK_TICKS = 4
    /** The Oil Cauldron pours every this many rounds while attackers are at the wall. */
    const val POUR_EVERY = 3
    /** A siege that somehow outlasts this ends with the attackers withdrawing (held if the wall stands). */
    const val MAX_TICKS = 1_200
    /** Kills drop loot at this share of their usual chance; the victory chest makes up the rest. */
    const val KILL_DROP_FACTOR = 0.5
    /** Attackers get this much stronger per threat level above where their faction starts. */
    const val THREAT_SCALE = 0.05

    fun waveCount(threat: Int): Int = (3 + (threat + 2) / 4).coerceAtMost(12)
    fun waveSize(threat: Int): Int = (2 + (threat + 3) / 5).coerceAtMost(10)
    /** Every [WARLORD_EVERY]th threat level a warlord leads the last wave. */
    const val WARLORD_EVERY = 5
    fun hasWarlord(threat: Int): Boolean = threat > 0 && threat % WARLORD_EVERY == 0

    fun factionFor(data: SiegeData, threat: Int): SiegeFaction =
        data.factions.lastOrNull { it.threatMin <= threat } ?: data.factions.first()

    fun scaleFor(threat: Int, faction: SiegeFaction): Double =
        1.0 + (faction.scalePerThreat ?: THREAT_SCALE) * (threat - faction.threatMin).coerceAtLeast(0)

    fun chestCoins(threat: Int, warlord: Boolean): Long = 1_500L * threat * (20 + threat) / 20 * (if (warlord) 2 else 1)
    fun spoilsRolls(threat: Int, warlord: Boolean): Int = 2 + threat / 10 + if (warlord) 5 else 0

    /** Same hit-chance shape as player combat; attacker-side floor [floor]. */
    fun hitChance(attack: Int, defense: Int, floor: Double = 0.15): Double {
        val a = attack.coerceAtLeast(1)
        return (if (a > defense) 1.0 - defense / (2.0 * a) else a / (2.0 * defense.coerceAtLeast(1))).coerceIn(floor, 0.95)
    }

    /** Ranged max hit as in CombatSimulator, with the tower's strength bonus standing in for gear. */
    fun rangedMaxHit(effRanged: Int, gearStrength: Int, arrowStrength: Int): Int {
        val strBonus = gearStrength + arrowStrength
        return max(1, 1 + (effRanged + strBonus) * (strBonus + 64) / 640)
    }

    fun meleeMaxHit(effStrength: Int, strengthBonus: Int): Int =
        if (effStrength <= 0) 0 else max(0, 1 + effStrength * (strengthBonus + 64) / 640)

    // ------------------------------------------------------------------ inputs and outputs

    /** A supply the siege may spend: [power] is what one does (arrow strength, spell max hit, burn, heal, trap damage, wall HP repaired). */
    @Serializable
    data class Supply(
        val item: String,
        val power: Int,
        /** How many the town stocked for this siege: what it owned, up to the defense's cap. */
        val count: Int,
        /** Items spent per use (runes per cast, logs per pour); 1 otherwise. */
        val cost: Int = 1,
    )

    @Serializable
    data class Defender(
        val id: String,
        /** "merc", "pet" or "guard". */
        val kind: String,
        /** "melee", "ranged" or "magic": which of the attacker's defenses it hits against. */
        val style: String,
        val attack: Int,
        @SerialName("max_hit") val maxHit: Int,
        val defense: Int,
        @SerialName("max_hp") val maxHp: Int,
    )

    /** Everything the siege was fought with, resolved when it started (stored on frame 0 for the replay). */
    @Serializable
    data class Setup(
        val seed: Long,
        @SerialName("faction") val factionId: String,
        val threat: Int,
        val warlord: Boolean,
        @SerialName("wall_hp") val wallHp: Int,
        @SerialName("repairs_per_break") val repairsPerBreak: Int = 0,
        @SerialName("tower_attacks") val towerAttacks: Int = 0,
        /** Archer Tower accuracy: Ranged level + 8 + the tier's bonus. */
        @SerialName("tower_accuracy") val towerAccuracy: Int = 0,
        @SerialName("tower_eff_ranged") val towerEffRanged: Int = 0,
        @SerialName("tower_strength") val towerStrength: Int = 0,
        @SerialName("mage_attacks") val mageAttacks: Int = 0,
        @SerialName("mage_accuracy") val mageAccuracy: Int = 0,
        /** The spell the Mage Tower casts (spells.json key), paid for with [runes]. */
        val spell: String? = null,
        @SerialName("burn_mult") val burnMult: Double = 1.0,
        @SerialName("pit_traps") val pitTraps: Int = 0,
        val arrows: Supply? = null,
        val runes: Supply? = null,
        val logs: Supply? = null,
        val food: Supply? = null,
        val spikes: Supply? = null,
        val repair: Supply? = null,
        val garrison: List<Defender> = emptyList(),
        /** Most items of food one defender eats between waves. */
        @SerialName("meals_per_break") val mealsPerBreak: Int = Int.MAX_VALUE,
    )

    @Serializable
    data class Outcome(
        val held: Boolean,
        @SerialName("wall_left") val wallLeft: Int,
        @SerialName("wall_max") val wallMax: Int,
        val kills: Int,
        @SerialName("waves_cleared") val wavesCleared: Int,
        val waves: Int,
        @SerialName("warlord_slain") val warlordSlain: Boolean = false,
        /** Victory chest, only when the walls held. */
        @SerialName("chest_coins") val chestCoins: Long = 0L,
        @SerialName("chest_items") val chestItems: Map<String, Int> = emptyMap(),
        @SerialName("pet_drop") val petDrop: String? = null,
        /** Supplies the siege spent. */
        val used: Map<String, Int> = emptyMap(),
        @SerialName("defenders_lost") val defendersLost: Int = 0,
    )

    /** An attacker as it fights (already scaled for threat). */
    data class Foe(
        val id: String,
        val warlord: Boolean,
        val maxHp: Int,
        val attack: Int,
        val maxHit: Int,
        val meleeDefense: Int,
        val rangedDefense: Int,
        val magicDefense: Int,
    )

    // ------------------------------------------------------------------ events (for the replay screen)

    enum class Source { TOWER, MAGE, SPIKE, DEFENDER }

    sealed interface Event { val tick: Int }

    /** Wave [number] of [waves] sets out; [wallHp] and [defenderHp] are where things stand going in. */
    data class WaveStart(override val tick: Int, val number: Int, val waves: Int, val foes: List<Foe>, val wallHp: Int, val defenderHp: List<Int>) : Event
    /** A tower shot, spell, trap or defender blow on attacker [foe]; [defender] is set for [Source.DEFENDER]. */
    data class Strike(override val tick: Int, val source: Source, val defender: Int, val foe: Int, val damage: Int, val missed: Boolean) : Event
    /** Boiling oil on everyone at the wall: damage by attacker index. */
    data class Pour(override val tick: Int, val hits: Map<Int, Int>) : Event
    /** Attacker [foe] strikes [defender], or the wall when [defender] is -1. */
    data class FoeAttack(override val tick: Int, val foe: Int, val defender: Int, val damage: Int, val missed: Boolean) : Event
    data class FoeDown(override val tick: Int, val foe: Int) : Event
    data class DefenderDown(override val tick: Int, val defender: Int) : Event
    /** Between waves: wall HP the crews restored, and how many defenders ate (and got back up). */
    data class Break(override val tick: Int, val repaired: Int, val fed: Int, val revived: Int) : Event
    data class End(override val tick: Int, val held: Boolean) : Event

    // ------------------------------------------------------------------ engine

    fun foeFor(enemy: EnemyData, scale: Double, bump: Int): Foe {
        val cs = enemy.combatStats
        val ds = enemy.defensiveStats
        val baseHit = meleeMaxHit(cs.strengthLevel + cs.strengthBonus, cs.strengthBonus).coerceAtLeast(1)
        return Foe(
            id            = enemy.name,
            warlord       = false,
            maxHp         = (enemy.hp * scale).roundToInt().coerceAtLeast(1),
            attack        = cs.attackLevel + cs.attackBonus + bump,
            maxHit        = ceil(baseHit * scale).toInt(),
            meleeDefense  = max(ds.attackDefense, ds.strengthDefense) + bump,
            rangedDefense = ds.rangedDefense + bump,
            magicDefense  = ds.magicDefense + bump,
        )
    }

    /** The attackers, wave by wave (the warlord joins the last wave). */
    fun buildWaves(setup: Setup, data: SiegeData, enemies: Map<String, EnemyData>, rnd: Random): List<List<Foe>> {
        val faction = data.factions.firstOrNull { it.id == setup.factionId } ?: factionFor(data, setup.threat)
        val scale = scaleFor(setup.threat, faction)
        val bump = (setup.threat - faction.threatMin).coerceAtLeast(0)
        val pool = faction.enemies.mapNotNull { enemies[it] }.map { foeFor(it, scale, bump) }
        if (pool.isEmpty()) return emptyList()
        val count = waveCount(setup.threat)
        val size = waveSize(setup.threat)
        return List(count) { w ->
            val wave = List(size + if (w == count - 1) 1 else 0) { pool[rnd.nextInt(pool.size)] }
            val warlord = if (setup.warlord && w == count - 1) data.warlords[faction.warlord] else null
            if (warlord == null) wave else wave + Foe(
                id            = faction.warlord,
                warlord       = true,
                maxHp         = (warlord.hp * scale).roundToInt(),
                attack        = warlord.attack + bump,
                maxHit        = ceil(warlord.maxHit * scale).toInt(),
                meleeDefense  = warlord.meleeDefense + bump,
                rangedDefense = warlord.rangedDefense + bump,
                magicDefense  = warlord.magicDefense + bump,
            )
        }
    }

    private class FrameAcc {
        var kills = 0
        val killsByEnemy = mutableMapOf<String, Int>()
        val items = mutableMapOf<String, Int>()
    }

    class Run(val frames: List<SessionFrame>, val outcome: Outcome)

    private fun roll(drop: DropEntry, rnd: Random, factor: Double, into: MutableMap<String, Int>) {
        if (rnd.nextDouble() >= drop.chance * factor) return
        val qty = if (drop.quantityMax > drop.quantityMin) rnd.nextInt(drop.quantityMin, drop.quantityMax + 1) else drop.quantityMin
        if (qty > 0) into[drop.item] = (into[drop.item] ?: 0) + qty
    }

    fun simulate(setup: Setup, data: SiegeData, enemies: Map<String, EnemyData>, onEvent: ((Event) -> Unit)? = null): Run {
        val rnd = Random(setup.seed)
        val faction = data.factions.firstOrNull { it.id == setup.factionId } ?: factionFor(data, setup.threat)
        val waves = buildWaves(setup, data, enemies, rnd)
        val accs = mutableListOf<FrameAcc>()
        fun frameAt(t: Int): FrameAcc {
            val minute = t / TICKS_PER_FRAME
            while (accs.size <= minute) accs += FrameAcc()
            return accs[minute]
        }
        val garrison = setup.garrison
        val wallMax = setup.wallHp
        var wall = wallMax
        val defHp = IntArray(garrison.size) { garrison[it].maxHp }
        var arrows = setup.arrows?.count ?: 0
        var runes = setup.runes?.count ?: 0
        var logs = setup.logs?.count ?: 0
        var food = setup.food?.count ?: 0
        var spikes = setup.spikes?.count ?: 0
        var repair = setup.repair?.count ?: 0
        val used = linkedMapOf<String, Int>()
        fun spend(supply: Supply?, n: Int) { if (supply != null && n > 0) used[supply.item] = (used[supply.item] ?: 0) + n }

        var t = 0
        var kills = 0
        var cleared = 0
        var warlordSlain = false
        var defendersLost = 0
        var held: Boolean? = null

        siege@ for ((w, foes) in waves.withIndex()) {
            if (w > 0) {
                // Between waves: the crews patch the wall, then the garrison eats (a meal gets the fallen back up).
                var repaired = 0
                val r = setup.repair
                if (r != null && wall < wallMax && repair > 0) {
                    val n = minOf(setup.repairsPerBreak, repair, ceil((wallMax - wall) / r.power.toDouble()).toInt())
                    if (n > 0) {
                        repair -= n; spend(r, n)
                        val before = wall
                        wall = minOf(wallMax, wall + n * r.power)
                        repaired = wall - before
                    }
                }
                var fed = 0
                var revived = 0
                val f = setup.food
                if (f != null) for (i in garrison.indices) {
                    if (food <= 0) break
                    val missing = garrison[i].maxHp - defHp[i]
                    if (missing <= 0) continue
                    val n = minOf(food, ceil(missing / f.power.toDouble()).toInt(), setup.mealsPerBreak)
                    food -= n; spend(f, n)
                    if (defHp[i] <= 0) revived++
                    defHp[i] = minOf(garrison[i].maxHp, defHp[i] + n * f.power)
                    fed++
                }
                onEvent?.invoke(Break(t, repaired, fed, revived))
                t += BREAK_TICKS
            }
            val hp = IntArray(foes.size) { foes[it].maxHp }
            val arrived = BooleanArray(foes.size)
            val target = IntArray(garrison.size) { -1 }
            val waveStart = t
            var trapsLeft = setup.pitTraps
            onEvent?.invoke(WaveStart(t, w + 1, waves.size, foes, wall, defHp.toList()))

            fun alive(i: Int) = hp[i] > 0
            fun damageFoe(i: Int, dmg: Int) {
                if (!alive(i) || dmg <= 0) return
                hp[i] -= dmg
                if (hp[i] > 0) return
                onEvent?.invoke(FoeDown(t, i))
                kills++
                val acc = frameAt(t)
                acc.kills++
                acc.killsByEnemy[foes[i].id] = (acc.killsByEnemy[foes[i].id] ?: 0) + 1
                if (foes[i].warlord) {
                    warlordSlain = true
                    for (d in data.warlords[foes[i].id]?.drops.orEmpty()) roll(d, rnd, 1.0, acc.items)
                } else enemies[foes[i].id]?.let { e ->
                    for (d in e.alwaysDrops) acc.items[d.item] = (acc.items[d.item] ?: 0) + d.quantity
                    for (d in e.dropTable) roll(d, rnd, KILL_DROP_FACTOR, acc.items)
                }
            }

            while (true) {
                if (t >= MAX_TICKS) { held = wall > 0; break@siege }
                val atWall = t - waveStart >= APPROACH
                // Traps spring as each attacker reaches the gate.
                if (atWall) for (i in foes.indices) {
                    if (!alive(i) || arrived[i]) continue
                    arrived[i] = true
                    val s = setup.spikes ?: continue
                    if (trapsLeft <= 0 || spikes <= 0) continue
                    trapsLeft--; spikes--; spend(s, 1)
                    val dmg = rnd.nextInt(s.power / 2, s.power + 1)
                    onEvent?.invoke(Strike(t, Source.SPIKE, -1, i, dmg, false))
                    damageFoe(i, dmg)
                }
                // Archer Tower: picks off the weakest attacker.
                setup.arrows?.let { a ->
                    repeat(setup.towerAttacks) {
                        if (arrows <= 0) return@repeat
                        val i = foes.indices.filter(::alive).minByOrNull { hp[it] } ?: return@repeat
                        arrows--; spend(a, 1)
                        val hit = rnd.nextDouble() < hitChance(setup.towerAccuracy, foes[i].rangedDefense)
                        val dmg = if (hit) rnd.nextInt(0, rangedMaxHit(setup.towerEffRanged, setup.towerStrength, a.power) + 1) else 0
                        onEvent?.invoke(Strike(t, Source.TOWER, -1, i, dmg, !hit))
                        damageFoe(i, dmg)
                    }
                }
                // Mage Tower: big spells on the toughest attacker.
                setup.runes?.let { r ->
                    repeat(setup.mageAttacks) {
                        if (runes < r.cost) return@repeat
                        val i = foes.indices.filter(::alive).maxByOrNull { hp[it] } ?: return@repeat
                        runes -= r.cost; spend(r, r.cost)
                        val hit = rnd.nextDouble() < hitChance(setup.mageAccuracy, foes[i].magicDefense)
                        val dmg = if (hit) rnd.nextInt(0, r.power + 1) else 0
                        onEvent?.invoke(Strike(t, Source.MAGE, -1, i, dmg, !hit))
                        damageFoe(i, dmg)
                    }
                }
                if (atWall) {
                    // Oil Cauldron: scalds everyone at the wall.
                    val l = setup.logs
                    if (l != null && (t - waveStart - APPROACH) % POUR_EVERY == 0 && logs >= l.cost && foes.indices.any(::alive)) {
                        logs -= l.cost; spend(l, l.cost)
                        val burn = (l.power * setup.burnMult).roundToInt().coerceAtLeast(1)
                        val hits = foes.indices.filter(::alive).associateWith { rnd.nextInt(burn / 3, burn + 1) }
                        onEvent?.invoke(Pour(t, hits))
                        for ((i, dmg) in hits) damageFoe(i, dmg)
                    }
                    // The garrison engages: each defender takes on the least-held attacker.
                    for (d in garrison.indices) {
                        if (defHp[d] <= 0) continue
                        if (target[d] < 0 || !alive(target[d])) {
                            target[d] = foes.indices.filter(::alive).minWithOrNull(
                                compareBy<Int> { f -> garrison.indices.count { target[it] == f && defHp[it] > 0 } }.thenBy { it },
                            ) ?: -1
                        }
                        val i = target[d]
                        if (i < 0) continue
                        val g = garrison[d]
                        val def = when (g.style) {
                            "ranged" -> foes[i].rangedDefense
                            "magic"  -> foes[i].magicDefense
                            else     -> foes[i].meleeDefense
                        }
                        val hit = rnd.nextDouble() < hitChance(g.attack, def)
                        val dmg = if (hit) rnd.nextInt(0, g.maxHit + 1) else 0
                        onEvent?.invoke(Strike(t, Source.DEFENDER, d, i, dmg, !hit))
                        damageFoe(i, dmg)
                    }
                    // Attackers strike back: a held attacker fights its defender, the rest batter the wall.
                    for (i in foes.indices) {
                        if (!alive(i)) continue
                        val engaged = garrison.indices.filter { target[it] == i && defHp[it] > 0 }
                        if (engaged.isEmpty()) {
                            val dmg = rnd.nextInt(0, foes[i].maxHit + 1)
                            wall -= dmg
                            onEvent?.invoke(FoeAttack(t, i, -1, dmg, false))
                            if (wall <= 0) { held = false; break@siege }
                        } else {
                            val d = engaged[rnd.nextInt(engaged.size)]
                            val hit = rnd.nextDouble() < hitChance(foes[i].attack, garrison[d].defense, floor = 0.10)
                            val dmg = if (hit) rnd.nextInt(0, foes[i].maxHit + 1) else 0
                            onEvent?.invoke(FoeAttack(t, i, d, dmg, !hit))
                            defHp[d] -= dmg
                            if (defHp[d] <= 0) {
                                defHp[d] = 0
                                defendersLost++
                                target[d] = -1
                                onEvent?.invoke(DefenderDown(t, d))
                            }
                        }
                    }
                }
                t++
                if (foes.indices.none(::alive)) { cleared++; break }
            }
        }
        val won = held ?: true
        val endTick = (t - 1).coerceAtLeast(0)
        onEvent?.invoke(End(endTick, won))

        // The victory chest: coins plus spoils rolled from the faction's own drop tables.
        var coins = 0L
        val chest = linkedMapOf<String, Int>()
        if (won) {
            coins = chestCoins(setup.threat, warlordSlain)
            val pool = faction.enemies.mapNotNull { enemies[it] }
            if (pool.isNotEmpty()) repeat(spoilsRolls(setup.threat, warlordSlain)) {
                for (d in pool[rnd.nextInt(pool.size)].dropTable) roll(d, rnd, 1.0, chest)
            }
            chest.remove("coins")?.let { coins += it }
        }
        val petDrop = data.warlordPet.takeIf { warlordSlain && rnd.nextDouble() < data.warlordPetChance }
        val outcome = Outcome(
            held = won, wallLeft = wall.coerceAtLeast(0), wallMax = wallMax, kills = kills,
            wavesCleared = cleared, waves = waves.size, warlordSlain = warlordSlain,
            chestCoins = coins, chestItems = chest, petDrop = petDrop, used = used, defendersLost = defendersLost,
        )
        frameAt(endTick)
        val frames = accs.mapIndexed { minute, a ->
            SessionFrame(
                minute = minute, xpGain = 0, xpBefore = 0L, xpAfter = 0L, levelBefore = 0, levelAfter = 0,
                items = a.items.toMap(), kills = a.kills, killsByEnemy = a.killsByEnemy.toMap(),
                died = minute == accs.lastIndex && !won,
                siegeOutcome = if (minute == accs.lastIndex) outcome else null,
            )
        }
        return Run(frames, outcome)
    }

    /** The replay: re-runs [setup] and collects its events. */
    fun events(setup: Setup, data: SiegeData, enemies: Map<String, EnemyData>): List<Event> =
        buildList { simulate(setup, data, enemies) { add(it) } }
}
