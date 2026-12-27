package com.fantasyidler.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One hand-picked activity in a blueprint, e.g. Woodcutting on oak_tree or Fletching oak_plank. */
@Serializable
data class BlueprintStep(
    val skill: String,
    @SerialName("activity_key") val activityKey: String,
    /** Ash used as a catalyst (Runecrafting and Herblore steps only); null = none. */
    val catalyst: String? = null,
)

/**
 * A saved production chain. The last step makes the final product; every other step feeds a
 * later one. Inputs listed in [fromStock] always come from the bag (coal, ashes) and need no step.
 */
@Serializable
data class Blueprint(
    val id: String,
    val name: String,
    val steps: List<BlueprintStep> = emptyList(),
    @SerialName("from_stock") val fromStock: Set<String> = emptySet(),
)

/**
 * A running (or paused, or finished-but-uncollected) blueprint. [stash] holds what finished steps
 * made: it is credited from each step's frames and drawn on by later steps, and the matching
 * sessions sit on a hidden hold slot until the run ends, so their real rewards are only granted
 * once, at the final collect. [stashConsumed] is what the run used up from those rewards, taken
 * back out of the bag when the run is collected.
 */
@Serializable
data class BlueprintRun(
    val id: String,
    /** [Blueprints.PLAYER_RUN] or [Blueprints.workerRunKey]: whose queue runs it. */
    val owner: String,
    @SerialName("blueprint_id") val blueprintId: String,
    val name: String,
    val steps: List<BlueprintStep>,
    @SerialName("from_stock") val fromStock: Set<String> = emptySet(),
    /** Final product units to make. */
    val target: Int,
    @SerialName("use_stock") val useStock: Boolean = false,
    @SerialName("is_elder") val isElder: Boolean = false,
    /** Units each step still has to reach, by step index; grows when a step has to top up. */
    val plan: List<Int> = emptyList(),
    /** Units of its own output each step has made so far, by step index. */
    val produced: List<Int> = emptyList(),
    /** Byproduct targets by step index (gems a Mining step must also turn up). */
    @SerialName("extra_plan") val extraPlan: List<Map<String, Int>> = emptyList(),
    /** Byproducts each step has turned up so far, by step index. */
    @SerialName("extra_produced") val extraProduced: List<Map<String, Int>> = emptyList(),
    val stash: Map<String, Int> = emptyMap(),
    @SerialName("stash_consumed") val stashConsumed: Map<String, Int> = emptyMap(),
    /** Stash and bag items the running step took, returned if the run is cancelled mid-step. */
    @SerialName("step_stash_taken") val stepStashTaken: Map<String, Int> = emptyMap(),
    @SerialName("step_bag_taken") val stepBagTaken: Map<String, Int> = emptyMap(),
    @SerialName("step_index") val stepIndex: Int = 0,
    @SerialName("current_session_id") val currentSessionId: String? = null,
    @SerialName("held_session_ids") val heldSessionIds: List<String> = emptyList(),
    /** End of the last finished step: the next step is backdated to start here. */
    @SerialName("clock_at") val clockAt: Long = 0L,
    val status: String = STATUS_RUNNING,
    @SerialName("pause_reason") val pauseReason: String? = null,
    /** Pause detail (item or skill key) shown with [pauseReason]. */
    @SerialName("pause_detail") val pauseDetail: String? = null,
) {
    val isActive: Boolean get() = status == STATUS_RUNNING || status == STATUS_PAUSED

    companion object {
        const val STATUS_RUNNING  = "running"
        const val STATUS_PAUSED   = "paused"
        /** Done or cancelled: its sessions are released and wait for the player's collect. */
        const val STATUS_FINISHED = "finished"

        const val PAUSE_LEVEL      = "level"
        const val PAUSE_STOCK      = "stock"
        const val PAUSE_LOCATION   = "location"
        const val PAUSE_UNAVAILABLE = "unavailable"
    }
}

