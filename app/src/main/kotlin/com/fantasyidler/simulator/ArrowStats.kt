package com.fantasyidler.simulator

/** Ranged strength each arrow adds to a shot: one table for combat, the Tower, loadout previews and town sieges. */
object ArrowStats {
    val STRENGTH_BONUS: Map<String, Int> = mapOf(
        "bronze_arrow"     to 7,
        "iron_arrow"       to 10,
        "steel_arrow"      to 16,
        "mithril_arrow"    to 22,
        "adamantite_arrow" to 31,
        "runite_arrow"     to 49,
    )
}
