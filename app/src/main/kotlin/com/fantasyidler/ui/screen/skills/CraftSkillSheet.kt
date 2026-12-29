package com.fantasyidler.ui.screen.skills


import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import com.fantasyidler.ui.components.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.fantasyidler.R
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.fantasyidler.ui.theme.LocalTabSwipeEnabled
import androidx.compose.foundation.lazy.itemsIndexed
import com.fantasyidler.ui.components.rowPosition
import com.fantasyidler.data.model.Skills
import com.fantasyidler.ui.screen.QtyQuickButtons
import com.fantasyidler.ui.viewmodel.CraftableRecipe
import com.fantasyidler.ui.viewmodel.CraftingUiState
import com.fantasyidler.ui.viewmodel.CraftingViewModel
import com.fantasyidler.ui.viewmodel.QuestFillSuggestion
import com.fantasyidler.util.GameStrings
import com.fantasyidler.util.formatDurationMs
import kotlin.collections.forEach


/** [skillName]'s recipes as its sheet lists them: hidden ones dropped, and only this side of the sea's. */
internal fun craftRecipesFor(
    skillName: String,
    craftingViewModel: CraftingViewModel,
    craftState: CraftingUiState,
): List<CraftableRecipe> {
    return when (skillName) {
        Skills.SMITHING      -> craftingViewModel.smithingRecipes
        Skills.COOKING       -> craftingViewModel.cookingRecipes
        Skills.FLETCHING     -> craftingViewModel.fletchingRecipes
        Skills.HERBLORE      -> craftingViewModel.herbloreRecipes
        Skills.CONSTRUCTION  -> craftingViewModel.constructionRecipes
        Skills.ENCHANTING    -> craftingViewModel.enchantingRecipes
        else                 -> craftingViewModel.jewelleryRecipes
    }
    .filter { it.key !in craftState.hiddenRecipeKeys }
    // Isle recipes on isle, mainland recipes on mainland — never mixed.
    .let { list ->
        val elderAllowlist = when (skillName) {
            Skills.SMITHING     -> com.fantasyidler.data.model.ElderContent.SMITHING_RECIPES
            Skills.COOKING      -> com.fantasyidler.data.model.ElderContent.COOKING_RECIPES
            Skills.FLETCHING    -> com.fantasyidler.data.model.ElderContent.FLETCHING_RECIPES
            Skills.HERBLORE     -> com.fantasyidler.data.model.ElderContent.HERBLORE_RECIPES
            Skills.CRAFTING     -> com.fantasyidler.data.model.ElderContent.CRAFTING_RECIPES
            else                -> emptySet()
        }
        if (craftState.onElderIsle) list.filter { it.key in elderAllowlist }
        else                        list.filter { it.key !in elderAllowlist }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CraftSkillSheet(
    guildDailyButton: (@Composable () -> Unit)? = null,
    /** Host-owned back interceptor: set while the quantity page is open so the system back button steps back to the recipe list (issue #1330). */
    backStep: MutableState<(() -> Unit)?>? = null,
    skillName: String,
    craftState: CraftingUiState,
    craftingViewModel: CraftingViewModel,
    hasActiveSession: Boolean,
    sessionDurationMs: Long,
    context: Context,
    onDismiss: () -> Unit,
    /** Blueprint editor: tapping a recipe picks it (no materials needed) instead of opening the craft page. */
    onPick: ((CraftableRecipe) -> Unit)? = null,
) {
    val allRecipes: List<CraftableRecipe> = craftRecipesFor(skillName, craftingViewModel, craftState)

    var onlyCraftable    by remember { mutableStateOf(false) }
    var onlyQuests       by remember { mutableStateOf(false) }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var selectedTier     by remember { mutableStateOf<String?>(null) }

    val categories = remember(allRecipes) {
        allRecipes.map { it.category }.filter { it.isNotEmpty() }.distinct().sorted()
    }
    val categoryFiltered = if (selectedCategory == null) allRecipes
                           else allRecipes.filter { it.category == selectedCategory }
    val tiers = remember(categoryFiltered) {
        categoryFiltered.map { it.tier }.filter { it.isNotEmpty() }.distinct()
            .sortedBy { tier -> categoryFiltered.filter { it.tier == tier }.minOf { it.levelRequired } }
    }
    val recipes = categoryFiltered
        .filter { selectedTier == null || it.tier == selectedTier }
        .let { list ->
            if (onlyCraftable) list.filter { craftState.meetsLevel(it) && craftState.maxCraftable(it) > 0 }
            else list
        }
        .let { list ->
            if (onlyQuests) list.filter { !craftState.recipeQuests[it.outputKey].isNullOrEmpty() }
            else list
        }
    val hasQuestRecipes = allRecipes.any { !craftState.recipeQuests[it.outputKey].isNullOrEmpty() }

    fun selectCategory(cat: String?) {
        val newTiers = (if (cat == null) allRecipes else allRecipes.filter { it.category == cat })
            .map { it.tier }.filter { it.isNotEmpty() }.distinct()
        selectedCategory = cat
        // All hides the tier row, so it can't leave a hidden tier filtering the list.
        if (cat == null || (selectedTier != null && selectedTier !in newTiers)) selectedTier = null
    }

    val recipeListState = rememberLazyListState()
    // The header scrolls away with the list; a filter change brings the list back up to the
    // (sticky) filter bar rather than past it to the header.
    LaunchedEffect(selectedCategory, selectedTier, onlyCraftable, onlyQuests) {
        if (recipeListState.firstVisibleItemIndex >= 1) recipeListState.scrollToItem(1)
    }
    val selected = craftState.selectedRecipe.takeIf { onPick == null }

    if (backStep != null) {
        DisposableEffect(selected) {
            backStep.value = if (selected != null) ({ craftingViewModel.dismissRecipe() }) else null
            onDispose { backStep.value = null }
        }
    }
    // Dialog-based sheets (material3 1.3+) deliver back presses to in-content handlers;
    // the host's onDismissRequest interception covers the older popup-based sheet.
    BackHandler(enabled = selected != null) { craftingViewModel.dismissRecipe() }

    if (selected != null) {
        CraftQuantityContent(
            recipe            = selected,
            state             = craftState,
            hasActiveSession  = hasActiveSession,
            sessionDurationMs = sessionDurationMs,
            context           = context,
            onSetAsh          = if (selected.skillName == Skills.HERBLORE) craftingViewModel::setHerbloreAsh else null,
            onCraft           = { qty ->
                craftingViewModel.craft(selected, qty, if (selected.skillName == Skills.HERBLORE) craftState.herbloreAshKey else null)
            },
            onBack            = craftingViewModel::dismissRecipe,
        )
    } else {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Swipes step through categories; a tapped tier (metal) carries over when the new
            // category has it, so one metal can be followed across Tools, Weapons and Armour.
            val swipeEnabled = LocalTabSwipeEnabled.current && categories.size > 1
            val swipeThreshold = with(LocalDensity.current) { 72.dp.toPx() }
            val categoryCycle = listOf<String?>(null) + categories
            fun onSwipe(step: Int) {
                val at = categoryCycle.indexOf(selectedCategory).coerceAtLeast(0)
                selectCategory(categoryCycle[(at + step + categoryCycle.size) % categoryCycle.size])
            }
            LazyColumn(
                state         = recipeListState,
                flingBehavior = rememberTapFriendlyFlingBehavior(),
                modifier      = Modifier
                    .fillMaxWidth()
                    // Swipe left or right anywhere on the list to step through the category chips.
                    .pointerInput(swipeEnabled, categoryCycle, selectedCategory) {
                        if (!swipeEnabled) return@pointerInput
                        var total = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { total = 0f },
                            onDragEnd   = {
                                when {
                                    total <= -swipeThreshold -> onSwipe(1)
                                    total >= swipeThreshold  -> onSwipe(-1)
                                }
                            },
                        ) { change, dx -> change.consume(); total += dx }
                    },
            ) {
                item(key = "header") {
                    Column {
                        SkillSheetHeader(description = GameStrings.skillDesc(context, skillName), skill = skillName)
                        guildDailyButton?.invoke()
                    }
                }
                stickyHeader(key = "filters") {
                    CraftFilterBar(
                        categories       = categories,
                        tiers            = tiers,
                        selectedCategory = selectedCategory,
                        selectedTier     = selectedTier,
                        onlyCraftable    = onlyCraftable,
                        onlyQuests       = onlyQuests,
                        showQuests       = hasQuestRecipes || onlyQuests,
                        onCategory       = ::selectCategory,
                        onTier           = { selectedTier = it },
                        onCraftable      = { onlyCraftable = !onlyCraftable },
                        onQuests         = { onlyQuests = !onlyQuests },
                    )
                }
                itemsIndexed(recipes, key = { _, it -> it.key }) { index, recipe ->
                    CraftRecipeRow(
                        recipe     = recipe,
                        craftState = craftState,
                        context    = context,
                        onTap      = { if (onPick != null) onPick(recipe) else craftingViewModel.openRecipe(recipe) },
                        position   = rowPosition(index, recipes.size),
                        pickMode   = onPick != null,
                    )
                }
                item(key = "bottom_spacer") { Spacer(Modifier.height(8.dp)) }
            }
        }
    }
}

