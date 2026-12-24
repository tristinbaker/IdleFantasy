package com.fantasyidler.repository

import com.fantasyidler.data.json.DungeonAffix
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.data.model.SessionFrame
import com.fantasyidler.repository.HiddenAchievements as H
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HardModeHiddenAchievementsTest {
    private fun frame(kills: Int = 0, died: Boolean = false, food: Int = 0, stolen: Int = 0, risen: Boolean = false,
                      hp: Int = 500, maxHp: Int = 990, gear: Map<String, String>? = null) = SessionFrame(
        minute = 1, xpGain = 0, xpBefore = 0, xpAfter = 0, levelBefore = 0, levelAfter = 0, kills = kills, died = died,
        foodConsumed = if (food > 0) mapOf("lavafin" to food) else emptyMap(), stolen = stolen,
        spawnsAfterKills = if (risen) listOf("hard_restless_wight_risen") else emptyList(), hpAfter = hp, maxHp = maxHp, gearAtStart = gear,
    )
    private fun hard(affix: String?) = H.SessionInfo(skillName = "combat", activityKey = "hard_x", hardClearKills = 100, hardAffix = affix)
    private fun got(info: H.SessionInfo, vararg frames: SessionFrame) = H.onSessionCollected(PlayerFlags(), info, frames.toList(), now = 1L).hiddenAchievements.keys

    @Test fun `Iron Stomach needs a clear on little food`() {
        assertTrue(H.IRON_STOMACH in got(hard(null), frame(kills = 100, food = 225)))
        assertFalse(H.IRON_STOMACH in got(hard(null), frame(kills = 100, food = 226)))
        assertFalse(H.IRON_STOMACH in got(hard(null), frame(kills = 99, food = 10)))
        assertFalse(H.IRON_STOMACH in got(hard(null), frame(kills = 100, food = 10, died = true)))
        assertFalse(H.IRON_STOMACH in got(H.SessionInfo(skillName = "combat", activityKey = "farm"), frame(kills = 500)))
    }

    @Test fun `Untouchable and Rest in Pieces only count on their own rungs`() {
        assertTrue(H.UNTOUCHABLE in got(hard(DungeonAffix.CUTPURSE), frame(kills = 100, food = 300, stolen = H.UNTOUCHABLE_MAX_STEALS)))
        assertFalse(H.UNTOUCHABLE in got(hard(DungeonAffix.CUTPURSE), frame(kills = 100, food = 300, stolen = H.UNTOUCHABLE_MAX_STEALS + 1)))
        assertFalse(H.UNTOUCHABLE in got(hard(DungeonAffix.VENOM), frame(kills = 100, food = 300)))
        assertTrue(H.REST_IN_PIECES in got(hard(DungeonAffix.RESTLESS), frame(kills = 100, food = 300)))
        assertFalse(H.REST_IN_PIECES in got(hard(DungeonAffix.RESTLESS), frame(kills = 100, food = 300, risen = true)))
    }

    @Test fun `Poetic Justice and By a Thread need an Awakened win`() {
        val info = H.SessionInfo(skillName = "boss", activityKey = "awakened_balrog", awakenedItem = "awakened_balrog_whip")
        val wearing = mapOf("weapon" to "awakened_balrog_whip")
        assertTrue(H.POETIC_JUSTICE in got(info, frame(kills = 1, gear = wearing)))
        assertFalse(H.POETIC_JUSTICE in got(info, frame(kills = 0, gear = wearing)))
        assertFalse(H.POETIC_JUSTICE in got(info, frame(kills = 1, gear = mapOf("weapon" to "balrog_whip"))))
        assertTrue(H.BY_A_THREAD in got(info, frame(kills = 1, hp = 40)))
        assertFalse(H.BY_A_THREAD in got(info, frame(kills = 1, hp = 60)))
        assertFalse(H.BY_A_THREAD in got(H.SessionInfo(skillName = "boss", activityKey = "balrog"), frame(kills = 1, hp = 40)))
    }
}
