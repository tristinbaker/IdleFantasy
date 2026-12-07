package com.fantasyidler.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fantasyidler.simulator.PetBattle
import com.fantasyidler.R
import com.fantasyidler.data.model.EquipSlot
import com.fantasyidler.data.model.OwnedPet
import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.data.model.QuestProgress
import com.fantasyidler.data.model.QueuedAction
import com.fantasyidler.data.model.SessionFrame
import com.fantasyidler.data.model.Skills
import com.fantasyidler.repository.isleXpMult
import com.fantasyidler.repository.BoostRepository
import com.fantasyidler.repository.ChurchRepository
import com.fantasyidler.repository.DailyQuestRepository
import com.fantasyidler.repository.GameDataRepository
import com.fantasyidler.repository.GuildRepository
import com.fantasyidler.repository.PlayerRepository
import com.fantasyidler.repository.QuestRepository
import com.fantasyidler.data.json.SeasonalBountyTaskData
import com.fantasyidler.repository.SeasonalEventRepository
import com.fantasyidler.repository.SessionRepository
import com.fantasyidler.repository.TownRepository
import com.fantasyidler.repository.WeeklyQuestRepository
import com.fantasyidler.repository.blessingPrayerCapeMult
import com.fantasyidler.simulator.SkillSimulator
import com.fantasyidler.simulator.XpTable
import com.fantasyidler.util.GameStrings
import com.fantasyidler.util.craftDurationEfficiency
import com.fantasyidler.util.withAppLocale
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import kotlin.random.Random
import javax.inject.Inject

// ---------------------------------------------------------------------------
// Quest fill suggestion (shown in CraftSheet when quests match the recipe)
// ---------------------------------------------------------------------------

data class QuestFillSuggestion(val label: String, val qty: Int)

/** Ordinal order is the display order of the indicator icons. */
enum class QuestCategory(val emoji: String) {
    DAILY("⏰"),
    WEEKLY("📅"),
    SEASONAL("🎯"),
    GUILD_DAILY("⚒️"),
    GUILD("🏰"),
    MAIN("📜"),
}

data class QuestIndicator(
    val category: QuestCategory,
    val isCompletable: Boolean,
    /** Source quest id, used to dedupe skill-row counts when one quest spans many activities. */
    val questId: String = "",
    /** Custom emoji override (e.g. seasonal event's iconEmoji), falling back to category.emoji. */
    val customEmoji: String? = null,
) {
    val emoji: String get() = customEmoji ?: category.emoji
}

// ---------------------------------------------------------------------------
// Unified recipe model (normalises all 4 recipe types for display + crafting)
// ---------------------------------------------------------------------------

data class CraftableRecipe(
    val key: String,
    val displayName: String,
    val levelRequired: Int,
    /** Ingredients per single craft action (before multiplying by quantity). */
    val materials: Map<String, Int>,
    /** Item key added to inventory on success. */
    val outputKey: String,
    val outputQty: Int,
    val xpPerItem: Double,
    val skillName: String,
    val outputAttackBonus: Int = 0,
    val outputStrengthBonus: Int = 0,
    val outputDefenseBonus: Int = 0,
    val outputHealingValue: Int = 0,
    val outputDamage: Int = 0,
    val outputRequirements: Map<String, Int> = emptyMap(),
    val outputRangedAttackBonus: Int = 0,
    val outputRangedStrengthBonus: Int = 0,
    val outputMagicAttackBonus: Int = 0,
    val outputMagicDamageBonus: Int = 0,
    /** Broad category for filter chips (e.g. "Weapon", "Armour", "Bar", "Food"). */
    val category: String = "",
    /** Material tier for filter chips (e.g. "Bronze", "Iron", "Rune"). */
    val tier: String = "",
    /** Combat stat bonuses granted by this consumable (herblore only). */
    val effects: Map<String, Int> = emptyMap(),
    /** Combat style of the output weapon, if applicable (e.g. "attack", "ranged", "magic"). */
    val outputCombatStyle: String? = null,
)

private fun tierFromKey(key: String) =
    key.substringBefore('_').replaceFirstChar { it.uppercase() }

/** Crafting filter category from the recipe type: jewellery, ranged or magic armour, or materials (tanning, spinning). */
private fun craftingCategory(type: String): String = when (type) {
    "ranged_armour" -> "Ranged Armour"
    "magic_armour"  -> "Magic Armour"
    "material"      -> "Material"
    else            -> "Jewellery"
}

/** Herblore filter category, derived from the recipe key: brews, super/overload potions, or plain potions. */
private fun herbloreCategory(key: String): String = when {
    key.endsWith("_brew")                              -> "Brew"
    key.startsWith("super_") || key == "overload_potion" -> "Super Potion"
    else                                                -> "Potion"
}

private val CONSTRUCTION_WOOD_TIERS = listOf("redwood", "magic", "yew", "maple", "willow", "oak")

private fun constructionTierFromMaterials(materials: Map<String, Int>): String {
    val woodTier = CONSTRUCTION_WOOD_TIERS.firstOrNull { "${it}_plank" in materials }
    return when {
        woodTier != null                                            -> woodTier.replaceFirstChar { it.uppercase() }
        "plank" in materials                                        -> "Plank"
        "stone" in materials || "carved_stone" in materials          -> "Stone"
        else                                                         -> ""
    }
}

private val ARMOUR_SLOTS = setOf(
    EquipSlot.HEAD, EquipSlot.BODY, EquipSlot.LEGS,
    EquipSlot.BOOTS, EquipSlot.CAPE, EquipSlot.SHIELD,
)