/** Everything the Blueprints feature stores, under [FeatureKeys.BLUEPRINTS]. */
@Serializable
data class BlueprintState(
    val blueprints: List<Blueprint> = emptyList(),
    /** Keyed by run id. At most one active run per owner; finished ones wait for collection. */
    val runs: Map<String, BlueprintRun> = emptyMap(),
) {
    fun activeRun(owner: String): BlueprintRun? = runs.values.firstOrNull { it.owner == owner && it.isActive }
}

object Blueprints {
    const val CREATE_COST = 100_000L
    const val MAX_NAME_LENGTH = 32
    const val RUN_COST    = 50_000L

    /** QueuedAction.skillName of a queued run; activityKey is the blueprint id. */
    const val QUEUE_SKILL = "blueprint"

    const val PLAYER_RUN = "player"
    fun workerRunKey(slot: Int) = "worker_$slot"

    /**
     * worker_slot a finished step session is parked on until its run ends. Negative, so no
     * player (0) or worker (> 0) query ever sees it.
     */
    const val PLAYER_HOLD_SLOT = -100
    fun workerHoldSlot(slot: Int) = PLAYER_HOLD_SLOT - slot
    val HOLD_SLOTS = listOf(PLAYER_HOLD_SLOT, workerHoldSlot(1), workerHoldSlot(2))

    val GATHERING_SKILLS = setOf(Skills.MINING, Skills.WOODCUTTING, Skills.FISHING)
    val CRAFTING_SKILLS = setOf(
        Skills.SMITHING, Skills.COOKING, Skills.FLETCHING, Skills.CRAFTING, Skills.HERBLORE,
        Skills.CONSTRUCTION, Skills.ENCHANTING, Skills.FIREMAKING, Skills.RUNECRAFTING,
    )
    val STEP_SKILLS = GATHERING_SKILLS + CRAFTING_SKILLS

    /** Ashes a Runecrafting or Herblore step can use, weakest first. */
    val ASHES = listOf("ashes", "oak_ashes", "willow_ashes", "maple_ashes", "yew_ashes", "magic_ashes", "redwood_ashes")
    val CATALYST_SKILLS = setOf(Skills.RUNECRAFTING, Skills.HERBLORE)
}

/** What one step makes and needs, resolved from game data at the player's current levels. */
data class BlueprintStepSpec(
    val output: String,
    /** Inputs per craft; empty for gathering. */
    val inputs: Map<String, Int>,
    val outputPerCraft: Int,
    val gathering: Boolean,
    val levelRequired: Int,
    /** Catalyst item and how many crafts one unit covers (Runecrafting: 10 essence per ash). */
    val catalyst: String? = null,
    val craftsPerCatalyst: Int = 1,
    /** Chance drops a gathering step also makes (gems from Mining); it repeats until they're in too. */
    val byproducts: Set<String> = emptySet(),
) {
    /** Everything [crafts] crafts use up, catalyst included. */
    fun inputsFor(crafts: Int): Map<String, Int> {
        val out = inputs.mapValues { (_, n) -> n * crafts }.toMutableMap()
        if (catalyst != null && crafts > 0) {
            val per = craftsPerCatalyst.coerceAtLeast(1)
            out[catalyst] = (out[catalyst] ?: 0) + (crafts + per - 1) / per
        }
        return out
    }
}

/** Problems the editor shows; the blueprint can't be saved with any of them. */
sealed class BlueprintIssue {
    data class UnknownActivity(val stepIndex: Int) : BlueprintIssue()
    /** [item] is needed by step [stepIndex] but no earlier step makes it and it isn't from stock. */
    data class MissingInput(val stepIndex: Int, val item: String) : BlueprintIssue()
    /** Two steps make the same item. */
    data class DuplicateOutput(val stepIndex: Int, val item: String) : BlueprintIssue()
    object Empty : BlueprintIssue()
}

object BlueprintPlanner {

