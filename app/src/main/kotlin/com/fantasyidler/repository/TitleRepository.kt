package com.fantasyidler.repository

import com.fantasyidler.data.model.HardMode
import com.fantasyidler.data.model.HardModeState
import com.fantasyidler.util.withAppLocale

import android.content.Context
import com.fantasyidler.R
import com.fantasyidler.data.db.dao.QuestProgressDao
import com.fantasyidler.data.model.MainStory
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.ui.viewmodel.TitleCatalog
import com.fantasyidler.ui.viewmodel.TowerViewModel
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TitleRepository @Inject constructor(
    private val playerRepo: PlayerRepository,
    private val gameData: GameDataRepository,
    private val questProgressDao: QuestProgressDao,
    private val guildRepo: GuildRepository,
) {
    companion object {
        private val SKILL_TITLES = mapOf(
            "smithing"     to "master_smith",
            "cooking"      to "head_chef",
            "mining"       to "master_miner",
            "fishing"      to "master_angler",
            "woodcutting"  to "master_woodcutter",
            "fletching"    to "master_fletcher",
            "crafting"     to "master_artisan",
            "runecrafting" to "runemaster",
            "herblore"     to "master_herbalist",
            "construction" to "master_builder",
            "enchanting"   to "master_enchanter",
            "prayer"       to "devout",
            "thieving"     to "master_thief",
            "firemaking"   to "flamekeeper",
            "slayer"       to "slayer",
        )
        private val GUILD_TITLES = mapOf(
            "warriors"   to "warlord",
            "archers"    to "marksman",
            "mages"      to "archmage",
            "mercantile" to "merchant_prince",
            "agility"    to "pathfinder",
            "farming"    to "master_farmer",
        )
    }

    /** Pure: which title ids the player currently qualifies for, given their state. */
    fun computeUnlocked(flags: PlayerFlags, completedQuestIds: Set<String>, hard: HardModeState = HardModeState()): Set<String> {
        val unlocked = mutableSetOf<String>()
        for ((skill, titleId) in SKILL_TITLES) {
            val chainIds = gameData.quests.values.filter { it.skill == skill }.map { it.id }
            if (chainIds.isNotEmpty() && chainIds.all { it in completedQuestIds }) unlocked += titleId
        }
        // Only always-available bosses count: seasonal bosses vanish with their event,
        // monument-gated bosses sit behind a 1B coin wall, raid bosses require a paid
        // mercenary party, and the story boss exists only for players who began the
        // optional main story, so none of them can gate Godslayer.
        val coreBosses = gameData.bosses.values.filter { it.eventKey == null && !it.requiresMonument && !it.raid && !it.requiresStory }
        if (coreBosses.isNotEmpty() && coreBosses.all { (flags.enemyKills[it.id] ?: 0) > 0 }) {
            unlocked += "godslayer"
        }
        // Hard Mode: every Conqueror's Mark, and every Awakened boss defeated.
        if (hard.marks.size >= HardMode.LADDER.size) unlocked += HardMode.TITLE_UNBROKEN
        if (HardMode.AWAKENED.all { (flags.enemyKills[it.awakenedKey] ?: 0) > 0 }) unlocked += HardMode.TITLE_AWAKENED_GODSLAYER
        if (flags.monumentTier >= 5) unlocked += MonumentRepository.PATRON_TITLE_ID
        val trainers = gameData.petArena.trainers
        if (trainers.isNotEmpty() && trainers.all { it.id in flags.petBadges }) unlocked += PetArenaRepository.CHAMPION_TITLE
        if (flags.petUltimateWins > 0) unlocked += PetArenaRepository.ULTIMATE_TITLE
        for ((threat, titleId) in SiegeRepository.TITLES) if (flags.siegeBestThreat >= threat) unlocked += titleId
        for ((floor, titleId) in TowerViewModel.TITLES) if (flags.towerBestFloor >= floor) unlocked += titleId
        unlocked += MainStory.titlesEarned(flags.storyStarted, flags.storyChapter)
        for (banner in flags.seasonalBannersEarned) unlocked += "seasonal_${banner.eventId}"
        for ((guild, titleId) in GUILD_TITLES) {
            if (guildRepo.guildLevel(guild, flags.guildDailyTierCounts, completedQuestIds) >= GuildRepository.DAILIES_REQUIRED_PER_TIER.size) {
                unlocked += titleId
            }
        }
        return unlocked
    }

    /** Ratchets [PlayerFlags.unlockedTitles] forward with any newly-qualifying titles; never removes any. */
    suspend fun syncUnlockedTitles() {
        val completedQuestIds = questProgressDao.getAllProgress().filter { it.completed }.map { it.questId }.toSet()
        val hard = playerRepo.getHardModeState()
        playerRepo.updateFlagsAtomically { flags ->
            val merged = flags.unlockedTitles + computeUnlocked(flags, completedQuestIds, hard)
            if (merged.size != flags.unlockedTitles.size) flags.copy(unlockedTitles = merged) else flags
        }
    }

    /** Resolves an equipped title id to its localized display name, or null (e.g. "None" equipped). */
    fun displayName(context: Context, id: String?, flags: PlayerFlags): String? {
        if (id == null) return null
        TitleCatalog.ALL.find { it.id == id }?.let { return context.withAppLocale().getString(it.nameRes) }
        if (id.startsWith("seasonal_")) {
            val eventId = id.removePrefix("seasonal_")
            val earned = flags.seasonalBannersEarned.find { it.eventId == eventId } ?: return null
            val shortName = earned.eventDisplayName.ifBlank { gameData.seasonalEventRun(eventId)?.displayName ?: return null }
            return context.withAppLocale().getString(R.string.title_seasonal_champion_of, shortName)
        }
        return null
    }

    suspend fun equipTitle(id: String?) {
        playerRepo.updateFlagsAtomically { flags ->
            flags.copy(equippedTitle = id?.takeIf { it in flags.unlockedTitles })
        }
    }
}
