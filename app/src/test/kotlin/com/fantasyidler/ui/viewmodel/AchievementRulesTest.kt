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

    private fun state(pets: List<OwnedPet> = emptyList(), flags: PlayerFlags = PlayerFlags()) = AchievementState(
        levels = emptyMap(), pets = pets, flags = flags, equipped = emptyMap(),
        completedQuests = 0, enchantMult = 1.0, gameData = gameData,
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
}
