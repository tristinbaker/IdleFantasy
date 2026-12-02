package com.fantasyidler.repository

import com.fantasyidler.data.model.CloudSyncState
import com.fantasyidler.repository.CloudSyncRepository.Action
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which way a sync goes ([CloudSyncRepository.decide]). */
class CloudSyncDecisionTest {

    private val synced = CloudSyncState(key = "K", revision = 3, hash = "h3")

    @Test
    fun `nothing uploaded yet means upload`() {
        assertEquals(Action.PUSH, CloudSyncRepository.decide(CloudSyncState(key = "K"), null, "h"))
    }

    @Test
    fun `an unchanged cloud copy uploads local changes and otherwise does nothing`() {
        assertEquals(Action.NOTHING, CloudSyncRepository.decide(synced, 3, "h3"))
        assertEquals(Action.PUSH, CloudSyncRepository.decide(synced, 3, "h4"))
    }

    @Test
    fun `a newer cloud copy downloads unless this device was played since its last upload`() {
        assertEquals(Action.PULL, CloudSyncRepository.decide(synced, 4, "h3"))
        // Changes from background alarms alone don't count as play.
        assertEquals(Action.PULL, CloudSyncRepository.decide(synced, 4, "changed"))
        assertEquals(Action.CONFLICT, CloudSyncRepository.decide(synced.copy(unpushed = true), 4, "changed"))
        // Opened but nothing changed: nothing to lose, so take the cloud copy.
        assertEquals(Action.PULL, CloudSyncRepository.decide(synced.copy(unpushed = true), 4, "h3"))
    }
}
