package com.fantasyidler.data.model

import com.fantasyidler.data.json.DungeonAffix
import com.fantasyidler.data.json.DungeonData
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Hard Mode progress, stored under [FeatureKeys.HARD_MODE] in [Player.featureState]. */
@Serializable
data class HardModeState(
    /** Hard dungeon key -> clears (survived and reached the kill quota). */
    @SerialName("clears") val clears: Map<String, Int> = emptyMap(),
    /** Hard dungeon key -> every run collected there, cleared or not. */
    @SerialName("runs") val runs: Map<String, Int> = emptyMap(),
    /** Hard dungeon keys whose Conqueror's Mark is earned. */
    @SerialName("marks") val marks: Set<String> = emptySet(),
    /** Hard dungeon key -> most kills in one run. */
    @SerialName("best_kills") val bestKills: Map<String, Int> = emptyMap(),
    /** Item key -> Tempering tier (1 to [Tempering.MAX_TIER]); absent = untempered. */
    @SerialName("tempers") val tempers: Map<String, Int> = emptyMap(),
    /** Item key -> boss gem socketed in it (Tempered III pieces only). */
    @SerialName("sockets") val sockets: Map<String, String> = emptyMap(),
    /** Awakened item keys ever crafted (achievements). */
    @SerialName("awakened") val awakened: Set<String> = emptySet(),
)

/** One Awakened boss and everything tied to it. */
data class AwakenedBoss(
    /** The normal boss whose kills drop the [effigy]. */
    val bossKey: String,
    val awakenedKey: String,
    /** Spent to start one Awakened fight, win or lose. */
    val effigy: String,
    val core: String,
    val gem: String,
    /** Core + this unique crafts [awakenedItem]. */
    val baseItem: String,
    val awakenedItem: String,
)

/** A boss gem's flat bonus on the piece it's socketed in (not multiplied by Tempering). */
data class BossGem(val key: String, val stat: String, val amount: Int)

/** The Hard Mode ladder: the 12 story dungeons rescaled into endgame content, climbed in order. */
object HardMode {
    /** Clears of a rung that earn its Conqueror's Mark (and open the next rung). */
    const val MARK_CLEARS = 30

    /** Rungs in climbing order: the story dungeons in MainStory chapter order. */
    val LADDER: List<String> = listOf(
        "hard_farm", "hard_imp_cavern", "hard_goblin_cave", "hard_spider_den",
        "hard_bandit_camp", "hard_undead_crypt", "hard_fortress_ruins", "hard_orc_stronghold",
        "hard_volcanic_depths", "hard_dragon_lair", "hard_infernal_stronghold", "hard_ancient_temple",
    )

    fun isHard(dungeonKey: String): Boolean = dungeonKey in LADDER

    /** 1-based rung number, or 0 for a dungeon that isn't on the ladder. */
    fun rungOf(dungeonKey: String): Int = LADDER.indexOf(dungeonKey) + 1

    /** Rung 1 is always open; each later rung needs the previous rung's Mark. */
    fun isUnlocked(state: HardModeState, dungeonKey: String): Boolean {
        val i = LADDER.indexOf(dungeonKey)
        return i == 0 || (i > 0 && LADDER[i - 1] in state.marks)
    }

    /** A Hard run counts when the player survived and reached the dungeon's kill quota. */
    fun isClear(dungeon: DungeonData, died: Boolean, kills: Int): Boolean =
        !died && kills >= dungeon.clearKills

    /**
     * The dungeon as it should be simulated on [gameDay]: Hellforged gets the day's immune
     * style, so players know it before starting and queued runs stay predictable.
     */
    fun forStart(dungeon: DungeonData, gameDay: Int): DungeonData {
        val affix = dungeon.affix ?: return dungeon
        if (affix.type != DungeonAffix.HELLFORGED) return dungeon
        return dungeon.copy(affix = affix.copy(immuneStyle = DungeonAffix.hellforgedStyleFor(gameDay)))
    }

    val AWAKENED: List<AwakenedBoss> = listOf(
        AwakenedBoss("king_black_dragon", "awakened_king_black_dragon", "dragon_effigy", "wyrm_core", "ammolite", "dragonbone_longbow", "awakened_dragonbone_longbow"),
        AwakenedBoss("demon_lord", "awakened_demon_lord", "demon_effigy", "hellfire_core", "jade", "amulet_of_fury", "awakened_amulet_of_fury"),
        AwakenedBoss("kraken", "awakened_kraken", "kraken_effigy", "abyssal_core", "abyssal_pearl", "trident_of_the_seas", "awakened_trident_of_the_seas"),
        AwakenedBoss("the_vault_guardian", "awakened_the_vault_guardian", "vault_effigy", "gilded_core", "opal", "gilded_platebody", "awakened_gilded_platebody"),
        AwakenedBoss("balrog", "awakened_balrog", "balrog_effigy", "ember_core", "sunstone", "balrog_whip", "awakened_balrog_whip"),
        AwakenedBoss("void_sovereign", "awakened_void_sovereign", "void_effigy", "void_core", "tanzanite", "void_reaver", "awakened_void_reaver"),
    )
    /** The Awakened Void Sovereign's 1/1000 pet: player sessions run 1 minute shorter, 2 at arena 99. */
    const val NULLWING = "nullwing"

