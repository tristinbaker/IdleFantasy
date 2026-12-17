package com.fantasyidler.ui.viewmodel

import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.data.model.QueuedAction
import com.fantasyidler.data.model.SkillSession
import org.junit.Assert.assertEquals
import org.junit.Test

class QueuedActivitiesTest {

    private fun queued(skill: String, key: String, isle: Boolean = false) =
        QueuedAction(skillName = skill, activityKey = key, skillDisplayName = skill, isElderSession = isle)

    private fun session(skill: String, key: String, completed: Boolean = false, isle: Boolean = false, workerSlot: Int = 0) =
        SkillSession(
            sessionId = "s", playerId = 1L, skillName = skill, startedAt = 0L, endsAt = 1L,
            frames = "[]", completed = completed, activityKey = key,
            isElderSession = isle, workerSlot = workerSlot,
        )

    @Test
    fun `counts queue entries and the running session together`() {
        val flags = PlayerFlags().copy(sessionQueue = listOf(queued("construction", "yew_wardrobe"), queued("mining", "iron_ore")))
        val q = QueuedActivities.from(flags, session("construction", "yew_wardrobe"))
        assertEquals(2, q.count("construction", "yew_wardrobe"))
        assertEquals(1, q.count("mining", "iron_ore"))
        assertEquals(0, q.count("mining", "copper_ore"))
    }

    @Test
    fun `completed and worker sessions are not counted`() {
        val flags = PlayerFlags()
        assertEquals(0, QueuedActivities.from(flags, session("mining", "iron_ore", completed = true)).count("mining", "iron_ore"))
        assertEquals(0, QueuedActivities.from(flags, session("mining", "iron_ore", workerSlot = 1)).count("mining", "iron_ore"))
    }

    @Test
    fun `only the current side counts`() {
        val queue = listOf(queued("smithing", "elder_bar", isle = true), queued("smithing", "iron_bar"))
        val mainland = QueuedActivities.from(PlayerFlags().copy(sessionQueue = queue), session("smithing", "elder_bar", isle = true))
        assertEquals(0, mainland.count("smithing", "elder_bar"))
        assertEquals(1, mainland.count("smithing", "iron_bar"))
        val isle = QueuedActivities.from(PlayerFlags().copy(sessionQueue = queue, onElderIsle = true), null)
        assertEquals(1, isle.count("smithing", "elder_bar"))
        assertEquals(0, isle.count("smithing", "iron_bar"))
    }

    @Test
    fun `per-skill total sums duplicates across activities`() {
        val flags = PlayerFlags().copy(sessionQueue = listOf(
            queued("construction", "yew_wardrobe"), queued("construction", "yew_wardrobe"), queued("construction", "oak_chair"),
            queued("cooking", "shrimp"),
        ))
        val q = QueuedActivities.from(flags, null)
        assertEquals(3, q.countForSkill("construction"))
        assertEquals(1, q.countForSkill("cooking"))
    }
}
