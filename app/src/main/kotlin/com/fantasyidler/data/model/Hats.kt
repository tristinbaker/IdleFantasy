package com.fantasyidler.data.model

import com.fantasyidler.simulator.TowerScaling
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Cosmetic hats, stored under [FeatureKeys.HATS] in [Player.featureState]. */
@Serializable
data class HatsState(
    /** Boss and Awakened crowns found. The Santa Hat and Tower Crown are never stored here. */
    @SerialName("owned") val owned: Set<String> = emptySet(),
    /** Hat on the character's head; null is bare. Only read once [chosen]. */
    @SerialName("equipped") val equipped: String? = null,
    /**
     * False until the player first saves a hat in the character editor. Until then the old
     * "Show crown" switch decides, so nobody's character changes when hats arrive.
     */
    @SerialName("chosen") val chosen: Boolean = false,
)

/**
 * Every hat, in picker order. Ids are a save format: never rename one. [x]/[y] place the sprite
 * on the 64x36 character frame for most races (small races sit 2 rows lower).
 */
object Hats {
    data class Def(
        val id: String,
        val sprite: String,
        val w: Int,
        val h: Int,
        val x: Int,
        val y: Int,
        /** The boss whose wins roll for this crown; null for the Santa Hat and Tower Crown. */
        val bossKey: String? = null,
    )

    const val SANTA = "santa_hat"
    const val TOWER = "tower_crown"

    const val BOSS_CROWN_CHANCE = 1.0 / 5_000
    const val AWAKENED_CROWN_CHANCE = 1.0 / 10_000

    private const val DIR = "sprites/characters/generic"

    /** Regular bosses with a crown. Last Elder is a one-off fight, so a rare roll could never land. */
    private val CROWN_BOSSES = listOf(
        "king_black_dragon", "demon_lord", "kraken", "balrog", "void_sovereign", "sol_invictus",
        "the_hollow_king", "the_vault_guardian", "obsidian_colossus", "brood_empress", "the_world_ender",
        "sea_serpent", "the_rime_wyrm", "the_thorn_queen", "kurzul",
    )

    private fun crown(id: String, bossKey: String) = Def(id, "$DIR/hats/$id.png", 15, 9, 22, 5, bossKey)

    val ALL: List<Def> = listOf(
        Def(SANTA, "$DIR/crown/santa_hat.png", 25, 14, 20, 1),
        Def(TOWER, "$DIR/crown/crown.png", 13, 7, 23, 7),
    ) + CROWN_BOSSES.map { crown("crown_$it", it) } +
        HardMode.AWAKENED.map { crown("crown_awakened_${it.bossKey}", it.awakenedKey) }

    fun def(id: String?): Def? = id?.let { key -> ALL.firstOrNull { it.id == key } }

    /** The crown a win against [bossKey] rolls for, with its chance; null when that boss has none. */
    fun crownDrop(bossKey: String): Pair<Def, Double>? {
        val d = ALL.firstOrNull { it.bossKey == bossKey } ?: return null
        return d to if (HardMode.isAwakened(bossKey)) AWAKENED_CROWN_CHANCE else BOSS_CROWN_CHANCE
    }

    fun towerCrownEarned(towerBestFloor: Int): Boolean = towerBestFloor >= TowerScaling.SUMMIT_FLOOR

    fun owns(state: HatsState, towerBestFloor: Int, id: String): Boolean = when (id) {
        SANTA -> true
        TOWER -> towerCrownEarned(towerBestFloor)
        else  -> id in state.owned
    }

    /** The hat the character wears, ignoring the December 25 Santa Hat (a display rule). */
    fun worn(state: HatsState, flags: PlayerFlags): String? =
        if (!state.chosen) TOWER.takeIf { towerCrownEarned(flags.towerBestFloor) && flags.showCrown }
        else state.equipped?.takeIf { owns(state, flags.towerBestFloor, it) }

    /** Picker rows: every hat with whether it's owned. The Tower Crown stays out until earned. */
    fun pickerOptions(state: HatsState, towerBestFloor: Int): List<Pair<Def, Boolean>> =
        ALL.filter { it.id != TOWER || towerCrownEarned(towerBestFloor) }
            .map { it to owns(state, towerBestFloor, it.id) }
}
