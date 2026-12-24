package com.fantasyidler.ui.viewmodel

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fantasyidler.data.model.OwnedPet
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.repository.GameDataRepository
import com.fantasyidler.repository.HiddenAchievements
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Regular achievements stay earned once saved, even after the condition stops holding. */
@RunWith(AndroidJUnit4::class)
@Config(manifest = Config.NONE, sdk = [34])
class AchievementRulesTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val gameData = GameDataRepository(context, Json { ignoreUnknownKeys = true })

    private fun state(pets: List<OwnedPet> = emptyList(), flags: PlayerFlags = PlayerFlags(),
                      hard: com.fantasyidler.data.model.HardModeState = com.fantasyidler.data.model.HardModeState()) = AchievementState(
        levels = emptyMap(), pets = pets, flags = flags, equipped = emptyMap(),
        completedQuests = 0, enchantMult = 1.0, gameData = gameData, hard = hard,
    )

    private val petAll get() = AchievementRules.ALL.first { it.id == "pet_all" }

    @Test
    fun `ids are unique and never collide with hidden achievements`() {
        assertEquals(AchievementRules.ALL.size, AchievementRules.IDS.size)
        assertTrue((AchievementRules.IDS intersect HiddenAchievements.ALL.toSet()).isEmpty())
    }

    @Test
    fun `owning every pet is newly earned`() {
        val all = gameData.pets.keys.map { OwnedPet(id = it) }
        assertTrue("pet_all" in AchievementRules.newlyEarned(state(pets = all)))
    }

    @Test
    fun `a saved unlock survives a new pet being added`() {
        val missingOne = gameData.pets.keys.drop(1).map { OwnedPet(id = it) }
        val unsaved = state(pets = missingOne)
        assertFalse(AchievementRules.isUnlocked(petAll, unsaved))

        val saved = state(pets = missingOne, flags = PlayerFlags(hiddenAchievements = mapOf("pet_all" to 1L)))
        assertTrue(AchievementRules.isUnlocked(petAll, saved))
        assertFalse("pet_all" in AchievementRules.newlyEarned(saved))
    }

    private fun earned(id: String, st: AchievementState) = AchievementRules.ALL.single { it.id == id }.isEarned(st)

    @Test
    fun `Trials achievements follow the Hard Mode state and Awakened kills`() {
        val hm = com.fantasyidler.data.model.HardMode
        val none = state()
        for (id in listOf("trials_first_mark", "trials_unbroken", "trials_tempered", "trials_forged_anew", "trials_awakened",
                          "trials_awakened_godslayer", "trials_voidbreaker", "trials_set_in_stone")) assertFalse(id, earned(id, none))
        val oneMark = state(hard = com.fantasyidler.data.model.HardModeState(marks = setOf(hm.LADDER.first())))
        assertTrue(earned("trials_first_mark", oneMark))
        assertFalse(earned("trials_unbroken", oneMark))
        assertTrue(earned("trials_unbroken", state(hard = com.fantasyidler.data.model.HardModeState(marks = hm.LADDER.toSet()))))
        val tempers = (1..12).associate { "item$it" to 3 }
        assertTrue(earned("trials_forged_anew", state(hard = com.fantasyidler.data.model.HardModeState(tempers = tempers))))
        assertFalse(earned("trials_forged_anew", state(hard = com.fantasyidler.data.model.HardModeState(tempers = tempers - "item1"))))
        assertTrue(earned("trials_tempered", state(hard = com.fantasyidler.data.model.HardModeState(tempers = mapOf("x" to 3)))))
        assertTrue(earned("trials_set_in_stone", state(hard = com.fantasyidler.data.model.HardModeState(sockets = (1..12).associate { "i$it" to "opal" }))))
        assertTrue(earned("trials_awakened", state(hard = com.fantasyidler.data.model.HardModeState(awakened = setOf("awakened_balrog_whip")))))
        val allKills = hm.AWAKENED.associate { it.awakenedKey to 1 }
        assertTrue(earned("trials_awakened_godslayer", state(flags = PlayerFlags(enemyKills = allKills))))
        assertFalse(earned("trials_awakened_godslayer", state(flags = PlayerFlags(enemyKills = allKills - "awakened_kraken"))))
        assertTrue(earned("trials_voidbreaker", state(flags = PlayerFlags(enemyKills = mapOf("awakened_void_sovereign" to 1)))))
    }
}
