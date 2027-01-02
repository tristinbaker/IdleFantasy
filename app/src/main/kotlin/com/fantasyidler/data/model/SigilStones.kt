package com.fantasyidler.data.model

/**
 * Sigil Stones embedded in Elder armor (`PlayerFlags.embeddedSigils`). Each embedded stone adds
 * [PCT_PER_STONE] to its effect and duplicates stack linearly. They count whether or not the
 * piece is worn, on the mainland and the isle alike, ironmen included.
 */
object SigilStones {
    const val PCT_PER_STONE = 5

    const val SAPPHIRE = "elder_sapphire" // XP gain
    const val RUBY     = "elder_ruby"     // coin drops
    const val EMERALD  = "elder_emerald"  // general loot
    const val AMETHYST = "elder_amethyst" // Elder Essence
    const val TOPAZ    = "elder_topaz"    // Ancient Sigil drops
    const val DIAMOND  = "elder_diamond"  // Elder Bone drops

    /** Display order for the Bonuses page. */
    val ALL = listOf(SAPPHIRE, RUBY, EMERALD, AMETHYST, TOPAZ, DIAMOND)

    fun count(embedded: Map<String, String>, stone: String): Int = embedded.values.count { it == stone }

    /** 1.0 plus this stone's stacked bonus. */
    fun mult(embedded: Map<String, String>, stone: String): Double =
        1.0 + count(embedded, stone) * PCT_PER_STONE / 100.0
}
