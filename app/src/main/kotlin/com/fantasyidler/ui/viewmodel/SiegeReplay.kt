package com.fantasyidler.ui.viewmodel

import com.fantasyidler.simulator.SiegeSimulator
import com.fantasyidler.simulator.SiegeSimulator.Event

/** One line in the siege screen's message box; the screen turns it into text. */
sealed interface SiegeLine {
    data class Approach(val number: Int, val waves: Int, val foes: List<SiegeSimulator.Foe>) : SiegeLine
    data class Arrows(val foe: SiegeSimulator.Foe, val damage: Int) : SiegeLine
    data class Spell(val foe: SiegeSimulator.Foe, val damage: Int) : SiegeLine
    data class Spike(val foe: SiegeSimulator.Foe, val damage: Int) : SiegeLine
    data class Oil(val hit: Int) : SiegeLine
    data class DefenderHit(val defender: Int, val foe: SiegeSimulator.Foe, val damage: Int) : SiegeLine
    data class WallHit(val foe: SiegeSimulator.Foe, val damage: Int) : SiegeLine
    data class FoeHit(val foe: SiegeSimulator.Foe, val defender: Int, val damage: Int) : SiegeLine
    data class FoeDown(val foe: SiegeSimulator.Foe) : SiegeLine
    data class DefenderDown(val defender: Int) : SiegeLine
    data class Break(val repaired: Int, val fed: Int, val revived: Int) : SiegeLine
    data object Held : SiegeLine
    data object Breached : SiegeLine
}

/** Where the current wave stands. */
enum class SiegePhase { APPROACH, AT_WALL, CLEARED, OVER }

/** What a recent event looks like on the battlefield. */
enum class SiegeFxKind { ARROW, SPELL, SPIKE, MELEE, OIL, WALL_HIT, DEFENDER_HIT, FOE_DOWN, DEFENDER_DOWN, REPAIR, MEAL }

/**
 * A recent event for the battlefield to animate: [age] is how long ago it happened, in rounds
 * (0 = this instant), so the screen can fly a projectile or float a number from it.
 */
data class SiegeFx(
    val kind: SiegeFxKind,
    val age: Double,
    val foe: Int = -1,
    val defender: Int = -1,
    val amount: Int = 0,
    val missed: Boolean = false,
)

data class SiegeFoeView(val foe: SiegeSimulator.Foe, val hp: Int, val atWall: Boolean, val down: Boolean, val hurt: Boolean)
data class SiegeDefenderView(val defender: SiegeSimulator.Defender, val hp: Int, val down: Boolean, val hurt: Boolean, val acting: Boolean)

data class SiegeView(
    val wave: Int,
    val waves: Int,
    val wallHp: Int,
    val wallMax: Int,
    val foes: List<SiegeFoeView>,
    val defenders: List<SiegeDefenderView>,
    val lines: List<SiegeLine>,
    /** Wall took damage in the last moment (flash it). */
    val wallHurt: Boolean,
    /** Every event has played; [held] says how it ended. */
    val finished: Boolean,
    val held: Boolean?,
    val phase: SiegePhase = SiegePhase.APPROACH,
    /** 0 when the wave sets out, 1 once it reaches the wall. */
    val approach: Float = 0f,
    /** Rounds since the current wave set out (banners) or since the siege ended. */
    val sinceWave: Double = 0.0,
    val sinceEnd: Double = 0.0,
    /** Attackers slain so far in the whole siege. */
    val kills: Int = 0,
    val fx: List<SiegeFx> = emptyList(),
)

/**
 * Rebuilds the siege at any playback time from the seeded event stream. Ticks are 2.4 s; the
 * events of one tick are spread across it so the screen plays them one by one. Each wave start
 * carries the wall's and the garrison's HP, so a moment is rebuilt from the latest wave start.
 * Misses and glancing 0-damage blows stay out of the log, which would otherwise scroll too fast,
 * but they still show on the battlefield.
 */
class SiegeReplay(val setup: SiegeSimulator.Setup, events: List<Event>) {