/** Craftable / Quests toggles, category chips, and tier chips once a category is picked. Pinned while the list scrolls. */
@Composable
private fun CraftFilterBar(
    categories: List<String>,
    tiers: List<String>,
    selectedCategory: String?,
    selectedTier: String?,
    onlyCraftable: Boolean,
    onlyQuests: Boolean,
    showQuests: Boolean,
    onCategory: (String?) -> Unit,
    onTier: (String?) -> Unit,
    onCraftable: () -> Unit,
    onQuests: () -> Unit,
) {
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(bottom = 4.dp)
    ) {
        // Keep the selected category chip on screen, e.g. after swiping to one past the edge.
        val categoryScroll = rememberScrollState()
        val chipBounds = remember { mutableStateMapOf<String?, IntRange>() }
        val endPad = with(LocalDensity.current) { 16.dp.roundToPx() }
        LaunchedEffect(selectedCategory) {
            val bounds = chipBounds[selectedCategory] ?: return@LaunchedEffect
            val viewport = categoryScroll.viewportSize
            val right = bounds.last + endPad
            when {
                bounds.first < categoryScroll.value     -> categoryScroll.animateScrollTo(bounds.first)
                right > categoryScroll.value + viewport -> categoryScroll.animateScrollTo(right - viewport)
            }
        }
        val trackChip: (String?) -> Modifier = { key ->
            Modifier.onGloballyPositioned { c ->
                val x = c.positionInParent().x.toInt()
                chipBounds[key] = x..(x + c.size.width)
            }
        }
        // Craftable and Quests stay put; only the category chips scroll, sliding under them.
        Row(
            modifier          = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = if (categories.size > 1) 0.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SkillFilterChip(stringResource(R.string.skill_filter_craftable), onlyCraftable, onCraftable)
            if (showQuests) {
                Spacer(Modifier.width(6.dp))
                SkillFilterChip(stringResource(R.string.nav_quests), onlyQuests, onQuests)
            }
            if (categories.size > 1) {
                Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(20.dp).background(MaterialTheme.colorScheme.outlineVariant))
                Row(
                    modifier              = Modifier
                        .weight(1f)
                        .horizontalScroll(categoryScroll)
                        .padding(end = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment     = Alignment.CenterVertically,
                ) {
                    Box(trackChip(null)) {
                        SkillFilterChip(stringResource(R.string.skills_filter_all), selectedCategory == null) { onCategory(null) }
                    }
                    categories.forEach { cat ->
                        Box(trackChip(cat)) {
                            SkillFilterChip(GameStrings.craftingCategory(context, cat), selectedCategory == cat) {
                                onCategory(if (selectedCategory == cat) null else cat)
                            }
                        }
                    }
                }
            }
        }
        // Tiers only once a category is picked (or when there's no category row), so the bar stays one line.
        if (tiers.size > 1 && (selectedCategory != null || categories.size <= 1)) {
            Row(
                modifier              = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SkillFilterChip(stringResource(R.string.skills_filter_all), selectedTier == null) { onTier(null) }
                tiers.forEach { tier ->
                    SkillFilterChip(GameStrings.craftingTier(context, tier), selectedTier == tier) {
                        onTier(if (selectedTier == tier) null else tier)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CraftRecipeRow(
    recipe: CraftableRecipe,
    craftState: CraftingUiState,
    context: Context,
    onTap: () -> Unit,
    position: com.fantasyidler.ui.components.RowGroupPosition = com.fantasyidler.ui.components.RowGroupPosition.SINGLE,
    pickMode: Boolean = false,
) {
    val meetsLvl = craftState.meetsLevel(recipe)
    val canMake  = craftState.maxCraftable(recipe)
    // A blueprint plans ahead: any recipe can be picked, with or without its materials or level.
    val enabled  = pickMode || (meetsLvl && canMake > 0)
    val dim      = MaterialTheme.colorScheme.onSurfaceVariant

    SkillCard(enabled = enabled, onClick = onTap, position = position) {
        SkillLevelTile(recipe.levelRequired, meetsLvl)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text       = GameStrings.itemName(context, recipe.outputKey),
                    style      = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier   = Modifier.weight(1f, fill = false),
                )
                if (recipe.outputQty > 1) SkillInfoChip("×${recipe.outputQty}", highlight = true)
                val questIndicators = craftState.recipeQuests[recipe.outputKey] ?: emptyList()
                if (questIndicators.isNotEmpty()) {
                    QuestIndicatorIcons(questIndicators)
                }
                QueuedIndicator(recipe.skillName, recipe.key)
            }
            val statParts = buildList {
                recipe.outputCombatStyle?.let { add(GameStrings.skillName(context, it)) }
                if (recipe.outputAttackBonus   > 0) add("+${recipe.outputAttackBonus} ${context.getString(R.string.profile_stat_atk)}")
                if (recipe.outputStrengthBonus > 0) add("+${recipe.outputStrengthBonus} ${context.getString(R.string.profile_stat_str)}")
                if (recipe.outputDefenseBonus  > 0) add("+${recipe.outputDefenseBonus} ${context.getString(R.string.profile_stat_def)}")
                if (recipe.outputRangedAttackBonus   > 0) add("+${recipe.outputRangedAttackBonus} ${context.getString(R.string.armory_stat_ranged_atk)}")
                if (recipe.outputRangedStrengthBonus > 0) add("+${recipe.outputRangedStrengthBonus} ${context.getString(R.string.armory_stat_ranged_str)}")
                if (recipe.outputMagicAttackBonus    > 0) add("+${recipe.outputMagicAttackBonus} ${context.getString(R.string.armory_stat_magic_atk)}")
                if (recipe.outputMagicDamageBonus    > 0) add("+${recipe.outputMagicDamageBonus} ${context.getString(R.string.armory_stat_magic_dmg)}")
                if (recipe.outputHealingValue  > 0) add(context.getString(R.string.combat_heals_hp, recipe.outputHealingValue))
                if (recipe.outputDamage        > 0) add("+${recipe.outputDamage} ${context.getString(R.string.armory_stat_ranged_str)}")
            }
            if (statParts.isNotEmpty()) {
                Text(
                    text  = statParts.joinToString("  ·  "),
                    style = MaterialTheme.typography.bodySmall,
                    color = dim,
                )
            }
            if (recipe.effects.isNotEmpty()) {
                Text(
                    text  = recipe.effects.entries.joinToString("  ·  ") { (stat, bonus) ->
                        "+$bonus ${GameStrings.skillName(context, stat)}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = currentSkillAccent(),
                )
            }
            // Ash-catalyst brews produce enhanced_* variants; count them too, same as
            // quest/guild/event tallies (issue #1201).
            val ownedQty = (craftState.inventory[recipe.outputKey] ?: 0) +
                (craftState.inventory["enhanced_${recipe.outputKey}"] ?: 0)
            MaterialsLine(recipe.materials, craftState.inventory, flagShort = meetsLvl) {
                SkillOwnedPill(ownedQty)
                if (meetsLvl) SkillInfoChip(stringResource(R.string.skill_row_xp_each, recipe.xpPerItem.toInt().toString()))
                if (meetsLvl && canMake > 0) SkillInfoChip(stringResource(R.string.skill_row_can_make, "%,d".format(canMake)), highlight = true)
            }
            // Only an unmet wield/use requirement is worth a line; a met one is noise.
            recipe.outputRequirements.forEach { (skill, lvl) ->
                val have = craftState.skillLevels[skill] ?: 1
                if (have < lvl) {
                    Text(
                        text  = stringResource(R.string.skill_row_needs, lvl, GameStrings.skillName(context, skill)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            when {
                !meetsLvl  -> SkillUnlocksAt(recipe.levelRequired)
                // The card is the tap target; how many can be made sits with the XP chip.
                canMake > 0 -> {}
                else -> Text(
                    text  = context.getString(R.string.crafting_no_mats),
                    style = MaterialTheme.typography.labelMedium,
                    color = dim,
                )
            }
            if (craftState.isQueueFull) {
                Text(
                    text  = stringResource(R.string.snackbar_queue_full),
                    style = MaterialTheme.typography.labelSmall,
                    color = dim,
                )
            }
        }
    }
}

@Composable
internal fun CraftQuantityContent(
    recipe: CraftableRecipe,
    state: CraftingUiState,
    hasActiveSession: Boolean,
    sessionDurationMs: Long,
    context: Context,
    onSetAsh: ((String?) -> Unit)? = null,
    onCraft: (Int) -> Unit,
    onBack: () -> Unit,
) {
    // Quantity is sheet-local state: pushing it through the ViewModel re-ran the
    // full player-state combine (JSON decodes + quest scans) on every keystroke (issue #1310).
    val max     = state.maxCraftable(recipe)
    // Batch recipes (arrows, nails) count items made, so a goal can be typed straight in.
    val perCraft = recipe.outputQty.coerceAtLeast(1)
    val maxItems = max.coerceAtLeast(1) * perCraft
    var quantity by remember(recipe) { mutableIntStateOf(maxItems) }
    val items   = quantity.coerceIn(1, maxItems)
    val qty     = craftsForItems(items, perCraft)
    val totalXp = recipe.xpPerItem * qty * state.craftXpMult
    var textValue by remember(recipe) { mutableStateOf(items.toString()) }
    val isHerblore = recipe.skillName == Skills.HERBLORE
    fun setQuantity(value: Int) {
        quantity  = value.coerceIn(1, maxItems)
        textValue = quantity.toString()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState(), flingBehavior = rememberTapFriendlyFlingBehavior())
            .imePadding()
            .padding(horizontal = 24.dp)
            .padding(bottom = 40.dp),
    ) {
        TextButton(onClick = onBack) { Text(stringResource(R.string.btn_back_arrow)) }
        Text(
            text       = GameStrings.itemName(context, recipe.outputKey),
            style      = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        val ownedQty = state.inventory[recipe.outputKey] ?: 0
        Text(
            text  = stringResource(R.string.crafting_owned_detail, ownedQty),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))


        Text(
            text  = stringResource(R.string.label_ingredients),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        recipe.materials.forEach { (item, perItem) ->
            val needed = perItem * qty
            val have   = state.inventory[item] ?: 0
            Row(
                modifier              = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(GameStrings.itemName(context, item), style = MaterialTheme.typography.bodyMedium)
                Text(
                    text  = context.getString(R.string.crafting_needed_have, needed, have),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (have >= needed) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.error,
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(
            modifier              = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment     = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { setQuantity(items - perCraft) }, enabled = items > 1) {
                Icon(Icons.Filled.Remove, contentDescription = "Decrease")
            }
            OutlinedTextField(
                value         = textValue,
                onValueChange = { new ->
                    val filtered = new.filter { it.isDigit() }
                    textValue = filtered
                    filtered.toIntOrNull()?.let { quantity = it.coerceIn(1, maxItems) }
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction    = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        setQuantity(textValue.toIntOrNull() ?: 1)
                    },
                ),
                textStyle = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Bold,
                    textAlign  = TextAlign.Center,
                ),
                singleLine = true,
                modifier   = Modifier.width(130.dp),
            )
            IconButton(onClick = { setQuantity(items + perCraft) }, enabled = items < maxItems) {
                Icon(Icons.Filled.Add, contentDescription = "Increase")
            }
        }
        Spacer(Modifier.height(8.dp))
        // Presets stay 1/60/180 crafts now that the picker counts items (issue #2251).
        QtyQuickButtons(items, maxItems, presets = listOf(1, 60, 180).map { it * perCraft }) { setQuantity(it) }
        QuestFillRow(state.questFills, items, maxItems, onSet = { setQuantity(it) })
        if (perCraft > 1) {
            Text(
                text     = stringResource(R.string.crafting_craft_count_batch, qty * perCraft, qty, perCraft),
                style    = MaterialTheme.typography.bodySmall,
                color    = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text       = projectedXpLabel(state.skillXp[recipe.skillName] ?: 0L, totalXp.toLong()),
            style      = MaterialTheme.typography.bodyMedium,
            color      = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
        )
        val perItemMs = state.craftPerItemMs.takeIf { it > 0 } ?: (sessionDurationMs / 60)
        if (perItemMs > 0) {
            Text(
                text     = "~${(qty.toLong() * perItemMs).formatDurationMs(context)}",
                style    = MaterialTheme.typography.bodySmall,
                color    = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
        if (isHerblore && onSetAsh != null) {
            val ashTiers = listOf("ashes","oak_ashes","willow_ashes","maple_ashes","yew_ashes","magic_ashes","redwood_ashes")
            val ownedAshes = ashTiers.filter { (state.inventory[it] ?: 0) > 0 }
            val selectedAsh = state.herbloreAshKey
            LaunchedEffect(qty, state.inventory, selectedAsh) {
                if (selectedAsh != null && (state.inventory[selectedAsh] ?: 0) < qty) onSetAsh(null)
            }
            if (ownedAshes.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.catalyst_optional), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                (listOf(null) + ownedAshes).forEach { ashKey ->
                    val owned      = ashKey?.let { state.inventory[it] ?: 0 } ?: 0
                    val affordable = ashKey == null || owned >= qty
                    Row(
                        modifier          = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = affordable) { onSetAsh(ashKey) }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text  = if (ashKey == null) stringResource(R.string.catalyst_none) else GameStrings.itemName(context, ashKey),
                            style = MaterialTheme.typography.bodyMedium,
                            color = when {
                                !affordable              -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                                selectedAsh == ashKey    -> MaterialTheme.colorScheme.primary
                                else                     -> MaterialTheme.colorScheme.onSurface
                            },
                            fontWeight = if (selectedAsh == ashKey) FontWeight.SemiBold else FontWeight.Normal,
                        )
                        if (ashKey != null) {
                            if (affordable) {
                                Text(
                                    text  = "×$owned",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                Text(
                                    text  = "$owned / $qty",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
                if (selectedAsh != null) {
                    Text(stringResource(R.string.catalyst_enhanced_output), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = { onCraft(qty) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.isQueueFull,
        ) {
            Text(
                when {
                    state.isQueueFull -> stringResource(R.string.snackbar_queue_full)
                    hasActiveSession -> stringResource(R.string.skills_add_to_queue)
                    else -> stringResource(R.string.btn_craft)
                }
            )
        }
    }
}

/** Fewest crafts that make at least [items] when each craft makes [perCraft]. */
internal fun craftsForItems(items: Int, perCraft: Int): Int =
    if (perCraft <= 1) items else (items + perCraft - 1) / perCraft

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuestFillRow(
    fills: List<QuestFillSuggestion>,
    qty: Int,
    max: Int,
    modifier: Modifier = Modifier,
    onSet: (Int) -> Unit,
) {
    if (fills.isEmpty()) return
    Column(modifier = modifier) {
        Spacer(Modifier.height(8.dp))
        Text(
            text  = stringResource(R.string.crafting_quest_targets),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement   = Arrangement.spacedBy(4.dp),
        ) {
            fills.forEach { fill ->
                SuggestionChip(
                    onClick = { onSet(fill.qty.coerceIn(1, max.coerceAtLeast(1))) },
                    label   = { Text("${fill.qty} (${fill.label})") },
                    enabled = fill.qty <= max && qty != fill.qty,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Thieving sheet
// ---------------------------------------------------------------------------

