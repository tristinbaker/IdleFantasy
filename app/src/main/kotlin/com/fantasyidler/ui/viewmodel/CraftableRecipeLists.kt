package com.fantasyidler.ui.viewmodel

import com.fantasyidler.data.model.EquipSlot
import com.fantasyidler.data.model.Skills
import com.fantasyidler.repository.GameDataRepository

/*
 * Recipe lists as the crafting sheets show them, with filter categories and tiers. Shared by
 * the player's sheets (CraftingViewModel) and the inn workers' (WorkerSkillsViewModel), so
 * the two can't drift apart again (issue #2208).
 */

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

internal fun buildSmithingRecipes(gameData: GameDataRepository): List<CraftableRecipe> =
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

internal fun buildCookingRecipes(gameData: GameDataRepository): List<CraftableRecipe> =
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

internal fun buildFletchingRecipes(gameData: GameDataRepository): List<CraftableRecipe> =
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

internal fun buildCraftingRecipes(gameData: GameDataRepository): List<CraftableRecipe> =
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

internal fun buildHerbloreRecipes(gameData: GameDataRepository): List<CraftableRecipe> =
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

internal fun buildConstructionRecipes(gameData: GameDataRepository): List<CraftableRecipe> =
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