    private val timed: List<Pair<Double, Event>> = buildList {
        var i = 0
        while (i < events.size) {
            val tick = events[i].tick
            var j = i
            while (j < events.size && events[j].tick == tick) j++
            val n = j - i
            for (k in 0 until n) add(tick + k.toDouble() / n to events[i + k])
            i = j
        }
    }
    private val times = timed.map { it.first }
    private val killTimes = timed.filter { it.second is SiegeSimulator.FoeDown }.map { it.first }
    private val endTime: Double? = timed.lastOrNull { it.second is SiegeSimulator.End }?.first
    val lastTime: Double = timed.lastOrNull()?.first ?: 0.0
    /** Playback length in rounds (for rewatching from the start). */
    val lengthTicks: Double get() = lastTime + 1.0

    private fun upperBound(list: List<Double>, pos: Double): Int {
        var lo = 0
        var hi = list.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (list[mid] <= pos) lo = mid + 1 else hi = mid
        }
        return lo
    }

    fun at(pos: Double, maxLines: Int = 4, recent: Double = 0.15, fxWindow: Double = 1.2): SiegeView {
        val end = upperBound(times, pos)
        var startIdx = end - 1
        while (startIdx >= 0 && timed[startIdx].second !is SiegeSimulator.WaveStart) startIdx--
        val start = timed.getOrNull(startIdx)?.second as? SiegeSimulator.WaveStart
        val garrison = setup.garrison
        val foes = start?.foes.orEmpty()
        val foeHp = IntArray(foes.size) { foes[it].maxHp }
        val foeHurt = BooleanArray(foes.size)
        // Down only from its FoeDown event: the killing blow is logged a moment earlier, and
        // treating 0 HP as down hid the foe until its death animation started.
        val foeDown = BooleanArray(foes.size)
        val defHp = IntArray(garrison.size) { start?.defenderHp?.getOrNull(it) ?: garrison[it].maxHp }
        val defHurt = BooleanArray(garrison.size)
        val defActing = BooleanArray(garrison.size)
        var wall = start?.wallHp ?: setup.wallHp
        var wallHurt = false
        var held: Boolean? = null
        val lines = ArrayDeque<SiegeLine>()
        val fx = ArrayList<SiegeFx>()
        fun say(line: SiegeLine) { lines.addLast(line); while (lines.size > maxLines) lines.removeFirst() }
        if (start != null) say(SiegeLine.Approach(start.number, start.waves, foes))
        // A Break just before this wave start belongs to the previous wave; keep it in the log.
        (timed.getOrNull(startIdx - 1)?.second as? SiegeSimulator.Break)?.let { b ->
            if (b.repaired > 0 || b.fed > 0) lines.addFirst(SiegeLine.Break(b.repaired, b.fed, b.revived))
        }
        for (k in (startIdx + 1) until end) {
            val (time, e) = timed[k]
            val age = pos - time
            val fresh = age < recent
            val inFx = age < fxWindow
            when (e) {
                is SiegeSimulator.Strike -> {
                    val foe = foes.getOrNull(e.foe) ?: continue
                    foeHp[e.foe] -= e.damage
                    if (e.damage > 0 && fresh) foeHurt[e.foe] = true
                    if (e.source == SiegeSimulator.Source.DEFENDER && fresh && e.defender in defActing.indices) defActing[e.defender] = true
                    if (inFx) fx += SiegeFx(
                        kind = when (e.source) {
                            SiegeSimulator.Source.TOWER    -> SiegeFxKind.ARROW
                            SiegeSimulator.Source.MAGE     -> SiegeFxKind.SPELL
                            SiegeSimulator.Source.SPIKE    -> SiegeFxKind.SPIKE
                            SiegeSimulator.Source.DEFENDER -> SiegeFxKind.MELEE
                        },
                        age = age, foe = e.foe, defender = e.defender, amount = e.damage, missed = e.missed,
                    )
                    if (e.damage > 0) say(when (e.source) {
                        SiegeSimulator.Source.TOWER    -> SiegeLine.Arrows(foe, e.damage)
                        SiegeSimulator.Source.MAGE     -> SiegeLine.Spell(foe, e.damage)
                        SiegeSimulator.Source.SPIKE    -> SiegeLine.Spike(foe, e.damage)
                        SiegeSimulator.Source.DEFENDER -> SiegeLine.DefenderHit(e.defender, foe, e.damage)
                    })
                }
                is SiegeSimulator.Pour -> {
                    for ((i, dmg) in e.hits) if (i in foeHp.indices) {
                        foeHp[i] -= dmg
                        if (dmg > 0 && fresh) foeHurt[i] = true
                        if (inFx) fx += SiegeFx(SiegeFxKind.OIL, age, foe = i, amount = dmg)
                    }
                    say(SiegeLine.Oil(e.hits.size))
                }
                is SiegeSimulator.FoeAttack -> {
                    val foe = foes.getOrNull(e.foe) ?: continue
                    if (e.defender < 0) {
                        wall -= e.damage
                        if (e.damage > 0) {
                            if (fresh) wallHurt = true
                            if (inFx) fx += SiegeFx(SiegeFxKind.WALL_HIT, age, foe = e.foe, amount = e.damage)
                            say(SiegeLine.WallHit(foe, e.damage))
                        }
                    } else if (e.defender in defHp.indices) {
                        defHp[e.defender] -= e.damage
                        if (inFx) fx += SiegeFx(SiegeFxKind.DEFENDER_HIT, age, foe = e.foe, defender = e.defender, amount = e.damage, missed = e.missed)
                        if (e.damage > 0) { if (fresh) defHurt[e.defender] = true; say(SiegeLine.FoeHit(foe, e.defender, e.damage)) }
                    }
                }
                is SiegeSimulator.FoeDown -> foes.getOrNull(e.foe)?.let {
                    foeDown[e.foe] = true
                    if (inFx) fx += SiegeFx(SiegeFxKind.FOE_DOWN, age, foe = e.foe)
                    say(SiegeLine.FoeDown(it))
                }
                is SiegeSimulator.DefenderDown -> if (e.defender in defHp.indices) {
                    defHp[e.defender] = 0
                    if (inFx) fx += SiegeFx(SiegeFxKind.DEFENDER_DOWN, age, defender = e.defender)
                    say(SiegeLine.DefenderDown(e.defender))
                }
                is SiegeSimulator.Break -> {
                    // Breaks last a few rounds, so their numbers float a little longer.
                    if (age < fxWindow * 2) {
                        if (e.repaired > 0) fx += SiegeFx(SiegeFxKind.REPAIR, age, amount = e.repaired)
                        if (e.fed > 0) fx += SiegeFx(SiegeFxKind.MEAL, age, amount = e.fed)
                    }
                    if (e.repaired > 0 || e.fed > 0) say(SiegeLine.Break(e.repaired, e.fed, e.revived))
                }
                is SiegeSimulator.End -> { held = e.held; say(if (e.held) SiegeLine.Held else SiegeLine.Breached) }
                is SiegeSimulator.WaveStart -> Unit
            }
        }
        val since = if (start != null) pos - start.tick else 0.0
        val atWall = start != null && since >= SiegeSimulator.APPROACH
        val over = held != null || (endTime != null && pos >= endTime)
        val anyStanding = foeHp.any { it > 0 }
        return SiegeView(
            wave      = start?.number ?: 0,
            waves     = start?.waves ?: 0,
            wallHp    = wall.coerceIn(0, setup.wallHp),
            wallMax   = setup.wallHp,
            foes      = foes.mapIndexed { i, f -> SiegeFoeView(f, foeHp[i].coerceIn(0, f.maxHp), atWall, foeDown[i], foeHurt[i]) },
            defenders = garrison.mapIndexed { i, d -> SiegeDefenderView(d, defHp[i].coerceIn(0, d.maxHp), defHp[i] <= 0, defHurt[i], defActing[i]) },
            lines     = lines.toList(),
            wallHurt  = wallHurt,
            finished  = pos >= lastTime,
            held      = held,
            phase     = when {
                over         -> SiegePhase.OVER
                !anyStanding -> SiegePhase.CLEARED
                atWall       -> SiegePhase.AT_WALL
                else         -> SiegePhase.APPROACH
            },
            approach  = (since / SiegeSimulator.APPROACH).toFloat().coerceIn(0f, 1f),
            sinceWave = since,
            sinceEnd  = endTime?.let { (pos - it).coerceAtLeast(0.0) } ?: 0.0,
            kills     = upperBound(killTimes, pos),
            fx        = fx,
        )
    }
}