// ---------------------------------------------------------------------------
// UI state
// ---------------------------------------------------------------------------

data class CraftingUiState(
    val smithingLevel:      Int = 1,
    val cookingLevel:       Int = 1,
    val fletchingLevel:     Int = 1,
    val craftingLevel:      Int = 1,
    val herbloreLevel:      Int = 1,
    val constructionLevel:  Int = 1,
    val skillLevels:        Map<String, Int> = emptyMap(),
    val skillXp:        Map<String, Long> = emptyMap(),
    val inventory:      Map<String, Int> = emptyMap(),
    /** Inventory minus materials already reserved by active session + queue. */
    val effectiveInventory: Map<String, Int> = emptyMap(),
    /** Non-null while the craft-quantity sheet is open. */
    val selectedRecipe: CraftableRecipe? = null,
    /** Ash catalyst key selected for a herblore brew, or null for no catalyst. */
    val herbloreAshKey: String? = null,
    val snackbarMessage: String? = null,
    val isLoading: Boolean = true,
    val questFills: List<QuestFillSuggestion> = emptyList(),
    val recipeQuests: Map<String, List<QuestIndicator>> = emptyMap(),
    /** Actual per-item craft duration for [selectedRecipe], tool efficiency applied. 0 if nothing selected. */
    val craftPerItemMs: Long = 0L,
    val isQueueFull: Boolean = false,
    /** Full XP multiplier for [selectedRecipe] (tool efficiency, pet, XP boost, blessing), matching what collection awards. */
    val craftXpMult: Double = 1.0,
    /** Recipe keys gated behind prestige unlock nodes the player does not own. */
    val hiddenRecipeKeys: Set<String> = emptySet(),
    /** True when the player is currently on Elder Isle. CraftSkillSheet filters the recipe
     *  list to isle-only entries when this is true. */
    val onElderIsle: Boolean = false,
) {
    /** Returns how many times [recipe] can be crafted given [effectiveInventory]. */
    fun maxCraftable(recipe: CraftableRecipe): Int {
        if (recipe.materials.isEmpty()) return 0
        return recipe.materials.minOf { (item, needed) ->
            (effectiveInventory[item] ?: 0) / needed
        }
    }

    /** True if the player meets the level requirement for [recipe]. */
    fun meetsLevel(recipe: CraftableRecipe): Boolean = when (recipe.skillName) {
        Skills.SMITHING      -> smithingLevel      >= recipe.levelRequired
        Skills.COOKING       -> cookingLevel       >= recipe.levelRequired
        Skills.FLETCHING     -> fletchingLevel     >= recipe.levelRequired
        Skills.CRAFTING      -> craftingLevel      >= recipe.levelRequired
        Skills.HERBLORE      -> herbloreLevel      >= recipe.levelRequired
        Skills.CONSTRUCTION  -> constructionLevel  >= recipe.levelRequired
        else                 -> (skillLevels[recipe.skillName] ?: 1) >= recipe.levelRequired
    }
}

// ---------------------------------------------------------------------------
// ViewModel
// ---------------------------------------------------------------------------

