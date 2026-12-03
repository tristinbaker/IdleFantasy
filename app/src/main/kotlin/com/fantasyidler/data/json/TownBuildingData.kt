package com.fantasyidler.data.json

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class TownBuildingData(
    val key: String,
    val tiers: List<TownBuildingTierData>,
    /** "town" for the town's own buildings, "defense" for the siege defenses (2.2.0). */
    val category: String = "town",
) {
    val isDefense: Boolean get() = category == "defense"
}

@Serializable
data class TownBuildingTierData(
    @SerialName("construction_level_required") val constructionLevelRequired: Int,
    @SerialName("coin_cost") val coinCost: Long,
    val materials: Map<String, Int>,
    val bonuses: Map<String, Double>,
)
