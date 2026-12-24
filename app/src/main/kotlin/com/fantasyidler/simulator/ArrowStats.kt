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
        // Hard Mode drop only (rungs 9 to 12); can't be fletched.
        "wyrmfang_arrow"   to 66,
    )

    /** Every arrow tier, strongest first: the order loadouts fall back through. */
    val TIERS_BEST_FIRST: List<String> = listOf(
        "wyrmfang_arrow", "runite_arrow", "adamantite_arrow", "mithril_arrow",
        "steel_arrow", "iron_arrow", "bronze_arrow",
    )
}
