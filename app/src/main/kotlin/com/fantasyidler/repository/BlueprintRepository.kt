package com.fantasyidler.repository

import com.fantasyidler.data.model.Blueprint
import com.fantasyidler.data.model.BlueprintIssue
import com.fantasyidler.data.model.BlueprintPlanner
import com.fantasyidler.data.model.BlueprintRun
import com.fantasyidler.data.model.BlueprintState
import com.fantasyidler.data.model.BlueprintStep
import com.fantasyidler.data.model.BlueprintStepSpec
import com.fantasyidler.data.model.Blueprints
import com.fantasyidler.data.model.ElderContent
import com.fantasyidler.data.model.FeatureKeys
import com.fantasyidler.data.model.Player
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.data.model.QueuedAction
import com.fantasyidler.data.model.SessionFrame
import com.fantasyidler.data.model.SkillSession
import com.fantasyidler.data.model.Skills
import com.fantasyidler.data.model.EquipSlot
import com.fantasyidler.data.model.Enchanting
import com.fantasyidler.simulator.RuneYield
import com.fantasyidler.simulator.SkillSimulator
import com.fantasyidler.util.toolEfficiency
import com.fantasyidler.util.craftDurationEfficiency
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.util.Base64
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/** How a queue starter runs blueprint steps for one owner (the player, or a worker slot). */
interface BlueprintStepStarter {
    val holdSlot: Int
    val releaseSlot: Int
    /** Most crafts one step session of [skill] may take (worker tiers cap order sizes). */
    fun craftCap(skill: String): Int
    /** The player's own runs pause when they sail away from where the run started; workers never travel. */
    val followsPlayerLocation: Boolean
    /** Multiplier collection applies to this owner's session items (workers scale gathering). */
    fun creditMultiplier(session: SkillSession): Float
    /** Duration to record on a crafting step's QueuedAction, which the worker starter reads. */
    fun craftDurationMs(skill: String, crafts: Int): Long
    /** Starts [action] backdated to [startedAt]; returns the new session, or null if it didn't start. */
    suspend fun start(action: QueuedAction, startedAt: Long): SkillSession?
}

data class BlueprintPreview(
    val issues: List<BlueprintIssue>,
    /** Has Elder Isle steps off the isle, or mainland steps on it (workers are always mainland). */
    val wrongPlace: Boolean,
    /** Units each step will make. */
    val stepUnits: List<Int>,
    /** Byproducts each step must also turn up (gems from Mining). */
    val stepExtras: List<Map<String, Int>>,
    /** Sessions (gathering) or crafts (crafting) each step will take. */
    val stepRuns: List<Int>,
    /** Estimated time of each step. */
    val stepMs: List<Long>,
    val totalMs: Long,
)

enum class QueueRunResult { QUEUED, NO_COINS, QUEUE_FULL, INVALID, WRONG_PLACE }

@kotlinx.serialization.Serializable
private data class SharedBlueprint(
    val name: String,
    val steps: List<BlueprintStep> = emptyList(),
    @kotlinx.serialization.SerialName("from_stock") val fromStock: Set<String> = emptySet(),
)

/** What a collect gave back to finished runs: items the runs used up, and the runs' names. */
data class BlueprintSettlement(val usedItems: Map<String, Int>, val runNames: List<String>)

enum class BlueprintAdvance {
    /** No active run: the caller carries on with its normal queue. */
    NONE,
    /** A run owns the queue right now (a step is running, or the run is paused). */
    BLOCKED,
    /** The run just finished: its sessions are released and the caller's queue continues. */
    FINISHED,
}

