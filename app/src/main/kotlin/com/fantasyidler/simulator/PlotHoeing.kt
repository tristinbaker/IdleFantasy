package com.fantasyidler.simulator

import com.fantasyidler.data.model.PlayerFlags

/**
 * Hoe a New Plot: once farming prestige is maxed, the player can spend 7 days hoeing one
 * extra plot at a time, up to [MAX_HOED_PLOTS]. Planting is locked while a plot is being
 * hoed; crops already in the ground keep growing and can still be harvested.
 *
 * A plot whose timer has run out counts straight away, before [finish] records it, so the
 * new plot shows up on time even if nothing was running when the timer ended.
 */
object PlotHoeing {
    /** Fixed count, so plots from the Garden or Monument built later are never wasted (8 + 7 = 15). */
    const val MAX_HOED_PLOTS = 7
    const val DURATION_MS = 7L * 24 * 60 * 60 * 1000

    fun isHoeing(flags: PlayerFlags, now: Long): Boolean = flags.plotHoeingEndsAt > now

    fun isFinished(flags: PlayerFlags, now: Long): Boolean =
        flags.plotHoeingEndsAt in 1..now

    fun effectiveHoedPlots(flags: PlayerFlags, now: Long): Int =
        (flags.hoedPlots + if (isFinished(flags, now)) 1 else 0).coerceIn(0, MAX_HOED_PLOTS)

    fun canStart(flags: PlayerFlags, prestigeMaxed: Boolean, now: Long): Boolean =
        prestigeMaxed && !isHoeing(flags, now) && effectiveHoedPlots(flags, now) < MAX_HOED_PLOTS

    /** Records a finished plot, then starts the next one. Call only when [canStart] holds. */
    fun start(flags: PlayerFlags, now: Long): PlayerFlags =
        finish(flags, now).copy(plotHoeingEndsAt = now + DURATION_MS)

    fun finish(flags: PlayerFlags, now: Long): PlayerFlags =
        if (isFinished(flags, now)) {
            flags.copy(hoedPlots = (flags.hoedPlots + 1).coerceAtMost(MAX_HOED_PLOTS), plotHoeingEndsAt = 0L)
        } else flags

    /** Abandons a plot still being hoed; a plot that already finished is kept. */
    fun stop(flags: PlayerFlags, now: Long): PlayerFlags =
        if (isHoeing(flags, now)) flags.copy(plotHoeingEndsAt = 0L) else finish(flags, now)
}