    const val TITLE_UNBROKEN = "unbroken"
    const val TITLE_AWAKENED_GODSLAYER = "awakened_godslayer"

    fun awakenedFor(bossKey: String): AwakenedBoss? = AWAKENED.firstOrNull { it.bossKey == bossKey }
    fun awakenedByKey(awakenedKey: String): AwakenedBoss? = AWAKENED.firstOrNull { it.awakenedKey == awakenedKey }
    fun isAwakened(bossKey: String): Boolean = awakenedByKey(bossKey) != null

    /** Stat keys: the EquipmentData bonus a gem adds to, or "hp" for HP levels (worn only). */
    val GEMS: List<BossGem> = listOf(
        BossGem("jade", "attack", 6),
        BossGem("sunstone", "strength", 6),
        BossGem("tanzanite", "defense", 15),
        BossGem("ammolite", "ranged_strength", 6),
        BossGem("abyssal_pearl", "magic_damage", 3),
        BossGem("opal", "hp", 2),
    )
    fun gem(key: String): BossGem? = GEMS.firstOrNull { it.key == key }

    /** Hard Mode gear, left out of "own every item" checks so nobody loses one they had. */
    val EQUIPMENT_KEYS: Set<String> = AWAKENED.map { it.awakenedItem }.toSet() + "dragonbone_longbow"

    /** [item] with a socketed gem's flat bonus added. */
    fun withGem(item: com.fantasyidler.data.json.EquipmentData, gemKey: String?): com.fantasyidler.data.json.EquipmentData {
        val g = gemKey?.let(::gem) ?: return item
        return when (g.stat) {
            "attack"          -> item.copy(attackBonus = item.attackBonus + g.amount)
            "strength"        -> item.copy(strengthBonus = item.strengthBonus + g.amount)
            "defense"         -> item.copy(defenseBonus = item.defenseBonus + g.amount)
            "ranged_strength" -> item.copy(rangedStrengthBonus = (item.rangedStrengthBonus ?: 0) + g.amount)
            "magic_damage"    -> item.copy(magicDamageBonus = (item.magicDamageBonus ?: 0) + g.amount)
            else              -> item
        }
    }

    /** What one collected run did to the ladder, for the collect summary. */
    data class RunResult(
        val dungeonKey: String,
        val died: Boolean,
        val cleared: Boolean,
        val kills: Int,
        val quota: Int,
        val clears: Int,
        val markEarned: Boolean,
        /** The dungeon held its Mark before this run, so its clears count toward nothing. */
        val alreadyMarked: Boolean = false,
    )

    /**
     * One collect's Hard Mode runs for a single dungeon, folded into at most one line each:
     * [markEarned], else the latest [clears] toward the Mark (null once it is held), plus how
     * many runs [deaths] and [shortRuns] cost. [shortKills]/[quota] describe a lone short run.
     */
    data class RunSummary(
        val dungeonKey: String,
        val markEarned: Boolean,
        val clears: Int?,
        val deaths: Int,
        val shortRuns: Int,
        val shortKills: Int,
        val quota: Int,
    )

    /** Folds [results] per dungeon, first-seen order, so a repeat batch writes one line per dungeon. */
    fun summarize(results: List<RunResult>): List<RunSummary> =
        results.groupBy { it.dungeonKey }.map { (key, runs) ->
            val markEarned = runs.any { it.markEarned }
            val progress = runs.filter { it.cleared && !it.alreadyMarked && !it.markEarned }
            val short = runs.filter { !it.cleared && !it.died }
            RunSummary(
                dungeonKey = key,
                markEarned = markEarned,
                clears     = if (markEarned) null else progress.maxOfOrNull { it.clears },
                deaths     = runs.count { !it.cleared && it.died },
                shortRuns  = short.size,
                shortKills = short.lastOrNull()?.kills ?: 0,
                quota      = runs.last().quota,
            )
        }

    /** Pure state update for one collected run; [RunResult] says what changed. */
    fun record(state: HardModeState, dungeon: DungeonData, died: Boolean, kills: Int): Pair<HardModeState, RunResult> {
        val key = dungeon.name
        val cleared = isClear(dungeon, died, kills)
        val clears = (state.clears[key] ?: 0) + if (cleared) 1 else 0
        val markEarned = cleared && clears >= MARK_CLEARS && key !in state.marks
        val updated = state.copy(
            clears = if (cleared) state.clears + (key to clears) else state.clears,
            runs = state.runs + (key to (state.runs[key] ?: 0) + 1),
            marks = if (markEarned) state.marks + key else state.marks,
            bestKills = if (kills > (state.bestKills[key] ?: 0)) state.bestKills + (key to kills) else state.bestKills,
        )
        return updated to RunResult(key, died, cleared, kills, dungeon.clearKills, clears, markEarned, alreadyMarked = key in state.marks)
    }
}