@Singleton
class BlueprintRepository @Inject constructor(
    private val playerRepo: PlayerRepository,
    private val sessionRepo: SessionRepository,
    private val gameData: GameDataRepository,
    private val boostRepo: BoostRepository,
    private val townRepo: TownRepository,
    private val json: Json,
) {
    fun state(player: Player): BlueprintState =
        playerRepo.readFeature(player, FeatureKeys.BLUEPRINTS, BlueprintState.serializer(), BlueprintState())

    suspend fun state(): BlueprintState = state(playerRepo.getOrCreatePlayer())

    private suspend fun stateUnlocked(): BlueprintState =
        state(playerRepo.getOrCreatePlayer())

    private suspend fun updateUnlocked(transform: (BlueprintState) -> BlueprintState): Boolean =
        playerRepo.updateFeatureUnlocked(FeatureKeys.BLUEPRINTS, BlueprintState.serializer(), BlueprintState(), transform)

    private suspend fun saveRunUnlocked(run: BlueprintRun) {
        updateUnlocked { it.copy(runs = it.runs + (run.id to run)) }
    }

    // ------------------------------------------------------------------
    // Step data
    // ------------------------------------------------------------------

    /** What [step] makes and needs at [levels], or null if the activity no longer exists. */
    fun specFor(step: BlueprintStep, levels: Map<String, Int>): BlueprintStepSpec? = when (step.skill) {
        Skills.MINING -> gameData.ores[step.activityKey]?.let {
            BlueprintStepSpec(step.activityKey, emptyMap(), 1, gathering = true, levelRequired = it.levelRequired, byproducts = gameData.gems.keys)
        }
        Skills.WOODCUTTING -> gameData.trees[step.activityKey]?.let {
            BlueprintStepSpec(it.logName, emptyMap(), 1, gathering = true, levelRequired = it.levelRequired)
        }
        Skills.FISHING -> gameData.fish[step.activityKey]?.let {
            BlueprintStepSpec(step.activityKey, emptyMap(), 1, gathering = true, levelRequired = it.levelRequired)
        }
        Skills.SMITHING -> gameData.smithingRecipes[step.activityKey]?.let {
            BlueprintStepSpec(step.activityKey, it.materials, it.outputQuantity, gathering = false, levelRequired = it.levelRequired)
        }
        Skills.COOKING -> gameData.cookingRecipes[step.activityKey]?.let {
            BlueprintStepSpec(it.cookedItem, mapOf(it.rawItem to 1), 1, gathering = false, levelRequired = it.levelRequired)
        }
        Skills.FLETCHING -> gameData.fletchingRecipes[step.activityKey]?.let {
            BlueprintStepSpec(it.itemName, it.materials, it.outputQuantity, gathering = false, levelRequired = it.levelRequired)
        }
        Skills.CRAFTING -> gameData.craftingRecipes[step.activityKey]?.let {
            BlueprintStepSpec(step.activityKey, it.materials, it.outputQuantity, gathering = false, levelRequired = it.levelRequired)
        }
        Skills.HERBLORE -> gameData.herbloreRecipes[step.activityKey]?.let {
            val ash = step.catalyst?.takeIf { a -> a in Blueprints.ASHES }
            BlueprintStepSpec(
                output = if (ash != null) "enhanced_${step.activityKey}" else step.activityKey,
                inputs = it.materials, outputPerCraft = it.outputQuantity, gathering = false, levelRequired = it.levelRequired,
                catalyst = ash,
            )
        }
        Skills.CONSTRUCTION -> gameData.constructionRecipes[step.activityKey]?.let {
            BlueprintStepSpec(step.activityKey, it.materials, it.outputQuantity, gathering = false, levelRequired = it.levelRequired)
        }
        Skills.ENCHANTING -> gameData.enchantingRecipes[step.activityKey]?.let {
            BlueprintStepSpec(step.activityKey, it.materials, it.outputQuantity, gathering = false, levelRequired = it.levelRequired)
        }
        Skills.FIREMAKING -> gameData.logs[step.activityKey]?.let {
            BlueprintStepSpec(ashForLog(step.activityKey), mapOf(step.activityKey to 1), 1, gathering = false, levelRequired = it.levelRequired)
        }
        Skills.RUNECRAFTING -> gameData.runes[step.activityKey]?.let {
            val ash = step.catalyst?.takeIf { a -> a in Blueprints.ASHES }
            val perCraft = RuneYield.levelMultiplier(levels[Skills.RUNECRAFTING] ?: 1) + RuneYield.ashBonus(ash)
            BlueprintStepSpec(
                output = step.activityKey, inputs = mapOf("rune_essence" to it.essenceCost), outputPerCraft = perCraft,
                gathering = false, levelRequired = it.levelRequired,
                catalyst = ash, craftsPerCatalyst = 10,
            )
        }
        else -> null
    }

    fun specs(steps: List<BlueprintStep>, levels: Map<String, Int>): List<BlueprintStepSpec?> =
        steps.map { specFor(it, levels) }

    fun validate(blueprint: Blueprint, levels: Map<String, Int>): List<BlueprintIssue> =
        BlueprintPlanner.validate(specs(blueprint.steps, levels), blueprint.fromStock)

    /** True if [step] is Elder Isle content, which only runs on the isle (and everything else only on the mainland). */
    fun isIsleStep(step: BlueprintStep): Boolean = when (step.skill) {
        Skills.MINING      -> step.activityKey in ElderContent.ORES
        Skills.WOODCUTTING -> step.activityKey in ElderContent.TREES
        Skills.FISHING     -> step.activityKey in ElderContent.FISH
        Skills.SMITHING    -> step.activityKey in ElderContent.SMITHING_RECIPES
        Skills.COOKING     -> step.activityKey in ElderContent.COOKING_RECIPES
        Skills.FIREMAKING  -> step.activityKey in ElderContent.LOGS
        else               -> false
    }

    private fun levelsFor(player: Player, isElder: Boolean): Map<String, Int> {
        val flags: PlayerFlags = json.decodeFromString(player.flags)
        return if (isElder) flags.elderSkillLevels else json.decodeFromString(player.skillLevels)
    }

    // ------------------------------------------------------------------
    // Saved blueprints
    // ------------------------------------------------------------------

    /** Saves [blueprint]. A new one costs [Blueprints.CREATE_COST]; editing is free. False if unaffordable. */
    suspend fun save(blueprint: Blueprint): Boolean = playerRepo.playerMutex.withLock {
        val existing = stateUnlocked().blueprints.any { it.id == blueprint.id }
        if (!existing && !playerRepo.spendCoinsUnlocked(Blueprints.CREATE_COST)) return@withLock false
        updateUnlocked { s ->
            val list = if (existing) s.blueprints.map { if (it.id == blueprint.id) blueprint else it }
                       else s.blueprints + blueprint
            s.copy(blueprints = list)
        }
    }

    suspend fun delete(id: String) = playerRepo.playerMutex.withLock {
        updateUnlocked { s -> s.copy(blueprints = s.blueprints.filterNot { it.id == id }) }
    }

    fun newId(): String = UUID.randomUUID().toString()

    /** A copy-pasteable code for [blueprint] (steps, ashes, From Stock items; never ids). */
    fun shareCode(blueprint: Blueprint): String {
        val shared = SharedBlueprint(blueprint.name, blueprint.steps, blueprint.fromStock)
        val raw = json.encodeToString(SharedBlueprint.serializer(), shared).toByteArray(Charsets.UTF_8)
        return SHARE_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
    }

    /** A new, unsaved blueprint from a [shareCode], or null if [code] isn't one. */
    fun fromShareCode(code: String): Blueprint? = try {
        val body = code.trim().removePrefix(SHARE_PREFIX).takeIf { code.trim().startsWith(SHARE_PREFIX) } ?: return null
        val shared = json.decodeFromString(SharedBlueprint.serializer(), String(Base64.getUrlDecoder().decode(body), Charsets.UTF_8))
        Blueprint(
            id        = newId(),
            name      = shared.name.take(Blueprints.MAX_NAME_LENGTH),
            steps     = shared.steps.filter { it.skill in Blueprints.STEP_SKILLS },
            fromStock = shared.fromStock,
        )
    } catch (_: Exception) { null }

    // ------------------------------------------------------------------
    // Planning a run
    // ------------------------------------------------------------------

    /**
     * What running [blueprint] for [target] would do right now: units and sessions (gathering)
     * or crafts per step, plus a whole-run time estimate. [workerSlot] plans for that worker.
     */
    fun preview(player: Player, blueprint: Blueprint, target: Int, useStock: Boolean, workerSlot: Int?): BlueprintPreview {
        val flags: PlayerFlags = json.decodeFromString(player.flags)
        val isElder = workerSlot == null && flags.onElderIsle
        val levels = levelsFor(player, isElder)
        val rawSpecs = specs(blueprint.steps, levels)
        val issues = BlueprintPlanner.validate(rawSpecs, blueprint.fromStock)
        val wrongPlace = blueprint.steps.any { isIsleStep(it) != isElder }
        if (issues.isNotEmpty() || target <= 0) return BlueprintPreview(issues, wrongPlace, emptyList(), emptyList(), emptyList(), emptyList(), 0L)
        val specs = rawSpecs.filterNotNull()
        val inventory: Map<String, Int> = json.decodeFromString(player.inventory)
        val full = BlueprintPlanner.planWithExtras(specs, target, if (useStock) inventory else null)
        val plan = full.units
        val gemMult = if (isElder) 1.0 else boostRepo.bonusRollMultiplier(Skills.MINING, flags)
        val equipped: Map<String, String?> = json.decodeFromString(player.equipped)
        val tier = workerSlot?.let { (if (it == 2) flags.hiredWorker2 else flags.hiredWorker)?.tier }
        val sessionMs = if (isElder) SkillSimulator.elderSessionDurationMs(flags.elderSkillLevels[Skills.AGILITY] ?: 1)
                        else SkillSimulator.sessionDurationMs(
                            levels[Skills.AGILITY] ?: 1,
                            boostRepo.sessionFloorReductionMin(flags),
                            townRepo.playerSessionDurationMultiplier(flags),
                        )
        val runs = mutableListOf<Int>()
        val stepMs = mutableListOf<Long>()
        specs.forEachIndexed { i, spec ->
            val step = blueprint.steps[i]
            if (spec.gathering) {
                val eff = if (isElder) 1.0f else gatheringEfficiency(step, spec, equipped, levels, flags)
                val perSession = SkillSimulator.estimateGatheringQty(eff).let { qty ->
                    if (tier != null) (qty * tier.combinedGatheringMultiplier).roundToInt() else qty
                }.coerceAtLeast(1)
                // Gems roll per ore, so a session's expected gems are its ore times the drop rate.
                val gemSessions = full.extras[i].maxOfOrNull { (gem, n) ->
                    val rate = (gameData.gems[gem]?.dropRate ?: 0.0) * gemMult
                    if (rate <= 0.0) 0 else kotlin.math.ceil(n / (perSession * rate)).toInt()
                } ?: 0
                val sessions = maxOf((plan[i] + perSession - 1) / perSession, gemSessions)
                runs += sessions
                stepMs += sessions * (tier?.durationMs ?: sessionMs)
            } else {
                val crafts = plan[i] / spec.outputPerCraft.coerceAtLeast(1)
                runs += crafts
                val perItemMs = tier?.craftingPerItemMs
                    ?: (sessionMs / 60 / (if (isElder) 1.0f else gameData.craftDurationEfficiency(step.skill, step.activityKey, equipped, levels, flags.heirloomXp))).toLong()
                stepMs += crafts * perItemMs * Enchanting.minutesPerCraft(step.skill)
            }
        }
        return BlueprintPreview(issues, wrongPlace, plan, full.extras, runs, stepMs, stepMs.sum())
    }

    private fun gatheringEfficiency(
        step: BlueprintStep,
        spec: BlueprintStepSpec,
        equipped: Map<String, String?>,
        levels: Map<String, Int>,
        flags: PlayerFlags,
    ): Float {
        val slot = when (step.skill) {
            Skills.MINING      -> EquipSlot.PICKAXE
            Skills.WOODCUTTING -> EquipSlot.AXE
            else               -> EquipSlot.FISHING_ROD
        }
        return gameData.toolEfficiency(equipped[slot], slot, spec.levelRequired, skillLevels = levels, heirloomXp = flags.heirloomXp) *
            boostRepo.toolEffMultiplier(step.skill, flags, levels[step.skill] ?: 1)
    }

    /**
     * Pays [Blueprints.RUN_COST] and queues a run of [blueprint] for the player, or for the
     * worker in [workerSlot]. The caller starts its queue afterwards.
     */
    suspend fun queueRun(blueprint: Blueprint, target: Int, useStock: Boolean, workerSlot: Int?): QueueRunResult {
        val player = playerRepo.getOrCreatePlayer()
        val preview = preview(player, blueprint, target, useStock, workerSlot)
        if (preview.issues.isNotEmpty() || target <= 0) return QueueRunResult.INVALID
        if (preview.wrongPlace) return QueueRunResult.WRONG_PLACE
        val action = QueuedAction(
            skillName           = Blueprints.QUEUE_SKILL,
            activityKey         = blueprint.id,
            skillDisplayName    = blueprint.name,
            qty                 = target,
            estimatedDurationMs = preview.totalMs,
            coinRefund          = Blueprints.RUN_COST,
            blueprintUseStock   = useStock,
        )
        return playerRepo.playerMutex.withLock {
            if (!playerRepo.spendCoinsUnlocked(Blueprints.RUN_COST)) return@withLock QueueRunResult.NO_COINS
            val queued = if (workerSlot == null) playerRepo.enqueueActionUnlocked(action)
                         else playerRepo.enqueueWorkerActionUnlocked(workerSlot, action)
            if (!queued) {
                playerRepo.addCoinsUnlocked(Blueprints.RUN_COST)
                return@withLock QueueRunResult.QUEUE_FULL
            }
            QueueRunResult.QUEUED
        }
    }

    // ------------------------------------------------------------------
    // Run engine (called by the queue starters with playerMutex held)
    // ------------------------------------------------------------------

    /** Starts a run of [blueprintId] for [owner]; the first step starts through [ctx]. False if it couldn't. */
    internal suspend fun beginRunUnlocked(
        owner: String,
        blueprintId: String,
        target: Int,
        useStock: Boolean,
        isElder: Boolean,
        startAt: Long,
        ctx: BlueprintStepStarter,
    ): Boolean {
        val blueprint = stateUnlocked().blueprints.firstOrNull { it.id == blueprintId } ?: return false
        if (stateUnlocked().activeRun(owner) != null) return false
        val player = playerRepo.getOrCreatePlayer()
        val specs = specs(blueprint.steps, levelsFor(player, isElder))
        if (specs.any { it == null } || target <= 0) return false
        val inventory: Map<String, Int> = json.decodeFromString(player.inventory)
        val full = BlueprintPlanner.planWithExtras(specs.filterNotNull(), target, if (useStock) inventory else null)
        val plan = full.units
        val run = BlueprintRun(
            id          = newId(),
            owner       = owner,
            blueprintId = blueprint.id,
            name        = blueprint.name,
            steps       = blueprint.steps,
            fromStock   = blueprint.fromStock,
            target      = target,
            useStock    = useStock,
            isElder     = isElder,
            plan        = plan,
            produced    = List(plan.size) { 0 },
            extraPlan   = full.extras,
            extraProduced = List(plan.size) { emptyMap() },
            clockAt     = startAt,
        )
        saveRunUnlocked(run)
        advanceUnlocked(owner, null, ctx)
        return true
    }

    /**
     * Moves [owner]'s run on: banks [current] if it is the run's finished step, then starts the
     * next step, pauses, or finishes and releases the run's sessions for collection.
     */
    internal suspend fun advanceUnlocked(owner: String, current: SkillSession?, ctx: BlueprintStepStarter): BlueprintAdvance {
        var run = stateUnlocked().activeRun(owner) ?: return BlueprintAdvance.NONE
        if (current != null && !current.completed && current.sessionId != run.currentSessionId) return BlueprintAdvance.BLOCKED
        run.currentSessionId?.let { id ->
            val stepSession = sessionRepo.getSession(id)
            run = when {
                // Gone (dismissed or wiped): treat the step as never run.
                stepSession == null    -> refundStep(run).copy(currentSessionId = null)
                !stepSession.completed -> return BlueprintAdvance.BLOCKED
                else                   -> bankStep(run, stepSession, ctx)
            }
        }
        if (run.status == BlueprintRun.STATUS_PAUSED) {
            saveRunUnlocked(run)
            return BlueprintAdvance.BLOCKED
        }

        // Each pass starts, tops up or fast-forwards one step session; offline catch-up can chain many.
        var guard = 5_000
        while (guard-- > 0) {
            val next = BlueprintPlanner.nextStep(run.plan, run.produced, 0, run.extraPlan, run.extraProduced)
            if (next == null) {
                for (id in run.heldSessionIds) sessionRepo.moveCompletedSession(id, ctx.releaseSlot)
                saveRunUnlocked(run.copy(status = BlueprintRun.STATUS_FINISHED))
                return BlueprintAdvance.FINISHED
            }
            val player = playerRepo.getOrCreatePlayer()
            val flags: PlayerFlags = json.decodeFromString(player.flags)
            if (ctx.followsPlayerLocation && flags.onElderIsle != run.isElder) {
                saveRunUnlocked(pause(run, BlueprintRun.PAUSE_LOCATION, null))
                return BlueprintAdvance.BLOCKED
            }
            val step = run.steps[next]
            val spec = specFor(step, levelsFor(player, run.isElder))
            if (spec == null) {
                saveRunUnlocked(pause(run, BlueprintRun.PAUSE_UNAVAILABLE, step.skill))
                return BlueprintAdvance.BLOCKED
            }
            val displayName = step.skill.replaceFirstChar { it.uppercase() }
            val action: QueuedAction
            if (spec.gathering) {
                action = QueuedAction(
                    skillName        = step.skill,
                    activityKey      = step.activityKey,
                    skillDisplayName = displayName,
                    isElderSession   = run.isElder,
                )
            } else {
                val crafts = BlueprintPlanner.craftsRemaining(spec, run.plan[next], run.produced[next])
                    .coerceAtMost(ctx.craftCap(step.skill)).coerceAtLeast(1)
                val inventory: Map<String, Int> = json.decodeFromString(player.inventory)
                val stashTake = mutableMapOf<String, Int>()
                val bagTake = mutableMapOf<String, Int>()
                var plan = run.plan
                var extraPlan = run.extraPlan
                var toppedUp = false
                val earlier = (0 until next).map { specFor(run.steps[it], levelsFor(player, run.isElder)) }
                for ((item, need) in spec.inputsFor(crafts)) {
                    if (item in run.fromStock) {
                        if ((inventory[item] ?: 0) < need) {
                            saveRunUnlocked(pause(run, BlueprintRun.PAUSE_STOCK, item))
                            return BlueprintAdvance.BLOCKED
                        }
                        bagTake[item] = need
                        continue
                    }
                    val fromStash = minOf(run.stash[item] ?: 0, need)
                    val fromBag = if (run.useStock) minOf(inventory[item] ?: 0, need - fromStash) else 0
                    val short = need - fromStash - fromBag
                    if (short > 0) {
                        val producer = earlier.indexOfFirst { it?.output == item }.takeIf { it >= 0 }
                        // Gems no step makes outright come from the nearest earlier Mining step.
                        val dropper = if (producer != null) null
                                      else earlier.indexOfLast { it != null && item in it.byproducts }.takeIf { it >= 0 }
                        when {
                            producer != null -> plan = plan.toMutableList().also { it[producer] = it[producer] + short }
                            dropper != null  -> extraPlan = List(run.steps.size) { extraPlan.getOrNull(it).orEmpty() }.toMutableList().also {
                                it[dropper] = it[dropper] + (item to ((it[dropper][item] ?: 0) + short))
                            }
                            else -> {
                                saveRunUnlocked(pause(run, BlueprintRun.PAUSE_STOCK, item))
                                return BlueprintAdvance.BLOCKED
                            }
                        }
                        toppedUp = true
                    }
                    if (fromStash > 0) stashTake[item] = fromStash
                    if (fromBag > 0) bagTake[item] = fromBag
                }
                if (toppedUp) {
                    run = run.copy(plan = plan, extraPlan = extraPlan)
                    continue
                }
                if (bagTake.isNotEmpty() && !playerRepo.consumeItemsUnlocked(bagTake)) {
                    saveRunUnlocked(pause(run, BlueprintRun.PAUSE_STOCK, bagTake.keys.first()))
                    return BlueprintAdvance.BLOCKED
                }
                run = run.copy(
                    stash         = run.stash.subtractCounts(stashTake),
                    stashConsumed = run.stashConsumed.addCounts(stashTake),
                    stepStashTaken = stashTake,
                    stepBagTaken  = bagTake,
                )
                action = QueuedAction(
                    skillName           = step.skill,
                    activityKey         = step.activityKey,
                    skillDisplayName    = displayName,
                    qty                 = crafts,
                    estimatedDurationMs = ctx.craftDurationMs(step.skill, crafts),
                    isElderSession      = run.isElder,
                    // Paid above with the other inputs; the starters read these instead of charging again.
                    catalystKey         = spec.catalyst,
                    catalystQty         = spec.catalyst?.let { spec.inputsFor(crafts)[it] } ?: 0,
                )
            }
            val startedAt = minOf(run.clockAt, System.currentTimeMillis())
            val session = try {
                ctx.start(action, startedAt)
            } catch (_: ActionNoLongerQualifiesException) {
                saveRunUnlocked(pause(refundStep(run), BlueprintRun.PAUSE_LEVEL, step.skill))
                return BlueprintAdvance.BLOCKED
            } catch (_: Exception) {
                null
            }
            if (session == null) {
                saveRunUnlocked(pause(refundStep(run), BlueprintRun.PAUSE_UNAVAILABLE, step.skill))
                return BlueprintAdvance.BLOCKED
            }
            run = run.copy(stepIndex = next, currentSessionId = session.sessionId)
            // Backdated steps that already ended (offline catch-up) are banked right away.
            if (session.endsAt <= System.currentTimeMillis() && sessionRepo.hasTrustedClock(session)) {
                sessionRepo.markCompleted(session.sessionId)
                run = bankStep(run, session, ctx)
                continue
            }
            saveRunUnlocked(run)
            return BlueprintAdvance.BLOCKED
        }
        saveRunUnlocked(pause(run, BlueprintRun.PAUSE_UNAVAILABLE, null))
        return BlueprintAdvance.BLOCKED
    }

    /** Credits a finished step's items to the stash and parks its session on the hold slot. */
    private suspend fun bankStep(run: BlueprintRun, session: SkillSession, ctx: BlueprintStepStarter): BlueprintRun {
        val frames: List<SessionFrame> = try { json.decodeFromString(session.frames) } catch (_: Exception) { emptyList() }
        val mult = ctx.creditMultiplier(session)
        val raw = mutableMapOf<String, Int>()
        for (frame in frames) for ((item, qty) in frame.items) {
            if (item in gameData.pets || item.startsWith("_") || item == "coins") continue
            raw[item] = (raw[item] ?: 0) + qty
        }
        // Same rounding collection uses, so the stash never counts more than the bag will get.
        val credited = if (mult == 1.0f) raw else raw.mapValues { (_, v) -> (v * mult).roundToInt().coerceAtLeast(1) }
        val player = playerRepo.getOrCreatePlayer()
        val stepSpec = run.steps.getOrNull(run.stepIndex)?.let { specFor(it, levelsFor(player, run.isElder)) }
        val output = stepSpec?.output
        val produced = run.produced.toMutableList()
        if (output != null && run.stepIndex in produced.indices) produced[run.stepIndex] += credited[output] ?: 0
        val extraProduced = List(run.steps.size) { run.extraProduced.getOrNull(it).orEmpty() }.toMutableList()
        if (stepSpec != null && run.stepIndex in extraProduced.indices) {
            val got = stepSpec.byproducts.mapNotNull { b -> credited[b]?.let { b to it } }.toMap()
            extraProduced[run.stepIndex] = extraProduced[run.stepIndex].addCounts(got)
        }
        sessionRepo.moveCompletedSession(session.sessionId, ctx.holdSlot)
        return run.copy(
            stash            = run.stash.addCounts(credited),
            produced         = produced,
            extraProduced    = extraProduced,
            stepStashTaken   = emptyMap(),
            stepBagTaken     = emptyMap(),
            currentSessionId = null,
            heldSessionIds   = run.heldSessionIds + session.sessionId,
            clockAt          = session.endsAt,
        )
    }

    /** Gives back what the current step took, for a step that never ran or was cancelled. */
    private suspend fun refundStep(run: BlueprintRun): BlueprintRun {
        if (run.stepBagTaken.isNotEmpty()) playerRepo.addItemsUnlocked(run.stepBagTaken)
        return run.copy(
            stash          = run.stash.addCounts(run.stepStashTaken),
            stashConsumed  = run.stashConsumed.subtractCounts(run.stepStashTaken),
            stepStashTaken = emptyMap(),
            stepBagTaken   = emptyMap(),
        )
    }

    private fun pause(run: BlueprintRun, reason: String, detail: String?) =
        run.copy(status = BlueprintRun.STATUS_PAUSED, pauseReason = reason, pauseDetail = detail)

    /** Clears a pause so the next advance retries the step. */
    suspend fun resume(runId: String) = playerRepo.playerMutex.withLock {
        updateUnlocked { s ->
            val run = s.runs[runId] ?: return@updateUnlocked s
            if (run.status != BlueprintRun.STATUS_PAUSED) return@updateUnlocked s
            s.copy(runs = s.runs + (runId to run.copy(status = BlueprintRun.STATUS_RUNNING, pauseReason = null, pauseDetail = null)))
        }
    }

    /**
     * Ends [runId] early. A running step is abandoned and refunded; everything already made is
     * released for the next collect, like a finished run. The run cost is not refunded.
     * Returns the running step's session id, which the caller abandons once playerMutex is
     * released (abandoning prunes heirloom stamps, which takes the lock itself).
     */
    internal suspend fun cancelUnlocked(runId: String, releaseSlot: Int): String? {
        var run = stateUnlocked().runs[runId] ?: return null
        if (!run.isActive) return null
        val running = run.currentSessionId
        run = refundStep(run).copy(currentSessionId = null)
        for (id in run.heldSessionIds) sessionRepo.moveCompletedSession(id, releaseSlot)
        if (run.heldSessionIds.isEmpty()) {
            updateUnlocked { it.copy(runs = it.runs - runId) }
        } else {
            saveRunUnlocked(run.copy(status = BlueprintRun.STATUS_FINISHED))
        }
        return running
    }

    /**
     * After a collect: takes back out of the bag what each collected run used up from its own
     * steps (those items were granted by the collect too), then forgets the run.
     */
    suspend fun settleCollected(collectedIds: Set<String>): BlueprintSettlement = playerRepo.playerMutex.withLock {
        val done = stateUnlocked().runs.values.filter { run ->
            run.status == BlueprintRun.STATUS_FINISHED && run.heldSessionIds.any { it in collectedIds }
        }
        if (done.isEmpty()) return@withLock BlueprintSettlement(emptyMap(), emptyList())
        val inventory: Map<String, Int> = json.decodeFromString(playerRepo.getOrCreatePlayer().inventory)
        val take = mutableMapOf<String, Int>()
        for (run in done) for ((item, qty) in run.stashConsumed) take[item] = (take[item] ?: 0) + qty
        val clamped = take.mapValues { (item, qty) -> minOf(qty, inventory[item] ?: 0) }.filterValues { it > 0 }
        if (clamped.isNotEmpty()) playerRepo.consumeItemsUnlocked(clamped)
        val ids = done.map { it.id }.toSet()
        updateUnlocked { s -> s.copy(runs = s.runs - ids) }
        BlueprintSettlement(take, done.map { it.name })
    }

    /** Cancels [runId]; the caller then restarts its owner's queue. */
    suspend fun cancel(runId: String) {
        val running = playerRepo.playerMutex.withLock {
            val run = stateUnlocked().runs[runId] ?: return@withLock null
            cancelUnlocked(runId, releaseSlotFor(run.owner))
        }
        running?.let { sessionRepo.abandonSession(it) }
    }

    suspend fun activeStepIds(): Set<String> =
        state().runs.values.mapNotNullTo(mutableSetOf()) { if (it.isActive) it.currentSessionId else null }

    /** The active run whose current step is [sessionId], if any. */
    suspend fun runWithStep(sessionId: String): BlueprintRun? =
        state().runs.values.firstOrNull { it.isActive && it.currentSessionId == sessionId }

    /** True if [sessionId] is the running step of an active run (its end shouldn't notify). */
    suspend fun isRunningStep(sessionId: String): Boolean =
        state().runs.values.any { it.isActive && it.currentSessionId == sessionId }

    /** Name of the run [sessionId] belonged to, if it just finished or paused. */
    suspend fun runForSession(sessionId: String): BlueprintRun? =
        state().runs.values.firstOrNull { sessionId in it.heldSessionIds || it.currentSessionId == sessionId }

    companion object {
        /** Versioned so a later format can still read old codes. */
        const val SHARE_PREFIX = "IFBP1:"

        fun releaseSlotFor(owner: String): Int =
            if (owner == Blueprints.PLAYER_RUN) 0 else owner.removePrefix("worker_").toIntOrNull() ?: 0

        fun ashForLog(logKey: String): String = when (logKey) {
            "oak_log"     -> "oak_ashes"
            "willow_log"  -> "willow_ashes"
            "maple_log"   -> "maple_ashes"
            "yew_log"     -> "yew_ashes"
            "magic_log"   -> "magic_ashes"
            "redwood_log" -> "redwood_ashes"
            else          -> "ashes"
        }
    }
}

internal fun Map<String, Int>.addCounts(other: Map<String, Int>): Map<String, Int> {
    if (other.isEmpty()) return this
    val out = toMutableMap()
    for ((k, v) in other) out[k] = (out[k] ?: 0) + v
    return out
}

internal fun Map<String, Int>.subtractCounts(other: Map<String, Int>): Map<String, Int> {
    if (other.isEmpty()) return this
    val out = toMutableMap()
    for ((k, v) in other) {
        val left = (out[k] ?: 0) - v
        if (left > 0) out[k] = left else out.remove(k)
    }
    return out
}