    fun validate(specs: List<BlueprintStepSpec?>, fromStock: Set<String>): List<BlueprintIssue> {
        if (specs.isEmpty()) return listOf(BlueprintIssue.Empty)
        val issues = mutableListOf<BlueprintIssue>()
        val made = mutableSetOf<String>()
        specs.forEachIndexed { i, spec ->
            if (spec == null) { issues += BlueprintIssue.UnknownActivity(i); return@forEachIndexed }
            for (item in spec.inputs.keys + listOfNotNull(spec.catalyst)) {
                if (item !in made && item !in fromStock) issues += BlueprintIssue.MissingInput(i, item)
            }
            if (!made.add(spec.output)) issues += BlueprintIssue.DuplicateOutput(i, spec.output)
            made += spec.byproducts
        }
        return issues
    }

    /** Units each step must make, plus byproduct targets per step. */
    data class Plan(val units: List<Int>, val extras: List<Map<String, Int>>)

    /**
     * Units each step must make for [target] final units, worked backwards. With [stock], bag
     * quantities of intermediate items cover part of the need (the final product never counts:
     * the target is what gets made). Crafting steps round up to whole crafts.
     */
    fun plan(specs: List<BlueprintStepSpec>, target: Int, stock: Map<String, Int>?): List<Int> =
        planWithExtras(specs, target, stock).units

    /**
     * [plan] plus byproducts: a gem no step makes outright is assigned to the nearest earlier
     * gathering step that can drop it, which then keeps going until enough have turned up.
     */
    fun planWithExtras(specs: List<BlueprintStepSpec>, target: Int, stock: Map<String, Int>?): Plan {
        val need = mutableMapOf<String, Long>()
        val plan = MutableList(specs.size) { 0 }
        val extras = MutableList(specs.size) { emptyMap<String, Int>() }
        val outputs = specs.map { it.output }.toSet()
        val last = specs.lastIndex
        for (i in last downTo 0) {
            val spec = specs[i]
            val required = if (i == last) target.toLong() else need[spec.output] ?: 0L
            val covered = if (i != last && stock != null) (stock[spec.output] ?: 0).toLong() else 0L
            val units = (required - covered).coerceAtLeast(0L)
            if (spec.gathering) {
                plan[i] = units.clampInt()
                val mine = mutableMapOf<String, Int>()
                for (b in spec.byproducts) {
                    if (b in outputs) continue
                    val wanted = (need.remove(b) ?: continue) - (stock?.get(b) ?: 0)
                    if (wanted > 0) mine[b] = wanted.clampInt()
                }
                extras[i] = mine
            } else {
                val per = spec.outputPerCraft.coerceAtLeast(1)
                val crafts = (units + per - 1) / per
                plan[i] = (crafts * per).clampInt()
                for ((item, amount) in spec.inputs) need[item] = (need[item] ?: 0L) + crafts * amount
                spec.catalyst?.let { ash ->
                    val per = spec.craftsPerCatalyst.coerceAtLeast(1)
                    need[ash] = (need[ash] ?: 0L) + (crafts + per - 1) / per
                }
            }
        }
        return Plan(plan, extras)
    }

    /** Crafts step [spec] still needs to reach [planUnits] after making [producedUnits]. */
    fun craftsRemaining(spec: BlueprintStepSpec, planUnits: Int, producedUnits: Int): Int {
        val per = spec.outputPerCraft.coerceAtLeast(1)
        val left = (planUnits - producedUnits).coerceAtLeast(0)
        return (left + per - 1) / per
    }

    /** First step at or after [from] that hasn't reached its plan (byproducts included), or null when all are done. */
    fun nextStep(
        plan: List<Int>,
        produced: List<Int>,
        from: Int = 0,
        extraPlan: List<Map<String, Int>> = emptyList(),
        extraProduced: List<Map<String, Int>> = emptyList(),
    ): Int? = (from until plan.size).firstOrNull { i ->
        (produced.getOrNull(i) ?: 0) < plan[i] ||
            extraPlan.getOrNull(i).orEmpty().any { (item, n) -> (extraProduced.getOrNull(i)?.get(item) ?: 0) < n }
    }

    private fun Long.clampInt(): Int = coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}
