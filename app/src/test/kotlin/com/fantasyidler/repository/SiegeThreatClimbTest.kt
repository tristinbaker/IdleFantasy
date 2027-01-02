package com.fantasyidler.repository

import com.fantasyidler.simulator.SiegeSimulator
import org.junit.Assert.assertEquals
import org.junit.Test

/** A hold can't climb past the next warlord level, so strong towns still meet every warlord. */
class SiegeThreatClimbTest {

    private fun held(wall: Int) = SiegeSimulator.Outcome(held = true, wallLeft = wall, wallMax = 1000, kills = 0, wavesCleared = 3, waves = 3)
    private val clean = held(1000)    // +3
    private val solid = held(500)     // +2
    private val breached = held(0).copy(held = false)

    @Test fun `a clean hold stops on the next warlord level`() {
        assertEquals(95, SiegeRepository.nextThreat(94, clean))
        assertEquals(95, SiegeRepository.nextThreat(93, clean))
        assertEquals(95, SiegeRepository.nextThreat(92, clean))
    }

    @Test fun `climbs below the next warlord level are unchanged`() {
        assertEquals(94, SiegeRepository.nextThreat(91, clean))
        assertEquals(93, SiegeRepository.nextThreat(91, solid))
    }

    @Test fun `holding a warlord level climbs normally toward the next one`() {
        assertEquals(98, SiegeRepository.nextThreat(95, clean))
        assertEquals(100, SiegeRepository.nextThreat(98, clean))
    }

    @Test fun `a breach still drops one and never below one`() {
        assertEquals(94, SiegeRepository.nextThreat(95, breached))
        assertEquals(1, SiegeRepository.nextThreat(1, breached))
    }

    @Test fun `every warlord level is reachable by clean holds from threat 1`() {
        var threat = 1
        val visited = mutableSetOf<Int>()
        while (threat < 150) {
            visited += threat
            threat = SiegeRepository.nextThreat(threat, clean)
        }
        for (w in 5..145 step 5) assertEquals("warlord $w", true, w in visited)
    }
}
