package com.fantasyidler.simulator

import com.fantasyidler.data.model.PlayerFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlotHoeingTest {

    private val t0 = 1_000_000L
    private val span = PlotHoeing.DURATION_MS

    @Test
    fun `hoeing needs maxed farming prestige`() {
        assertFalse(PlotHoeing.canStart(PlayerFlags(), prestigeMaxed = false, now = t0))
        assertTrue(PlotHoeing.canStart(PlayerFlags(), prestigeMaxed = true, now = t0))
    }

    @Test
    fun `a 2_2_1 seven-day run loses four days, once`() {
        val day = 24L * 60 * 60 * 1000
        // 2.2.1 saved only the end time, 7 days after the start.
        val legacy = PlayerFlags(plotHoeingEndsAt = t0 + 7 * day)
        assertTrue(PlotHoeing.isLegacy(legacy))
        assertEquals(t0 + 3 * day, PlotHoeing.endsAt(legacy))
        assertTrue(PlotHoeing.isHoeing(legacy, t0 + 3 * day - 1))
        assertFalse(PlotHoeing.isHoeing(legacy, t0 + 3 * day))

        val fixed = PlotHoeing.fixLegacy(legacy)
        assertFalse(PlotHoeing.isLegacy(fixed))
        assertEquals(t0 + 3 * day, fixed.plotHoeingEndsAt)
        assertEquals(fixed, PlotHoeing.fixLegacy(fixed))
    }

    @Test
    fun `a 2_2_1 run older than three days is already finished`() {
        val day = 24L * 60 * 60 * 1000
        val legacy = PlayerFlags(plotHoeingEndsAt = t0 + 7 * day)
        assertEquals(1, PlotHoeing.effectiveHoedPlots(legacy, t0 + 5 * day))
        assertEquals(1, PlotHoeing.finish(legacy, t0 + 5 * day).hoedPlots)
    }

    @Test
    fun `new runs take three days and are never treated as 2_2_1 runs`() {
        val flags = PlotHoeing.start(PlayerFlags(), t0)
        assertEquals(3L * 24 * 60 * 60 * 1000, PlotHoeing.DURATION_MS)
        assertFalse(PlotHoeing.isLegacy(flags))
        assertEquals(t0 + PlotHoeing.DURATION_MS, PlotHoeing.endsAt(flags))
    }

    @Test
    fun `a started plot locks planting for exactly the hoeing time`() {
        val flags = PlotHoeing.start(PlayerFlags(), t0)
        assertTrue(PlotHoeing.isHoeing(flags, t0 + span - 1))
        assertFalse(PlotHoeing.isHoeing(flags, t0 + span))
        assertFalse(PlotHoeing.canStart(flags, prestigeMaxed = true, now = t0 + 1))
    }

    @Test
    fun `a finished plot counts before it is recorded`() {
        val flags = PlotHoeing.start(PlayerFlags(), t0)
        assertEquals(0, PlotHoeing.effectiveHoedPlots(flags, t0 + span - 1))
        assertEquals(1, PlotHoeing.effectiveHoedPlots(flags, t0 + span))
        val recorded = PlotHoeing.finish(flags, t0 + span)
        assertEquals(1, recorded.hoedPlots)
        assertEquals(0L, recorded.plotHoeingEndsAt)
        assertEquals(1, PlotHoeing.effectiveHoedPlots(recorded, t0 + span))
    }

    @Test
    fun `starting the next plot records the finished one first`() {
        val done = PlotHoeing.start(PlayerFlags(hoedPlots = 2), t0)
        val next = PlotHoeing.start(done, t0 + span)
        assertEquals(3, next.hoedPlots)
        assertEquals(t0 + 2 * span, next.plotHoeingEndsAt)
    }

    @Test
    fun `stopping mid-way loses the plot but stopping after it finished keeps it`() {
        val flags = PlotHoeing.start(PlayerFlags(hoedPlots = 1), t0)
        val stopped = PlotHoeing.stop(flags, t0 + span / 2)
        assertEquals(1, stopped.hoedPlots)
        assertFalse(PlotHoeing.isHoeing(stopped, t0 + span / 2))

        val late = PlotHoeing.stop(flags, t0 + span)
        assertEquals(2, late.hoedPlots)
    }

    @Test
    fun `no more than seven plots can be hoed`() {
        val max = PlayerFlags(hoedPlots = PlotHoeing.MAX_HOED_PLOTS)
        assertFalse(PlotHoeing.canStart(max, prestigeMaxed = true, now = t0))

        // The seventh plot finishing but not yet recorded also blocks an eighth.
        val lastOne = PlotHoeing.start(PlayerFlags(hoedPlots = PlotHoeing.MAX_HOED_PLOTS - 1), t0)
        assertFalse(PlotHoeing.canStart(lastOne, prestigeMaxed = true, now = t0 + span))
        assertEquals(PlotHoeing.MAX_HOED_PLOTS, PlotHoeing.effectiveHoedPlots(lastOne, t0 + span))
    }
}
