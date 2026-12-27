package com.fantasyidler.repository

import com.fantasyidler.data.model.Enchanting
import com.fantasyidler.data.model.WorkerTier
import com.fantasyidler.data.model.SkillSession
import com.fantasyidler.data.model.Blueprints
import com.fantasyidler.data.json.CookingRecipe
import com.fantasyidler.data.model.EquipSlot
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.data.model.QueuedAction
import com.fantasyidler.data.model.SessionFrame
import com.fantasyidler.data.model.Skills
import com.fantasyidler.simulator.ArrowStats
import com.fantasyidler.simulator.HeirloomStats
import com.fantasyidler.simulator.MercantileSimulator
import com.fantasyidler.simulator.CombatSimulator
import com.fantasyidler.simulator.SkillSimulator
import com.fantasyidler.simulator.ThievingSimulator
import com.fantasyidler.simulator.XpTable
import com.fantasyidler.ui.viewmodel.combatLevelFrom
import com.fantasyidler.ui.viewmodel.workerRefundMaterials
import com.fantasyidler.util.toolEfficiency
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import javax.inject.Inject
import javax.inject.Singleton

private val GATHERING_SKILLS = setOf(
    Skills.MINING, Skills.WOODCUTTING, Skills.FISHING,
    Skills.AGILITY, Skills.THIEVING, Skills.MERCANTILE, "combat", "boss",
)

/**
 * Starts the next queued action for the hired worker.
 * Mirrors [QueuedSessionStarter] but reads from [PlayerFlags.hiredWorker.sessionQueue]
 * and calls [SessionRepository.startWorkerSession].
 */
