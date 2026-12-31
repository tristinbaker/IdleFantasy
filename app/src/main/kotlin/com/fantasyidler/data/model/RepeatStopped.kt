package com.fantasyidler.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Stored under [FeatureKeys.REPEAT_STOPPED]: the chain is cleared before collection, so the summary would otherwise never learn about the cancelled runs. */
@Serializable
data class RepeatStopped(
    @SerialName("dungeon_runs") val dungeonRuns: Int = 0,
    @SerialName("boss_fights") val bossFights: Int = 0,
)