@HiltViewModel
class CraftingViewModel @Inject constructor(
    private val boostRepo: BoostRepository,
    @ApplicationContext private val context: Context,
    private val playerRepo: PlayerRepository,
    private val sessionRepo: SessionRepository,
    private val gameData: GameDataRepository,
    private val questRepo: QuestRepository,
    private val dailyQuestRepo: DailyQuestRepository,
    private val weeklyQuestRepo: WeeklyQuestRepository,
    private val guildRepo: GuildRepository,
    private val seasonalEventRepo: SeasonalEventRepository,
    private val townRepo: TownRepository,
    private val json: Json,
) : ViewModel() {

    private val _extra = MutableStateFlow(CraftingUiState())

    private val scrollIndices = mutableMapOf<Int, Int>()
    fun getScrollIndex(tab: Int): Int = scrollIndices[tab] ?: 0
    fun saveScrollIndex(tab: Int, index: Int) { scrollIndices[tab] = index }

    val uiState: StateFlow<CraftingUiState> = combine(
        playerRepo.playerFlow,
        sessionRepo.activeSessionFlow,
        _extra,
        questRepo.observeProgress(),
    ) { player, _, extra, questProgress ->
        if (player == null) {
            extra
        } else {
            val mainlandLevels: Map<String, Int> = json.decodeFromString(player.skillLevels)
            val mainlandXp: Map<String, Long> = json.decodeFromString(player.skillXp)
            val flagsForLevels: PlayerFlags = try { json.decodeFromString(player.flags) } catch (_: Exception) { PlayerFlags() }
            // On isle, all skill-level and XP reads swap to the elder pool so recipes gate
            // on elder levels and the Crafting sheet displays elder progress.
            val levels: Map<String, Int> = if (flagsForLevels.onElderIsle) mainlandLevels.mapValues { flagsForLevels.elderSkillLevels[it.key] ?: 1 } else mainlandLevels
            val xp: Map<String, Long>    = if (flagsForLevels.onElderIsle) mainlandXp.mapValues { flagsForLevels.elderSkillXp[it.key] ?: 0L }    else mainlandXp
            val inventory: Map<String, Int> = json.decodeFromString(player.inventory)
            val equipped: Map<String, String?> = json.decodeFromString(player.equipped)
            val flags: PlayerFlags = json.decodeFromString(player.flags)
            val effInv = computeEffectiveInventory(inventory)
            val selectedRecipe = extra.selectedRecipe
            // Isle crafting neutralises mainland tool efficiency, XP boosts, blessings, and
            // pet boosts so the sheet's preview XP / duration match what the isle collect
            // pipeline actually pays (issue #1855).
            val selectedEff = if (selectedRecipe != null) {
                if (flags.onElderIsle) 1.0f
                else craftToolEfficiency(selectedRecipe, equipped, levels, flags)
            } else 1.0f
            val perItemMs = if (selectedRecipe != null) {
                if (flags.onElderIsle) {
                    SkillSimulator.elderSessionDurationMs(flags.elderSkillLevels[Skills.AGILITY] ?: 1) / 60
                } else {
                    val agility = levels[Skills.AGILITY] ?: 1
                    (SkillSimulator.sessionDurationMs(agility, boostRepo.sessionFloorReductionMin(flags), townRepo.playerSessionDurationMultiplier(flags)) / 60 / selectedEff).toLong()
                }
            } else 0L
            val xpMult = if (selectedRecipe != null) {
                // Isle payout: elder level scaling times Sapphires, no mainland boosts.
                if (flags.onElderIsle) isleXpMult(flags.elderSkillLevels[selectedRecipe.skillName] ?: 1, flags.embeddedSigils)
                else {
                    // xpBoostFactor covers the post-prestige 2x as well as the purchased one, as collection does (issue #2205).
                    val boostMult = boostRepo.xpBoostFactor(selectedRecipe.skillName, flags).toDouble() *
                                    (if (flags.ironman) 1.0f else ChurchRepository.xpMultiplier(flags, blessingPrayerCapeMult(player, flags, gameData), gameData.blessings))
                    val petPct = petBoostFor(player.pets, selectedRecipe.skillName, flags.ironman)
                    val prestigeMult = 1.0 + boostRepo.prestigeXpPct(selectedRecipe.skillName, flags) / 100.0
                    selectedEff * boostMult * prestigeMult * (1.0 + petPct / 100.0)
                }
            } else 1.0
            extra.copy(
                smithingLevel      = levels[Skills.SMITHING]      ?: 1,
                cookingLevel       = levels[Skills.COOKING]       ?: 1,
                fletchingLevel     = levels[Skills.FLETCHING]     ?: 1,
                craftingLevel      = levels[Skills.CRAFTING]      ?: 1,
                herbloreLevel      = levels[Skills.HERBLORE]      ?: 1,
                constructionLevel  = levels[Skills.CONSTRUCTION]  ?: 1,
                skillLevels        = levels,
                skillXp            = xp,
                inventory          = inventory,
                effectiveInventory = effInv,
                isLoading          = false,
                questFills         = computeQuestFills(extra.selectedRecipe, questProgress, flags),
                recipeQuests       = computeRecipeQuests(allRecipes, questProgress, flags, effInv),
                craftPerItemMs     = perItemMs,
                isQueueFull        = flags.sessionQueue.size >= playerRepo.maxQueueSize(flags),
                craftXpMult        = xpMult,
                hiddenRecipeKeys   = boostRepo.gatedRecipeKeys - boostRepo.unlockedRecipeKeys(flags),
                onElderIsle        = flags.onElderIsle,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CraftingUiState())

    // ------------------------------------------------------------------
    // Recipe lists (normalised)
    // ------------------------------------------------------------------

    val smithingRecipes: List<CraftableRecipe> by lazy {
        gameData.smithingRecipes.map { (key, r) ->
            val equip = gameData.equipment[key]
            val category = when (r.type) {
                "bar"       -> "Bar"
                "component" -> "Component"
                "tool"      -> "Tool"
                "equipment" -> when (equip?.slot) {
                    EquipSlot.WEAPON -> "Weapon"
                    in ARMOUR_SLOTS  -> "Armour"
                    else             -> "Equipment"
                }
                else -> ""
            }
            CraftableRecipe(
                key                 = key,
                displayName         = r.displayName,
                levelRequired       = r.levelRequired,
                materials           = r.materials,
                outputKey           = key,
                outputQty           = r.outputQuantity,
                xpPerItem           = r.xpPerItem,
                skillName           = Skills.SMITHING,
                outputAttackBonus   = equip?.attackBonus    ?: 0,
                outputStrengthBonus = equip?.strengthBonus  ?: 0,
                outputDefenseBonus  = equip?.defenseBonus   ?: 0,
                outputRequirements  = equip?.requirements   ?: emptyMap(),
                outputCombatStyle   = equip?.combatStyle,
                category            = category,
                tier                = tierFromKey(key),
            )
        }.sortedBy { it.levelRequired }
    }

    val cookingRecipes: List<CraftableRecipe> by lazy {
        gameData.cookingRecipes.map { (key, r) ->
            CraftableRecipe(
                key                = key,
                displayName        = r.displayName,
                levelRequired      = r.levelRequired,
                materials          = mapOf(r.rawItem to 1),
                outputKey          = r.cookedItem,
                outputQty          = 1,
                xpPerItem          = r.xpPerItem,
                skillName          = Skills.COOKING,
                outputHealingValue = r.healingValue,
                // Pet treats heal nothing; they feed Pet Arena pets instead.
                category           = if (r.healingValue > 0) "Food" else "Pet Treat",
            )
        }.sortedBy { it.levelRequired }
    }

    val fletchingRecipes: List<CraftableRecipe> by lazy {
        gameData.fletchingRecipes.map { (_, r) ->
            val isPlank = r.itemName == "plank" || r.itemName.endsWith("_plank")
            val isStaff = r.itemName.startsWith("staff_of_")
            // Base items with no material prefix would leak product words into the tier chips
            val untiered = isStaff || r.itemName == "arrow_shaft"
            val category = when {
                isPlank                                               -> "Plank"
                isStaff                                               -> "Staff"
                r.type == "ammunition" || r.itemName == "arrow_shaft" -> "Arrow"
                r.type == "weapon"                                    -> "Bow"
                r.type == "component"                                 -> "Component"
                else                                                  -> ""
            }
            CraftableRecipe(
                key                 = r.itemName,
                displayName         = r.displayName,
                levelRequired       = r.levelRequired,
                materials           = r.materials,
                outputKey           = r.itemName,
                outputQty           = r.outputQuantity,
                xpPerItem           = r.xpPerItem,
                skillName           = Skills.FLETCHING,
                outputDamage        = r.damage        ?: 0,
                outputAttackBonus   = r.attackBonus   ?: 0,
                outputStrengthBonus = r.strengthBonus ?: 0,
                outputCombatStyle   = gameData.equipment[r.itemName]?.combatStyle,
                category            = category,
                tier                = when {
                    untiered                                        -> ""
                    r.itemName == "plank" || r.itemName == "shortbow" -> "Logs"
                    else                                            -> tierFromKey(r.itemName)
                },
            )
        }.sortedBy { it.levelRequired }
    }

    val jewelleryRecipes: List<CraftableRecipe> by lazy {
        gameData.craftingRecipes.map { (key, r) ->
            val equip = gameData.equipment[key]
            CraftableRecipe(
                key                 = key,
                displayName         = r.displayName,
                levelRequired       = r.levelRequired,
                materials           = r.materials,
                outputKey           = key,
                outputQty           = r.outputQuantity,
                xpPerItem           = r.xpPerItem,
                skillName           = Skills.CRAFTING,
                outputAttackBonus   = equip?.attackBonus    ?: 0,
                outputStrengthBonus = equip?.strengthBonus  ?: 0,
                outputDefenseBonus  = equip?.defenseBonus   ?: 0,
                outputRequirements  = equip?.requirements   ?: emptyMap(),
                outputRangedAttackBonus   = equip?.rangedAttackBonus   ?: 0,
                outputRangedStrengthBonus = equip?.rangedStrengthBonus ?: 0,
                outputMagicAttackBonus    = equip?.magicAttackBonus    ?: 0,
                outputMagicDamageBonus    = equip?.magicDamageBonus    ?: 0,
                outputCombatStyle   = equip?.combatStyle,
                category            = craftingCategory(r.type),
                // Tanning and spinning have no material tier to filter by.
                tier                = if (r.type == "material") "" else tierFromKey(key),
            )
        }.sortedBy { it.levelRequired }
    }

    val herbloreRecipes: List<CraftableRecipe> by lazy {
        gameData.herbloreRecipes.map { (key, r) ->
            CraftableRecipe(
                key           = key,
                displayName   = r.displayName,
                levelRequired = r.levelRequired,
                materials     = r.materials,
                outputKey     = key,
                outputQty     = r.outputQuantity,
                xpPerItem     = r.xpPerItem,
                skillName     = Skills.HERBLORE,
                category      = herbloreCategory(key),
                effects       = r.effects,
            )
        }.sortedBy { it.levelRequired }
    }

    val constructionRecipes: List<CraftableRecipe> by lazy {
        gameData.constructionRecipes.map { (key, r) ->
            CraftableRecipe(
                key           = key,
                displayName   = r.displayName,
                levelRequired = r.levelRequired,
                materials     = r.materials,
                outputKey     = key,
                outputQty     = r.outputQuantity,
                xpPerItem     = r.xpPerItem,
                skillName     = Skills.CONSTRUCTION,
                category      = "Furniture",
                tier          = constructionTierFromMaterials(r.materials),
            )
        }.sortedBy { it.levelRequired }
    }

    val enchantingRecipes: List<CraftableRecipe> by lazy {
        gameData.enchantingRecipes.map { (key, r) ->
            CraftableRecipe(
                key           = key,
                displayName   = r.displayName,
                levelRequired = r.levelRequired,
                materials     = r.materials,
                outputKey     = key,
                outputQty     = r.outputQuantity,
                xpPerItem     = r.xpPerItem,
                skillName     = Skills.ENCHANTING,
                category      = "Scroll",
            )
        }.sortedBy { it.levelRequired }
    }

    // ------------------------------------------------------------------
    // Craft sheet
    // ------------------------------------------------------------------

    fun openRecipe(recipe: CraftableRecipe) =
        _extra.update { it.copy(selectedRecipe = recipe) }

    fun dismissRecipe() = _extra.update { it.copy(selectedRecipe = null, herbloreAshKey = null) }

    fun setHerbloreAsh(key: String?) = _extra.update { it.copy(herbloreAshKey = key) }

    private fun craftToolEfficiency(
        recipe: CraftableRecipe,
        equipped: Map<String, String?>,
        skillLevels: Map<String, Int>,
        flags: PlayerFlags,
    ): Float =
        gameData.craftDurationEfficiency(recipe.skillName, recipe.key, equipped, skillLevels, flags.heirloomXp)

    private fun petBoostFor(petsJson: String, skillKey: String, ironman: Boolean = false): Int {
        val pets = try {
            json.decodeFromString<List<OwnedPet>>(petsJson)
        } catch (_: Exception) {
            return 0
        }
        return PetBattle.boostingPets(pets, ironman).sumOf { pet ->
            val pd = gameData.pets[pet.id]
            if (pd != null && (pd.boostedSkill == skillKey || pd.boostedSkill == "all")) PetBattle.boostPercent(pd.boostPercent, pet.xp) else 0
        }
    }

    /**
     * Quick-queues the recipe producing [targetKey] toward a guild daily.
     * Returns false when no known recipe outputs the target; shows the usual
     * snackbar when the level or materials fall short.
     */
    fun queueCraftForDaily(targetKey: String, remaining: Int): Boolean {
        val recipe = allRecipes.firstOrNull { it.outputKey == targetKey } ?: return false
        val state  = uiState.value
        val max    = state.maxCraftable(recipe)
        if ((state.skillLevels[recipe.skillName] ?: 1) < recipe.levelRequired) {
            _extra.update { it.copy(snackbarMessage = context.withAppLocale().getString(
                R.string.format_level_requirement, recipe.levelRequired, GameStrings.skillName(context, recipe.skillName))) }
            return true
        }
        if (max <= 0) {
            _extra.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.skill_not_enough_materials)) }
            return true
        }
        craft(recipe, ceilDiv(remaining, recipe.outputQty).coerceIn(1, max))
        return true
    }

    /** Starts or enqueues [qty] crafts of [recipe]. */
    fun craft(recipe: CraftableRecipe, qty: Int, ashKey: String? = null) {
        val state = uiState.value
        if (recipe.key in state.hiddenRecipeKeys) return

        viewModelScope.launch {
            val player = playerRepo.getOrCreatePlayer()
            val flags: PlayerFlags = json.decodeFromString(player.flags)
            val saveChance = townRepo.secondaryMaterialSaveChance(flags)
            // Enchanting Thrift keeps a share of each input, taken off what the session consumes.
            val thrift = if (recipe.skillName == Skills.ENCHANTING) boostRepo.inputSaveFraction(Skills.ENCHANTING, flags) else 0.0
            val matsToConsume = applyMaterialPreservation(recipe.materials, qty, saveChance)
                .mapValues { (_, n) -> n - (n * thrift).toInt() }.filterValues { it > 0 }
            val ashQtyToConsume = if (ashKey != null) applyQtyPreservation(qty, saveChance) else 0

            // Enqueue if a session is already running
            if (sessionRepo.getActiveSession() != null) {
                val isElder = flags.onElderIsle
                val toolEff = if (isElder) 1.0f else craftToolEfficiency(recipe, json.decodeFromString(player.equipped), state.skillLevels, flags)
                val perItemMs = if (isElder) {
                    SkillSimulator.elderSessionDurationMs(flags.elderSkillLevels[Skills.AGILITY] ?: 1) / 60
                } else {
                    val agility = state.skillLevels[Skills.AGILITY] ?: 1
                    (SkillSimulator.sessionDurationMs(agility, boostRepo.sessionFloorReductionMin(flags), townRepo.playerSessionDurationMultiplier(flags)) / 60 / toolEff).toLong()
                }
                val totalOutput = qty * recipe.outputQty
                val xpQueueMult = if (isElder) 1.0 else (if (flags.ironman) 1.0 else (if (flags.xpBoostExpiresAt > System.currentTimeMillis()) 2.0 else 1.0) * ChurchRepository.xpMultiplier(flags, blessingPrayerCapeMult(player, flags, gameData), gameData.blessings))
                val queuePetPct = if (isElder) 0 else petBoostFor(player.pets, recipe.skillName, flags.ironman)
                val isleMult = if (isElder) isleXpMult(flags.elderSkillLevels[recipe.skillName] ?: 1, flags.embeddedSigils) else 1.0
                val action = QueuedAction(
                    skillName           = recipe.skillName,
                    activityKey         = recipe.key,
                    skillDisplayName    = recipe.skillName.replaceFirstChar { it.uppercase() },
                    qty                 = qty,
                    outputQty           = if (totalOutput != qty) totalOutput else 0,
                    estimatedXpGain     = (qty * recipe.xpPerItem * xpQueueMult * toolEff * (1.0 + queuePetPct / 100.0) * isleMult).toLong(),
                    estimatedDurationMs = qty.toLong() * perItemMs,
                    xpBoostMultAtQueue  = xpQueueMult,
                    catalystKey         = ashKey,
                    catalystQty         = ashQtyToConsume,
                    consumedMaterials   = matsToConsume,
                    isElderSession      = isElder,
                )
                val enqueued = playerRepo.enqueueAction(action)
                if (enqueued) {
                    playerRepo.consumeItems(matsToConsume)
                    if (ashKey != null && ashQtyToConsume > 0) playerRepo.consumeItems(mapOf(ashKey to ashQtyToConsume))
                }
                _extra.update {
                    it.copy(
                        snackbarMessage = if (enqueued) context.withAppLocale().getString(R.string.snackbar_added_to_queue, recipe.displayName) else context.withAppLocale().getString(R.string.snackbar_queue_full),
                        selectedRecipe  = null,
                    )
                }
                return@launch
            }

            // Build a single aggregate frame regardless of qty to stay within
            // Android's 2 MB CursorWindow per-row limit.
            val freshInv: Map<String, Int> = json.decodeFromString(player.inventory)
            if (!recipe.materials.all { (item, needed) -> (freshInv[item] ?: 0) >= needed * qty }) {
                _extra.update { it.copy(snackbarMessage = context.withAppLocale().getString(R.string.skill_not_enough_materials)) }
                return@launch
            }
            val mainlandXpMap: Map<String, Long> = json.decodeFromString(player.skillXp)
            val equipped: Map<String, String?> = json.decodeFromString(player.equipped)
            val isElder = flags.onElderIsle
            // On isle: start-XP frames must anchor to the elder pool so the projected
            // level in the session banner reflects the pool the XP will actually land in.
            val startXp     = if (isElder) flags.elderSkillXp[recipe.skillName] ?: 0L
                              else mainlandXpMap[recipe.skillName] ?: 0L
            val levelBefore = XpTable.levelForXp(startXp)
            val efficiency = if (isElder) 1.0f else craftToolEfficiency(recipe, equipped, state.skillLevels, flags)
            val petPct = if (isElder) 0 else petBoostFor(player.pets, recipe.skillName, flags.ironman)
            val totalXpGain = (qty * recipe.xpPerItem * efficiency * (1.0 + petPct / 100.0)).toInt()
            val xpAfter     = startXp + totalXpGain
            val levelAfter  = XpTable.levelForXp(xpAfter)
            val outputKey = if (ashKey != null && recipe.skillName == Skills.HERBLORE)
                "enhanced_${recipe.outputKey}" else recipe.outputKey
            // Cooking's pet (baby_kraken) is raid-only; every other craft skill rolls its
            // pet 60 times per session at 1/1000, matching queued crafts.
            val petDropKey = if (recipe.skillName == Skills.COOKING) null
                else gameData.pets.values.firstOrNull { it.boostedSkill == recipe.skillName }?.id
            val petDropped = petDropKey != null &&
                (0 until 60).any { Random.nextDouble() < 1.0 / 1000.0 }
            val craftedItems = mutableMapOf(outputKey to recipe.outputQty * qty)
            if (petDropped) craftedItems[petDropKey!!] = 1
            val frames = listOf(
                SessionFrame(
                    minute      = 1,
                    xpGain      = totalXpGain,
                    xpBefore    = startXp,
                    xpAfter     = xpAfter,
                    levelBefore = levelBefore,
                    levelAfter  = levelAfter,
                    items       = craftedItems,
                    leveledUp   = levelAfter > levelBefore,
                    kills       = qty,
                )
            )

            val levels: Map<String, Int> = json.decodeFromString(player.skillLevels)
            // 1 item per minute, reduced by agility (same formula as gathering skills) and
            // by tool efficiency. On isle the ceiling drops to elder Agility only and tool
            // efficiency neutralises to 1.0 (mainland tools don't reach the isle).
            val perItemMs = if (isElder) {
                SkillSimulator.elderSessionDurationMs(flags.elderSkillLevels[Skills.AGILITY] ?: 1) / 60
            } else {
                val agilityLevel = levels[Skills.AGILITY] ?: 1
                (SkillSimulator.sessionDurationMs(agilityLevel, boostRepo.sessionFloorReductionMin(flags), townRepo.playerSessionDurationMultiplier(flags)) / 60 / efficiency).toLong()
            }

            val framesJson = json.encodeToString(
                json.serializersModule.serializer<List<SessionFrame>>(),
                frames,
            )
            playerRepo.consumeItems(matsToConsume)
            if (ashKey != null && ashQtyToConsume > 0) playerRepo.consumeItems(mapOf(ashKey to ashQtyToConsume))
            sessionRepo.startSession(
                skillName         = recipe.skillName,
                activityKey       = recipe.key,
                frames            = framesJson,
                durationMs        = qty * perItemMs,
                skillDisplayName  = recipe.skillName,
                catalystKey       = ashKey,
                catalystQty       = ashQtyToConsume,
                isElderSession    = isElder,
                consumedMaterials = json.encodeToString(json.serializersModule.serializer<Map<String, Int>>(), matsToConsume),
            )
            _extra.update { it.copy(selectedRecipe = null, herbloreAshKey = null) }
        }
    }

    fun snackbarConsumed() = _extra.update { it.copy(snackbarMessage = null) }

    private val craftingSkills = setOf(Skills.SMITHING, Skills.COOKING, Skills.FLETCHING, Skills.CRAFTING, Skills.HERBLORE, Skills.CONSTRUCTION, Skills.ENCHANTING)

    private fun computeEffectiveInventory(inventory: Map<String, Int>): Map<String, Int> {
        // Materials are now consumed from inventory at session start/queue time,
        // so the actual inventory is already the ground truth.
        return inventory
    }

    private fun computeQuestFills(
        recipe: CraftableRecipe?,
        questProgress: List<QuestProgress>,
        flags: PlayerFlags,
    ): List<QuestFillSuggestion> {
        if (recipe == null) return emptyList()
        val fills = mutableListOf<QuestFillSuggestion>()
        val progressById = questProgress.associateBy { it.questId }

        // Regular quests
        for ((id, quest) in gameData.quests) {
            if (quest.type != "craft" && quest.type != "craft_any") continue
            val prog = progressById[id]
            if (prog?.completed == true) continue
            val progress = prog?.progress ?: 0
            val matches = when (quest.type) {
                "craft"     -> quest.target == recipe.outputKey
                "craft_any" -> quest.skill == recipe.skillName && craftAnyTargetMatches(quest.target, recipe)
                else        -> false
            }
            if (matches) {
                val remaining = quest.amount - progress
                val prereqDone = quest.requiresPrevious == null ||
                        progressById[quest.requiresPrevious]?.completed == true
                if (remaining > 0 && prereqDone)
                    fills += QuestFillSuggestion(GameStrings.questName(context, id, quest.name), ceilDiv(remaining, recipe.outputQty))
            }
        }

        // Guild progression quests (guild_quests.json, tracked in same quest_progress table)
        val completedIds = progressById.entries.filter { it.value.completed }.map { it.key }.toSet()
        for ((id, quest) in gameData.guildQuests) {
            if (quest.type != "craft" && quest.type != "craft_any") continue
            val prog = progressById[id]
            if (prog?.completed == true) continue
            // Skip if the player's current guild level is below the quest's requirement
            if (guildRepo.guildLevel(quest.guild, flags.guildDailyTierCounts, completedIds) < quest.guildLevelRequired) continue
            val progress = prog?.progress ?: 0
            val matches = when (quest.type) {
                "craft"     -> quest.target == recipe.outputKey
                "craft_any" -> quest.guild  == recipe.skillName
                else        -> false
            }
            if (matches) {
                val effectiveAmount = guildRepo.effectiveQuestAmountFromFlags(quest, flags)
                val remaining = effectiveAmount - progress
                if (remaining > 0)
                    fills += QuestFillSuggestion(GameStrings.questName(context, id, quest.name), ceilDiv(remaining, recipe.outputQty))
            }
        }

        // Daily quests
        for (daily in dailyQuestRepo.getActiveDailyQuests(flags)) {
            if (daily.claimed) continue
            val remaining = daily.template.amount - daily.progress
            if (remaining <= 0) continue
            val matches = when (daily.template.type) {
                "craft"     -> daily.template.target == recipe.outputKey
                "craft_any" -> daily.template.skill  == recipe.skillName
                else        -> false
            }
            if (matches)
                fills += QuestFillSuggestion(context.withAppLocale().getString(R.string.quest_fill_daily), ceilDiv(remaining, recipe.outputQty))
        }

        // Weekly quests
        for (weekly in weeklyQuestRepo.getActiveWeeklyQuests(flags)) {
            if (weekly.claimed) continue
            val remaining = weekly.template.amount - weekly.progress
            if (remaining <= 0) continue
            val matches = when (weekly.template.type) {
                "craft"     -> weekly.template.target == recipe.outputKey
                "craft_any" -> weekly.template.skill  == recipe.skillName
                else        -> false
            }
            if (matches)
                fills += QuestFillSuggestion(context.withAppLocale().getString(R.string.quest_fill_weekly), ceilDiv(remaining, recipe.outputQty))
        }

        // Guild daily quests
        val guildPool = gameData.guildDailyPool.associateBy { it.id }
        val activeGuildIds = flags.guildDailyIds.filter { it !in flags.guildDailyClaimed }
        for (id in activeGuildIds) {
            val template = guildPool[id] ?: continue
            val progress = flags.guildDailyProgress[id] ?: 0
            val remaining = template.amount - progress
            if (remaining <= 0) continue
            val matches = when (template.type) {
                "craft"     -> template.target == recipe.outputKey
                "craft_any" -> template.guild  == recipe.skillName
                else        -> false
            }
            if (matches)
                fills += QuestFillSuggestion(context.withAppLocale().getString(R.string.quest_fill_guild), ceilDiv(remaining, recipe.outputQty))
        }

        // Seasonal Event Bounty Board
        seasonalEventRepo.activeEvent()?.let { event ->
            for (bounty in seasonalEventRepo.getActiveBounties(flags)) {
                val task = bounty.task
                if (task.type != "craft" || task.target != recipe.outputKey) continue
                val remaining = task.amount - bounty.progress
                if (remaining > 0)
                    fills += QuestFillSuggestion(GameStrings.seasonalEventName(context, event.id, event.displayName), ceilDiv(remaining, recipe.outputQty))
            }
        }

        return fills.sortedBy { it.qty }
    }

    private val allRecipes: List<CraftableRecipe> by lazy {
        smithingRecipes + cookingRecipes + fletchingRecipes + herbloreRecipes + constructionRecipes + jewelleryRecipes + enchantingRecipes
    }

    private fun computeRecipeQuests(
        allRecipes: List<CraftableRecipe>,
        questProgress: List<QuestProgress>,
        flags: PlayerFlags,
        effectiveInventory: Map<String, Int>,
    ): Map<String, List<QuestIndicator>> {
        val result = mutableMapOf<String, MutableList<QuestIndicator>>()
        val progressById = questProgress.associateBy { it.questId }

        val activeDailies = dailyQuestRepo.getActiveDailyQuests(flags).filter { !it.claimed }
        val activeWeeklies = weeklyQuestRepo.getActiveWeeklyQuests(flags).filter { !it.claimed }
        val guildPool = gameData.guildDailyPool.associateBy { it.id }
        val activeGuildDailyIds = flags.guildDailyIds.filter { it !in flags.guildDailyClaimed }
        val completedIds = progressById.entries.filter { it.value.completed }.map { it.key }.toSet()

        // 6. Seasonal Event Bounties (pre-computed before loop for performance)
        val seasonalEmoji = seasonalEventRepo.activeEvent()?.iconEmoji ?: QuestCategory.SEASONAL.emoji
        val activeSeasonalBounties = seasonalEventRepo.getActiveBounties(flags)
            .filter { it.task.type == "craft" && it.progress < it.task.amount }
            .map { it.task to (it.task.amount - it.progress) }

        for (recipe in allRecipes) {
            val key = recipe.outputKey
            val skill = recipe.skillName

            val max = if (recipe.materials.isEmpty()) 0
                      else recipe.materials.minOf { (item, needed) ->
                          (effectiveInventory[item] ?: 0) / needed
                      }

            val indicators = mutableListOf<QuestIndicator>()

            // 1. Regular Quests
            for ((id, quest) in gameData.quests) {
                if (quest.type != "craft" && quest.type != "craft_any") continue
                val prog = progressById[id]
                if (prog?.completed == true) continue
                val progress = prog?.progress ?: 0
                val remaining = quest.amount - progress
                if (remaining <= 0) continue

                val matches = when (quest.type) {
                    "craft"     -> quest.target == key
                    "craft_any" -> quest.skill == skill && craftAnyTargetMatches(quest.target, recipe)
                    else        -> false
                }
                if (matches) {
                    val prereqDone = quest.requiresPrevious == null ||
                            progressById[quest.requiresPrevious]?.completed == true
                    if (prereqDone) {
                        val neededCrafts = ceilDiv(remaining, recipe.outputQty)
                        indicators.add(QuestIndicator(QuestCategory.MAIN, max >= neededCrafts))
                    }
                }
            }

            // 2. Guild Progression Quests
            for ((id, quest) in gameData.guildQuests) {
                if (quest.type != "craft" && quest.type != "craft_any") continue
                val prog = progressById[id]
                if (prog?.completed == true) continue
                if (guildRepo.guildLevel(quest.guild, flags.guildDailyTierCounts, completedIds) < quest.guildLevelRequired) continue
                val progress = prog?.progress ?: 0
                val effectiveAmount = guildRepo.effectiveQuestAmountFromFlags(quest, flags)
                val remaining = effectiveAmount - progress
                if (remaining <= 0) continue

                val matches = when (quest.type) {
                    "craft"     -> quest.target == key
                    "craft_any" -> quest.guild  == skill
                    else        -> false
                }
                if (matches) {
                    val neededCrafts = ceilDiv(remaining, recipe.outputQty)
                    indicators.add(QuestIndicator(QuestCategory.GUILD, max >= neededCrafts))
                }
            }

            // 3. Daily Quests
            for (daily in activeDailies) {
                val remaining = daily.template.amount - daily.progress
                if (remaining <= 0) continue
                val matches = when (daily.template.type) {
                    "craft"     -> daily.template.target == key
                    "craft_any" -> daily.template.skill  == skill
                    else        -> false
                }
                if (matches) {
                    val neededCrafts = ceilDiv(remaining, recipe.outputQty)
                    indicators.add(QuestIndicator(QuestCategory.DAILY, max >= neededCrafts))
                }
            }

            // 4. Weekly Quests
            for (weekly in activeWeeklies) {
                val remaining = weekly.template.amount - weekly.progress
                if (remaining <= 0) continue
                val matches = when (weekly.template.type) {
                    "craft"     -> weekly.template.target == key
                    "craft_any" -> weekly.template.skill  == skill
                    else        -> false
                }
                if (matches) {
                    val neededCrafts = ceilDiv(remaining, recipe.outputQty)
                    indicators.add(QuestIndicator(QuestCategory.WEEKLY, max >= neededCrafts))
                }
            }

            // 5. Guild Daily Quests
            for (id in activeGuildDailyIds) {
                val template = guildPool[id] ?: continue
                val progress = flags.guildDailyProgress[id] ?: 0
                val remaining = template.amount - progress
                if (remaining <= 0) continue
                val matches = when (template.type) {
                    "craft"     -> template.target == key
                    "craft_any" -> template.guild  == skill
                    else        -> false
                }
                if (matches) {
                    val neededCrafts = ceilDiv(remaining, recipe.outputQty)
                    indicators.add(QuestIndicator(QuestCategory.GUILD_DAILY, max >= neededCrafts))
                }
            }

            // 6. Seasonal Event Bounties
            for ((task, remaining) in activeSeasonalBounties) {
                if (task.target == key) {
                    val neededCrafts = ceilDiv(remaining, recipe.outputQty)
                    indicators.add(QuestIndicator(QuestCategory.SEASONAL, max >= neededCrafts, task.id, seasonalEmoji))
                }
            }

            if (indicators.isNotEmpty()) {
                result[key] = indicators
            }
        }
        return result
    }

    private fun craftAnyTargetMatches(target: String, recipe: CraftableRecipe): Boolean = when (target) {
        "any_fish" -> recipe.materials.keys.any { it in gameData.fish.keys }
        else       -> true
    }

    private fun ceilDiv(a: Int, b: Int) = if (b <= 0) a else (a + b - 1) / b

    private fun applyMaterialPreservation(materials: Map<String, Int>, qty: Int, saveChance: Float): Map<String, Int> {
        val totalMats = materials.mapValues { it.value * qty }
        if (saveChance <= 0f || totalMats.size <= 1) return totalMats
        val entries = totalMats.entries.toList()
        val result = mutableMapOf<String, Int>()
        result[entries[0].key] = entries[0].value
        for (i in 1 until entries.size) {
            val (item, totalQty) = entries[i]
            var toConsume = 0
            for (u in 0 until totalQty) {
                if (Random.nextFloat() >= saveChance) toConsume++
            }
            if (toConsume > 0) result[item] = toConsume
        }
        return result
    }

    private fun applyQtyPreservation(totalQty: Int, saveChance: Float): Int {
        if (saveChance <= 0f) return totalQty
        var toConsume = 0
        for (u in 0 until totalQty) {
            if (Random.nextFloat() >= saveChance) toConsume++
        }
        return toConsume
    }
}
