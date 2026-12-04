package com.fantasyidler.simulator

import com.fantasyidler.data.model.PlayerFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlotHoeingTest {

    private val t0 = 1_000_000L
    private val week = PlotHoeing.DURATION_MS

    @Test
    fun `hoeing needs maxed farming prestige`() {
        assertFalse(PlotHoeing.canStart(PlayerFlags(), prestigeMaxed = false, now = t0))
        assertTrue(PlotHoeing.canStart(PlayerFlags(), prestigeMaxed = true, now = t0))
    }

    @Test
    fun `a started plot locks planting for exactly seven days`() {
        val flags = PlotHoeing.start(PlayerFlags(), t0)
        assertTrue(PlotHoeing.isHoeing(flags, t0 + week - 1))
        assertFalse(PlotHoeing.isHoeing(flags, t0 + week))
        assertFalse(PlotHoeing.canStart(flags, prestigeMaxed = true, now = t0 + 1))
    }

    @Test
    fun `a finished plot counts before it is recorded`() {
        val flags = PlotHoeing.start(PlayerFlags(), t0)
        assertEquals(0, PlotHoeing.effectiveHoedPlots(flags, t0 + week - 1))
        assertEquals(1, PlotHoeing.effectiveHoedPlots(flags, t0 + week))
        val recorded = PlotHoeing.finish(flags, t0 + week)
        assertEquals(1, recorded.hoedPlots)
        assertEquals(0L, recorded.plotHoeingEndsAt)
        assertEquals(1, PlotHoeing.effectiveHoedPlots(recorded, t0 + week))
    }

    @Test
    fun `starting the next plot records the finished one first`() {
        val done = PlotHoeing.start(PlayerFlags(hoedPlots = 2), t0)
        val next = PlotHoeing.start(done, t0 + week)
        assertEquals(3, next.hoedPlots)
        assertEquals(t0 + 2 * week, next.plotHoeingEndsAt)
    }

    @Test
    fun `stopping mid-way loses the plot but stopping after it finished keeps it`() {
        val flags = PlotHoeing.start(PlayerFlags(hoedPlots = 1), t0)
        val stopped = PlotHoeing.stop(flags, t0 + week / 2)
        assertEquals(1, stopped.hoedPlots)
        assertFalse(PlotHoeing.isHoeing(stopped, t0 + week / 2))

        val late = PlotHoeing.stop(flags, t0 + week)
        assertEquals(2, late.hoedPlots)
    }

    @Test
    fun `no more than seven plots can be hoed`() {
        val max = PlayerFlags(hoedPlots = PlotHoeing.MAX_HOED_PLOTS)
        assertFalse(PlotHoeing.canStart(max, prestigeMaxed = true, now = t0))

        // The seventh plot finishing but not yet recorded also blocks an eighth.
        val lastOne = PlotHoeing.start(PlayerFlags(hoedPlots = PlotHoeing.MAX_HOED_PLOTS - 1), t0)
        assertFalse(PlotHoeing.canStart(lastOne, prestigeMaxed = true, now = t0 + week))
        assertEquals(PlotHoeing.MAX_HOED_PLOTS, PlotHoeing.effectiveHoedPlots(lastOne, t0 + week))
    }
}
