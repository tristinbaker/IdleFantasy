package com.fantasyidler.repository

import com.fantasyidler.data.json.DungeonData
import com.fantasyidler.data.model.FeatureKeys
import com.fantasyidler.data.model.HardMode
import com.fantasyidler.data.model.HardModeState
import com.fantasyidler.data.model.Player
import com.fantasyidler.data.model.PlayerFlags
import javax.inject.Inject
import javax.inject.Singleton

/** Hard Mode ladder progress, kept in the player's feature state under [FeatureKeys.HARD_MODE]. */
@Singleton
class HardModeRepository @Inject constructor(
    private val playerRepo: PlayerRepository,
) {
    fun state(player: Player): HardModeState =
        playerRepo.readFeature(player, FeatureKeys.HARD_MODE, HardModeState.serializer(), HardModeState())

    suspend fun state(): HardModeState = state(playerRepo.getOrCreatePlayer())

    suspend fun isUnlocked(dungeonKey: String): Boolean = HardMode.isUnlocked(state(), dungeonKey)

    /** The Hard dungeon as it simulates today (Hellforged gets the day's immune style). */
    fun dungeonForStart(dungeon: DungeonData, flags: PlayerFlags): DungeonData =
        HardMode.forStart(dungeon, playerRepo.gameDay(flags.dailyResetHour))
}