@Singleton
class WorkerQueuedSessionStarter @Inject constructor(
    private val boostRepo: BoostRepository,
    private val playerRepo: PlayerRepository,
    private val sessionRepo: SessionRepository,
    private val gameData: GameDataRepository,
    private val blueprintRepo: BlueprintRepository,
    private val json: Json,
) {
    private val mutex = Mutex()

    private suspend fun blueprintSteps(slot: Int): BlueprintStepStarter {
        val flags = playerRepo.getFlagsUnlocked()
        val tier = (if (slot == 2) flags.hiredWorker2 else flags.hiredWorker)?.tier
        return blueprintSteps(slot, tier)
    }

    private fun blueprintSteps(slot: Int, tier: WorkerTier?) = object : BlueprintStepStarter {
        override val holdSlot = Blueprints.workerHoldSlot(slot)
        override val releaseSlot = slot
        override val followsPlayerLocation = false
        override fun craftCap(skill: String): Int {
            val cap = tier?.maxCraftQty ?: Int.MAX_VALUE
            return if (cap == Int.MAX_VALUE) cap else (cap / Enchanting.minutesPerCraft(skill)).coerceAtLeast(1)
        }
        override fun creditMultiplier(session: SkillSession) = session.efficiencyMultiplier
        override fun craftDurationMs(skill: String, crafts: Int) =
            crafts.toLong() * (tier?.craftingPerItemMs ?: 60_000L) * Enchanting.minutesPerCraft(skill)
        override suspend fun start(action: QueuedAction, startedAt: Long): SkillSession? {
            val before = sessionRepo.getActiveWorkerSession(slot)?.sessionId
            startQueuedAction(slot, action, startedAt)
            return sessionRepo.getActiveWorkerSession(slot)?.takeIf { it.sessionId != before }
        }
    }

    suspend fun startNextQueued(slot: Int = 1): Boolean {
        // Only the two town-worker slots have queues; the Pet Arena slot must never borrow one.
        if (slot !in 1..2) return false
        return playerRepo.playerMutex.withLock {
            mutex.withLock {
                val current = sessionRepo.getActiveWorkerSession(slot)
                if (current != null && !current.completed) return@withLock false
                if (blueprintRepo.advanceUnlocked(Blueprints.workerRunKey(slot), current, blueprintSteps(slot)) == BlueprintAdvance.BLOCKED) {
                    return@withLock sessionRepo.getActiveWorkerSession(slot)?.completed == false
                }
                var next = playerRepo.dequeueNextWorkerActionUnlocked(slot)
                while (next != null) {
                    try {
                        startQueuedAction(slot, next)
                        return@withLock true
                    } catch (_: ActionNoLongerQualifiesException) {
                        // Level gate no longer met (post-prestige): refund prepaid primaries
                        // plus catalyst before discarding, then try the next action (issue #2013).
                        next?.let { dropped ->
                            val refund = workerRefundMaterials(dropped, gameData)
                            if (refund.isNotEmpty()) playerRepo.addItemsUnlocked(refund)
                            if (dropped.coinRefund > 0) playerRepo.addCoinsUnlocked(dropped.coinRefund)
                        }
                        next = playerRepo.dequeueNextWorkerActionUnlocked(slot)
                    } catch (_: Exception) {
                        playerRepo.requeueWorkerActionAtFrontUnlocked(slot, next)
                        return@withLock false
                    }
                }
                false
            }
        }
    }

    private suspend fun startQueuedAction(slot: Int, action: QueuedAction, startedAt: Long? = null) {
        if (action.skillName == Blueprints.QUEUE_SKILL) {
            val started = blueprintRepo.beginRunUnlocked(
                owner       = Blueprints.workerRunKey(slot),
                blueprintId = action.activityKey,
                target      = action.qty,
                useStock    = action.blueprintUseStock,
                isElder     = false,
                startAt     = System.currentTimeMillis(),
                ctx         = blueprintSteps(slot),
            )
            if (!started && action.coinRefund > 0) playerRepo.addCoinsUnlocked(action.coinRefund)
            return
        }
        val player    = playerRepo.getOrCreatePlayer()
        val levels:   Map<String, Int>     = json.decodeFromString(player.skillLevels)
        val xpMap:    Map<String, Long>    = json.decodeFromString(player.skillXp)
        val equipped: Map<String, String?> = json.decodeFromString(player.equipped)
        val inventory: Map<String, Int>    = json.decodeFromString(player.inventory)
        val flags: PlayerFlags             = json.decodeFromString(player.flags)
        val equipMap = HeirloomStats.resolveAll(gameData.equipment, levels, flags.heirloomXp)
        val worker = (if (slot == 2) flags.hiredWorker2 else flags.hiredWorker) ?: return
        val tier = worker.tier
        val agilityLevel = levels[Skills.AGILITY] ?: 1
        val equippedCapeData = equipped[EquipSlot.CAPE]?.let { gameData.equipment[it] }
        val attackCapeMult   = resolveCapeMultiplier("attack", equippedCapeData, inventory.keys, flags.townBuildingTiers, boostRepo.capeScalingBySkill(flags), gameData.equipment, flags.ironman)
        val strengthCapeMult = resolveCapeMultiplier("strength", equippedCapeData, inventory.keys, flags.townBuildingTiers, boostRepo.capeScalingBySkill(flags), gameData.equipment, flags.ironman)
        val defenseCapeMult  = resolveCapeMultiplier("defense", equippedCapeData, inventory.keys, flags.townBuildingTiers, boostRepo.capeScalingBySkill(flags), gameData.equipment, flags.ironman)
        val rangedCapeMult   = resolveCapeMultiplier("ranged", equippedCapeData, inventory.keys, flags.townBuildingTiers, boostRepo.capeScalingBySkill(flags), gameData.equipment, flags.ironman)
        val magicCapeMult    = resolveCapeMultiplier("magic", equippedCapeData, inventory.keys, flags.townBuildingTiers, boostRepo.capeScalingBySkill(flags), gameData.equipment, flags.ironman)
        val prayerCapeMult   = resolveCapeMultiplier("prayer", equippedCapeData, inventory.keys, flags.townBuildingTiers, boostRepo.capeScalingBySkill(flags), gameData.equipment, flags.ironman)
        // Same post-prestige rule as QueuedSessionStarter (issue #1605): still qualifying at
        // the current level runs and pays at that level, no longer qualifying drops the
        // action, and gate-less activities keep the queue-time floor (XP zeroed).
        val currentLevel = when (action.skillName) {
            "boss", "combat" -> combatLevelFrom(levels)
            else -> levels[action.skillName] ?: 1
        }
        val requiredLevel = queuedActionRequiredLevel(action, gameData)
        val levelAtStart = when {
            requiredLevel == null        -> maxOf(currentLevel, action.levelAtQueue)
            currentLevel < requiredLevel -> throw ActionNoLongerQualifiesException()
            else                         -> currentLevel
        }

        val isGathering = action.skillName in GATHERING_SKILLS
        val efficiencyMultiplier = if (isGathering) tier.combinedGatheringMultiplier else 1.0f
        val durationMs = if (isGathering) tier.durationMs
                         else action.estimatedDurationMs.takeIf { it > 0 } ?: tier.durationMs

        when (action.skillName) {
            Skills.MINING -> {
                val oreKey  = action.activityKey
                val oreData = gameData.ores[oreKey] ?: return
                val result  = SkillSimulator.simulateMining(
                    oreKey         = oreKey,
                    oreData        = oreData,
                    gems           = gameData.gems,
                    startXp        = xpMap[Skills.MINING] ?: 0L,
                    agilityLevel   = agilityLevel,
                    petBoostPct    = 0,
                    toolEfficiency = gameData.toolEfficiency(equipped[EquipSlot.PICKAXE], EquipSlot.PICKAXE, oreData.levelRequired, skillLevels = levels, heirloomXp = flags.heirloomXp) * boostRepo.toolEffMultiplier(Skills.MINING, flags, levels[Skills.MINING] ?: 1),
                    petDropKey     = null,
                    petDropChance  = 0.0,
                    gemChanceMult  = boostRepo.bonusRollMultiplier(Skills.MINING, flags),
                )
                startSession(slot, action, startedAt, result.frames, durationMs, efficiencyMultiplier, levelAtStart)
            }
            Skills.WOODCUTTING -> {
                val treeKey  = action.activityKey
                val treeData = gameData.trees[treeKey] ?: return
                val result   = SkillSimulator.simulateWoodcutting(
                    treeData       = treeData,
                    startXp        = xpMap[Skills.WOODCUTTING] ?: 0L,
                    agilityLevel   = agilityLevel,
                    petBoostPct    = 0,
                    toolEfficiency = gameData.toolEfficiency(equipped[EquipSlot.AXE], EquipSlot.AXE, treeData.levelRequired, skillLevels = levels, heirloomXp = flags.heirloomXp) * boostRepo.toolEffMultiplier(Skills.WOODCUTTING, flags, levels[Skills.WOODCUTTING] ?: 1),
                    petDropKey     = null,
                    petDropChance  = 0.0,
                )
                startSession(slot, action, startedAt, result.frames, durationMs, efficiencyMultiplier, levelAtStart)
            }
            Skills.FISHING -> {
                val fishKey  = action.activityKey
                val fishData = gameData.fish[fishKey] ?: return
                val result   = SkillSimulator.simulateFishing(
                    fishKey        = fishKey,
                    fishData       = fishData,
                    startXp        = xpMap[Skills.FISHING] ?: 0L,
                    agilityLevel   = agilityLevel,
                    petBoostPct    = 0,
                    rodEfficiency  = gameData.toolEfficiency(equipped[EquipSlot.FISHING_ROD], EquipSlot.FISHING_ROD, fishData.levelRequired, skillLevels = levels, heirloomXp = flags.heirloomXp) * boostRepo.toolEffMultiplier(Skills.FISHING, flags, levels[Skills.FISHING] ?: 1),
                    petDropKey     = null,
                    petDropChance  = 0.0,
                )
                startSession(slot, action, startedAt, result.frames, durationMs, efficiencyMultiplier, levelAtStart)
            }
            Skills.AGILITY -> {
                val courseKey  = action.activityKey
                val courseData = gameData.agilityCourses[courseKey] ?: return
                val result     = SkillSimulator.simulateAgility(
                    courseData     = courseData,
                    startXp        = xpMap[Skills.AGILITY] ?: 0L,
                    agilityLevel   = agilityLevel,
                    petBoostPct    = 0,
                    toolEfficiency = gameData.toolEfficiency(equipped[EquipSlot.GRAPPLING_HOOK], EquipSlot.GRAPPLING_HOOK, courseData.levelRequired, skillLevels = levels, heirloomXp = flags.heirloomXp),
                )
                startSession(slot, action, startedAt, result.frames, durationMs, efficiencyMultiplier, levelAtStart)
            }
            Skills.FIREMAKING -> {
                val logKey  = action.activityKey
                val qty     = action.qty.takeIf { it > 0 } ?: return
                val logData = gameData.logs[logKey] ?: return
                val ashKey  = ashForLog(logKey)
                val frames  = buildCraftFrames(xpMap[Skills.FIREMAKING] ?: 0L, qty, logData.xpPerLog.toDouble(), 1, ashKey,
                    efficiency = gameData.toolEfficiency(equipped[EquipSlot.TINDERBOX], EquipSlot.TINDERBOX, logData.levelRequired, skillLevels = levels, heirloomXp = flags.heirloomXp))
                startSession(slot, action, startedAt, frames, durationMs, efficiencyMultiplier, levelAtStart)
            }
            Skills.RUNECRAFTING -> {
                val runeKey  = action.activityKey
                val runeData = gameData.runes[runeKey] ?: return
                val qty      = action.qty.takeIf { it > 0 } ?: return
                val startXp  = xpMap[Skills.RUNECRAFTING] ?: 0L
                val level    = XpTable.levelForXp(startXp)
                val ashBonus = action.catalystKey?.let { ashRuneBonus(it) } ?: 0
                val mult     = (when { level >= 75 -> 3; level >= 50 -> 2; else -> 1 }) + ashBonus
                val totalRunes   = mult * qty
                val totalXpGain  = (runeData.xpPerRune * totalRunes).toInt()
                val xpAfter      = startXp + totalXpGain
                val frames = listOf(SessionFrame(
                    minute      = 1,
                    xpGain      = totalXpGain,
                    xpBefore    = startXp,
                    xpAfter     = xpAfter,
                    levelBefore = level,
                    levelAfter  = XpTable.levelForXp(xpAfter),
                    items       = mapOf(runeKey to totalRunes),
                    leveledUp   = XpTable.levelForXp(xpAfter) > level,
                    kills       = qty,
                ))
                // Ashes were prepaid at order time; the stored qty is preferred and legacy
                // actions without it fall back to the order-time cost (issue #2013).
                val catalystQty = if (action.catalystKey != null) action.catalystQty.takeIf { it > 0 } ?: (qty + 9) / 10 else 0
                startSession(slot, action, startedAt, frames, durationMs, efficiencyMultiplier, levelAtStart, action.catalystKey, catalystQty)
            }
            Skills.PRAYER -> {
                val boneKey     = action.activityKey
                val bone        = gameData.bones[boneKey] ?: return
                val qty         = action.qty.takeIf { it > 0 } ?: return
                val startXp     = xpMap[Skills.PRAYER] ?: 0L
                val totalXpGain = bone.xpPerBone.toInt() * qty
                val xpAfter     = startXp + totalXpGain
                val frames = listOf(SessionFrame(
                    minute      = 1,
                    xpGain      = totalXpGain,
                    xpBefore    = startXp,
                    xpAfter     = xpAfter,
                    levelBefore = XpTable.levelForXp(startXp),
                    levelAfter  = XpTable.levelForXp(xpAfter),
                    leveledUp   = XpTable.levelForXp(xpAfter) > XpTable.levelForXp(startXp),
                    kills       = qty,
                ))
                startSession(slot, action, startedAt, frames, durationMs, efficiencyMultiplier, levelAtStart)
            }
            Skills.SMITHING -> {
                val r   = gameData.smithingRecipes[action.activityKey] ?: return
                val qty = action.qty.takeIf { it > 0 } ?: return
                val frames = buildCraftFrames(xpMap[Skills.SMITHING] ?: 0L, qty, r.xpPerItem, r.outputQuantity, action.activityKey,
                    efficiency = gameData.toolEfficiency(equipped[EquipSlot.HAMMER], EquipSlot.HAMMER, r.levelRequired, skillLevels = levels, heirloomXp = flags.heirloomXp))
                startSession(slot, action, startedAt, frames, durationMs, efficiencyMultiplier, levelAtStart)
            }
            Skills.COOKING -> {
                val r: CookingRecipe = gameData.cookingRecipes[action.activityKey] ?: return
                val qty = action.qty.takeIf { it > 0 } ?: return
                val frames = buildCraftFrames(xpMap[Skills.COOKING] ?: 0L, qty, r.xpPerItem, 1, r.cookedItem,
                    efficiency = gameData.toolEfficiency(equipped[EquipSlot.FRYING_PAN], EquipSlot.FRYING_PAN, r.levelRequired, skillLevels = levels, heirloomXp = flags.heirloomXp))
                startSession(slot, action, startedAt, frames, durationMs, efficiencyMultiplier, levelAtStart)
            }
            Skills.FLETCHING -> {
                val r   = gameData.fletchingRecipes[action.activityKey] ?: return
                val qty = action.qty.takeIf { it > 0 } ?: return
                val frames = buildCraftFrames(xpMap[Skills.FLETCHING] ?: 0L, qty, r.xpPerItem, r.outputQuantity, r.itemName)
                startSession(slot, action, startedAt, frames, durationMs, efficiencyMultiplier, levelAtStart)
            }
            Skills.CRAFTING -> {
                val r   = gameData.craftingRecipes[action.activityKey] ?: return
                val qty = action.qty.takeIf { it > 0 } ?: return
                val frames = buildCraftFrames(xpMap[Skills.CRAFTING] ?: 0L, qty, r.xpPerItem, r.outputQuantity, action.activityKey)
                startSession(slot, action, startedAt, frames, durationMs, efficiencyMultiplier, levelAtStart)
            }
            Skills.HERBLORE -> {
                val r           = gameData.herbloreRecipes[action.activityKey] ?: return
                val qty         = action.qty.takeIf { it > 0 } ?: return
                val catalystKey = action.catalystKey
                val outputKey   = if (catalystKey != null) "enhanced_${action.activityKey}" else action.activityKey
                // Blueprint steps arrive with the ash already paid (catalystQty); worker orders pay it here.
                val ashPaid = if (catalystKey == null) 0 else action.catalystQty.takeIf { it > 0 }
                    ?: qty.also { playerRepo.consumeItemsUnlocked(mapOf(catalystKey to it)) }
                val frames = buildCraftFrames(xpMap[Skills.HERBLORE] ?: 0L, qty, r.xpPerItem, r.outputQuantity, outputKey)
                // Record the just-consumed catalyst so dismiss can refund it (issue #2013).
                startSession(slot, action, startedAt, frames, durationMs, efficiencyMultiplier, levelAtStart, catalystKey, ashPaid)
            }
            Skills.CONSTRUCTION -> {
                val r   = gameData.constructionRecipes[action.activityKey] ?: return
                val qty = action.qty.takeIf { it > 0 } ?: return
                val frames = buildCraftFrames(xpMap[Skills.CONSTRUCTION] ?: 0L, qty, r.xpPerItem, r.outputQuantity, action.activityKey)
                startSession(slot, action, startedAt, frames, durationMs, efficiencyMultiplier, levelAtStart)
            }
            Skills.ENCHANTING -> {
                val r   = gameData.enchantingRecipes[action.activityKey] ?: return
                val qty = action.qty.takeIf { it > 0 } ?: return
                val frames = buildCraftFrames(xpMap[Skills.ENCHANTING] ?: 0L, qty, r.xpPerItem, r.outputQuantity, action.activityKey)
                startSession(slot, action, startedAt, frames, durationMs, efficiencyMultiplier, levelAtStart)
            }
            Skills.MERCANTILE -> {
                val route  = gameData.tradeRoutes.firstOrNull { it.id == action.activityKey } ?: return
                val result = MercantileSimulator.simulate(route, xpMap[Skills.MERCANTILE] ?: 0L, agilityLevel)
                startSession(slot, action, startedAt, result.frames, durationMs, efficiencyMultiplier, levelAtStart)
            }
            Skills.THIEVING -> {
                val npcKey  = action.activityKey
                val npc     = gameData.thievingNpcs[npcKey] ?: return
                val result  = ThievingSimulator.simulate(
                    npcKey         = npcKey,
                    npc            = npc,
                    startXp        = xpMap[Skills.THIEVING] ?: 0L,
                    thievingLevel  = levels[Skills.THIEVING] ?: 1,
                    agilityLevel   = agilityLevel,
                    toolEfficiency = gameData.toolEfficiency(equipped[EquipSlot.LOCKPICK], EquipSlot.LOCKPICK, npc.levelRequired, skillLevels = levels, heirloomXp = flags.heirloomXp),
                    successBonus = boostRepo.thievingSuccessBonus(flags),
                )
                startSession(slot, action, startedAt, result.frames, durationMs, efficiencyMultiplier, levelAtStart)
            }
            "boss" -> {
                val bossKey = action.activityKey
                val boss    = gameData.bosses[bossKey] ?: return
                val bossWeapon = (flags.activeWeaponSlot
                    ?: EquipSlot.WEAPON_SLOTS.firstOrNull { equipped[it] != null }
                    ?: EquipSlot.WEAPON).let { equipped[it] }.let { equipMap[it] }
                val combatStyle = when (bossWeapon?.combatStyle) {
                    "ranged"   -> "ranged"
                    "magic"    -> "magic"
                    "strength" -> "strength"
                    else       -> "melee"
                }
                val totalAtkBonus = EquipSlot.ARMOR_SLOTS.sumOf { slot ->
                    val eq = equipMap[equipped[slot]]
                    when (combatStyle) { "ranged" -> eq?.rangedAttackBonus ?: 0; "magic" -> eq?.magicAttackBonus ?: 0; else -> eq?.attackBonus ?: 0 }
                } + when (combatStyle) { "ranged" -> bossWeapon?.rangedAttackBonus ?: bossWeapon?.attackBonus ?: 0; "magic" -> bossWeapon?.magicAttackBonus ?: 0; else -> bossWeapon?.attackBonus ?: 0 }
                val totalStrBonus = EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.strengthBonus ?: 0 } + (bossWeapon?.strengthBonus ?: 0)
                val totalDefBonus = EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.defenseBonus  ?: 0 } + (bossWeapon?.defenseBonus  ?: 0)
                val totalMagicDmgBonus = if (combatStyle == "magic") EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.magicDamageBonus ?: 0 } + (bossWeapon?.magicDamageBonus ?: 0) else 0
                val equippedFoodKeys = flags.equippedFood.keys
                // Worker sessions never deduct food at collect, so they simulate
                // against the live supply with no backlog reservation (issue #1960
                // follow-up review): subtracting player-pending here would penalize
                // worker fights for food that is never deducted from anyone, while
                // worker backlog correctly stays out of the player reservation.
                val availableFood    = inventory.filterKeys { it in equippedFoodKeys }
                val spell = gameData.spells[flags.activeSpell]
                val preferredArrow = flags.equippedArrows?.takeIf { (inventory[it] ?: 0) > 0 }
                val orderedWorkerBossArrowKeys = if (preferredArrow != null)
                    listOf(preferredArrow) + ARROW_TIERS.reversed().filter { it != preferredArrow && (inventory[it] ?: 0) > 0 }
                    else ARROW_TIERS.filter { (inventory[it] ?: 0) > 0 }
                val availableArrows = orderedWorkerBossArrowKeys.associateWith { inventory[it] ?: 0 }
                val bossFrames = CombatSimulator.simulateBoss(
                    boss               = boss,
                    bossKey            = bossKey,
                    playerAttack       = ((levels[Skills.ATTACK]    ?: 1) * attackCapeMult).toInt(),
                    playerStrength     = ((levels[Skills.STRENGTH]  ?: 1) * strengthCapeMult).toInt(),
                    playerDefence      = (((levels[Skills.DEFENSE]  ?: 1) * defenseCapeMult).toInt() + totalDefBonus),
                    playerHp           = levels[Skills.HITPOINTS] ?: 1,
                    weaponAttackBonus  = totalAtkBonus,
                    weaponStrBonus     = totalStrBonus,
                    combatStyle        = combatStyle,
                    playerRanged       = ((levels[Skills.RANGED] ?: 1) * rangedCapeMult).toInt(),
                    playerMagic        = ((levels[Skills.MAGIC]  ?: 1) * magicCapeMult).toInt(),
                    arrowStrengthBonuses = ARROW_STRENGTH_BONUS,
                    spellMaxHit        = (spell?.maxHit ?: 0) + totalMagicDmgBonus,
                    availableArrows    = availableArrows,
                    equippedFood       = availableFood,
                    foodHealValues     = boostRepo.boostedFoodHeal(flags, gameData.foodHealValues),
                    blessingDefBonus   = ChurchRepository.defBonus(flags, prayerCapeMult, gameData.blessings),
                    attackSpeedSec     = bossWeapon?.attackSpeed ?: CombatSimulator.BASE_ATTACK_SPEED_SEC,
                    eatThresholdPct    = flags.foodEatThresholdPct,
                    foodEatOrder       = flags.foodEatOrder,
                    blockedRareDrops   = HeirloomStats.ownedHeirloomKeys(gameData.equipment, inventory) + sessionRepo.pendingHeirloomKeys(),
                )
                startSession(slot, action, startedAt, bossFrames, durationMs, efficiencyMultiplier, levelAtStart)
            }
            "combat" -> {
                val dungeonKey = action.activityKey
                val dungeon    = gameData.dungeons[dungeonKey] ?: return
                val activeWeaponSlot = flags.activeWeaponSlot
                    ?: EquipSlot.WEAPON_SLOTS.firstOrNull { equipped[it] != null }
                    ?: EquipSlot.WEAPON
                val weaponKey  = equipped[activeWeaponSlot]
                val weapon     = weaponKey?.let { equipMap[it] }
                val combatStyle = when (weapon?.combatStyle) {
                    "ranged"   -> "ranged"
                    "magic"    -> "magic"
                    "strength" -> "strength"
                    else       -> "attack"
                }
                val totalAtkBonus = EquipSlot.ARMOR_SLOTS.sumOf { slot ->
                    val eq = equipMap[equipped[slot]]
                    when (combatStyle) { "ranged" -> eq?.rangedAttackBonus ?: 0; "magic" -> eq?.magicAttackBonus ?: 0; else -> eq?.attackBonus ?: 0 }
                } + when (combatStyle) { "ranged" -> weapon?.rangedAttackBonus ?: weapon?.attackBonus ?: 0; "magic" -> weapon?.magicAttackBonus ?: 0; else -> weapon?.attackBonus ?: 0 }
                val totalStrBonus = EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.strengthBonus ?: 0 } + (weapon?.strengthBonus ?: 0)
                val totalDefBonus = EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.defenseBonus  ?: 0 } + (weapon?.defenseBonus  ?: 0)
                val totalMagicDmgBonus = if (combatStyle == "magic") EquipSlot.ARMOR_SLOTS.sumOf { equipMap[equipped[it]]?.magicDamageBonus ?: 0 } + (weapon?.magicDamageBonus ?: 0) else 0
                val equippedFoodKeys = flags.equippedFood.keys
                // Same free-food reasoning as the boss branch above: no reservation.
                val availableFood    = inventory.filterKeys { it in equippedFoodKeys }
                val spell = gameData.spells[flags.activeSpell]
                val preferredArrow = flags.equippedArrows?.takeIf { (inventory[it] ?: 0) > 0 }
                val orderedWorkerCombatArrowKeys = if (preferredArrow != null)
                    listOf(preferredArrow) + ARROW_TIERS.reversed().filter { it != preferredArrow && (inventory[it] ?: 0) > 0 }
                    else ARROW_TIERS.filter { (inventory[it] ?: 0) > 0 }
                val availableArrows = orderedWorkerCombatArrowKeys.associateWith { inventory[it] ?: 0 }
                val result = CombatSimulator.simulateDungeon(
                    dungeon             = dungeon,
                    enemies             = gameData.enemies,
                    playerAttack        = ((levels[Skills.ATTACK]    ?: 1) * attackCapeMult).toInt(),
                    playerStrength      = ((levels[Skills.STRENGTH]  ?: 1) * strengthCapeMult).toInt(),
                    playerDefence       = (((levels[Skills.DEFENSE]  ?: 1) * defenseCapeMult).toInt() + totalDefBonus),
                    playerHp            = levels[Skills.HITPOINTS] ?: 1,
                    blessingDefBonus    = ChurchRepository.defBonus(flags, prayerCapeMult, gameData.blessings),
                    weaponAttackBonus   = totalAtkBonus,
                    weaponStrengthBonus = totalStrBonus,
                    combatStyle         = combatStyle,
                    playerRanged        = ((levels[Skills.RANGED]    ?: 1) * rangedCapeMult).toInt(),
                    playerMagic         = ((levels[Skills.MAGIC]     ?: 1) * magicCapeMult).toInt(),
                    arrowStrengthBonuses = ARROW_STRENGTH_BONUS,
                    spellMaxHit         = (spell?.maxHit ?: 0) + totalMagicDmgBonus,
                    agilityLevel        = agilityLevel,
                    floorReductionMin     = boostRepo.sessionFloorReductionMin(flags, includePets = false),
                    petBoostPct         = 0,
                    equippedFood        = availableFood,
                    foodHealValues      = boostRepo.boostedFoodHeal(flags, gameData.foodHealValues),
                    availableArrows     = availableArrows,
                    attackSpeedSec      = weapon?.attackSpeed ?: CombatSimulator.BASE_ATTACK_SPEED_SEC,
                    eatThresholdPct     = flags.foodEatThresholdPct,
                    foodEatOrder        = flags.foodEatOrder,
                )
                startSession(slot, action, startedAt, result.frames, durationMs, efficiencyMultiplier, levelAtStart)
            }
        }
    }

    private suspend fun startSession(
        slot: Int,
        action: QueuedAction,
        startedAt: Long?,
        frames: List<SessionFrame>,
        durationMs: Long,
        efficiencyMultiplier: Float,
        levelAtStart: Int = 0,
        catalystKey: String? = null,
        catalystQty: Int = 0,
    ) {
        sessionRepo.startWorkerSession(
            workerSlot           = slot,
            skillName            = action.skillName,
            activityKey          = action.activityKey,
            frames               = encodeFrames(frames),
            durationMs           = durationMs,
            skillDisplayName     = action.skillDisplayName,
            efficiencyMultiplier = efficiencyMultiplier,
            levelAtStart         = levelAtStart,
            weaponSlot           = action.weaponSlot,
            playerMutexHeld = true,
            catalystKey = catalystKey,
            catalystQty = catalystQty,
            startedAt = startedAt,
        )
    }

    private fun encodeFrames(frames: List<SessionFrame>): String =
        json.encodeToString(json.serializersModule.serializer<List<SessionFrame>>(), frames)

    private fun ashForLog(logKey: String): String = when (logKey) {
        "oak_log"     -> "oak_ashes"
        "willow_log"  -> "willow_ashes"
        "maple_log"   -> "maple_ashes"
        "yew_log"     -> "yew_ashes"
        "magic_log"   -> "magic_ashes"
        "redwood_log" -> "redwood_ashes"
        else          -> "ashes"
    }


    private fun ashRuneBonus(ashKey: String): Int = when (ashKey) {
        "ashes"         -> 1
        "oak_ashes"     -> 2
        "willow_ashes"  -> 3
        "maple_ashes"   -> 4
        "yew_ashes"     -> 5
        "magic_ashes"   -> 6
        "redwood_ashes" -> 7
        else            -> 0
    }

    private fun buildCraftFrames(startXp: Long, qty: Int, xpPerItem: Double, outputQty: Int, outputKey: String, efficiency: Float = 1.0f): List<SessionFrame> {
        val totalXpGain = (xpPerItem * qty * efficiency).toInt()
        val xpAfter     = startXp + totalXpGain
        return listOf(SessionFrame(
            minute      = 1,
            xpGain      = totalXpGain,
            xpBefore    = startXp,
            xpAfter     = xpAfter,
            levelBefore = XpTable.levelForXp(startXp),
            levelAfter  = XpTable.levelForXp(xpAfter),
            items       = mapOf(outputKey to outputQty * qty),
            leveledUp   = XpTable.levelForXp(xpAfter) > XpTable.levelForXp(startXp),
            kills       = qty,
        ))
    }

    private val ARROW_TIERS = ArrowStats.TIERS_BEST_FIRST

    private val ARROW_STRENGTH_BONUS = ArrowStats.STRENGTH_BONUS
}
