package com.fantasyidler.ui.screen.skills

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.fantasyidler.R
import com.fantasyidler.ui.screen.GuildDailySheetBanner
import com.fantasyidler.data.model.EnchantTier
import com.fantasyidler.data.model.Enchanting
import com.fantasyidler.data.model.Skills
import com.fantasyidler.simulator.XpTable
import com.fantasyidler.ui.screen.AppBannerEffect
import com.fantasyidler.ui.theme.ScaledSheetContent
import com.fantasyidler.ui.viewmodel.CraftableRecipe
import com.fantasyidler.ui.viewmodel.CraftingUiState
import com.fantasyidler.ui.viewmodel.CraftingViewModel
import com.fantasyidler.ui.viewmodel.EnchantingViewModel
import com.fantasyidler.ui.viewmodel.QuestIndicator
import com.fantasyidler.ui.viewmodel.SkillsViewModel
import com.fantasyidler.util.GameStrings
import com.fantasyidler.util.formatXp

/** Each scroll tier's colour: chips, card borders, and (stage 2) the roll reveal glow. */
internal fun EnchantTier.color(): Color = when (this) {
    EnchantTier.MINOR     -> Color(0xFFCDB487)
    EnchantTier.LESSER    -> Color(0xFF5CB85C)
    EnchantTier.GREATER   -> Color(0xFF4A9FE8)
    EnchantTier.GRAND     -> Color(0xFFB065D8)
    EnchantTier.MYTHIC    -> Color(0xFFF07A3E)
    EnchantTier.LEGENDARY -> Color(0xFFF2C23A)
}

@Composable
internal fun EnchantTier.label(): String = stringResource(
    when (this) {
        EnchantTier.MINOR     -> R.string.enchant_tier_minor
        EnchantTier.LESSER    -> R.string.enchant_tier_lesser
        EnchantTier.GREATER   -> R.string.enchant_tier_greater
        EnchantTier.GRAND     -> R.string.enchant_tier_grand
        EnchantTier.MYTHIC    -> R.string.enchant_tier_mythic
        EnchantTier.LEGENDARY -> R.string.enchant_tier_legendary
    }
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnchantingScreen(
    onBack: () -> Unit = {},
    onNavigateToPrestige: (String) -> Unit = {},
    skillsViewModel: SkillsViewModel = hiltViewModel(),
    craftingViewModel: CraftingViewModel = hiltViewModel(),
    enchantViewModel: EnchantingViewModel = hiltViewModel(),
) {
    val skillsState by skillsViewModel.uiState.collectAsState()
    val craftState by craftingViewModel.uiState.collectAsState()
    val enchantState by enchantViewModel.uiState.collectAsState()
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var openGearKey by rememberSaveable { mutableStateOf<String?>(null) }
    var fuseTier by rememberSaveable { mutableStateOf<String?>(null) }
    AppBannerEffect(craftState.snackbarMessage, craftingViewModel::snackbarConsumed)
    AppBannerEffect(enchantState.snackbarMessage, enchantViewModel::snackbarConsumed)

    val level = skillsState.skillLevels[Skills.ENCHANTING] ?: 1
    val xp = skillsState.skillXp[Skills.ENCHANTING] ?: 0L
    val recipes = craftingViewModel.enchantingRecipes

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.skill_enchanting_name)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            EnchantingHeader(level = level, xp = xp, recipes = recipes)
            GuildDailySheetBanner(
                skillKey       = Skills.ENCHANTING,
                guildDailies   = skillsState.sheetQuests,
                onOpenPrestige = onNavigateToPrestige,
                onQueueDaily   = { daily ->
                    craftingViewModel.queueCraftForDaily(daily.target, (daily.amount - daily.progress).coerceAtLeast(1))
                },
            )
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.enchanting_tab_scribe)) })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.enchanting_tab_enchant)) })
            }
            when (tab) {
                0    -> CompositionLocalProvider(LocalQueuedActivities provides skillsState.queuedActivities) { ScribeTab(
                    recipes    = recipes,
                    craftState = craftState,
                    level      = level,
                    onElderIsle = skillsState.onElderIsle,
                    onOpen     = craftingViewModel::openRecipe,
                    onFuse     = { tier -> fuseTier = tier.key },
                ) }
                else -> EnchantTab(
                    state  = enchantState,
                    onOpen = { key -> openGearKey = key },
                )
            }
        }
    }

    val selected = craftState.selectedRecipe?.takeIf { it.skillName == Skills.ENCHANTING }
    if (selected != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = craftingViewModel::dismissRecipe,
            sheetState       = sheetState,
            dragHandle       = { BottomSheetDefaults.DragHandle() },
        ) {
            ScaledSheetContent {
                CraftQuantityContent(
                    recipe            = selected,
                    state             = craftState,
                    hasActiveSession  = skillsState.anySessionActive,
                    sessionDurationMs = skillsState.sessionDurationMs,
                    context           = context,
                    onCraft           = { qty -> craftingViewModel.craft(selected, qty) },
                    onBack            = craftingViewModel::dismissRecipe,
                )
            }
        }
    }

    val openRow = openGearKey?.let { key -> enchantState.gear.firstOrNull { it.key == key } }
    if (openRow != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { openGearKey = null },
            sheetState       = sheetState,
            dragHandle       = { BottomSheetDefaults.DragHandle() },
        ) {
            ScaledSheetContent {
                EnchantItemSheet(
                    row       = openRow,
                    state     = enchantState,
                    onEnchant = { tier, gem, slot -> enchantViewModel.enchant(openRow.key, tier, gem, slot) },
                )
            }
        }
    }

    fuseTier?.let(EnchantTier::forKey)?.let { tier ->
        FuseDialog(
            tier      = tier,
            have      = enchantState.scrolls[tier] ?: 0,
            onFuse    = { times -> enchantViewModel.fuse(tier, times); fuseTier = null },
            onDismiss = { fuseTier = null },
        )
    }

    // Shown until the player picks, wherever the roll came from (also after reopening the app).
    enchantState.pending?.let { pending ->
        EnchantRevealDialog(
            pending = pending,
            oldLine = enchantState.gear.firstOrNull { it.key == pending.itemKey }?.lines?.getOrNull(pending.slot),
            row     = enchantState.gear.firstOrNull { it.key == pending.itemKey },
            strengthMult = enchantState.strengthMult,
            onKeep  = enchantViewModel::keep,
        )
    }
}

// ---------------------------------------------------------------------------
// Header
// ---------------------------------------------------------------------------

@Composable
private fun EnchantingHeader(level: Int, xp: Long, recipes: List<CraftableRecipe>) {
    val next = recipes.firstOrNull { it.levelRequired > level }
    val nextTier = next?.let { EnchantTier.forScroll(it.key) }
    val accent = (EnchantTier.entries.lastOrNull { tier ->
        (recipes.firstOrNull { it.key == tier.scrollKey }?.levelRequired ?: Int.MAX_VALUE) <= level
    } ?: EnchantTier.MINOR).color()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(accent.copy(alpha = 0.22f), MaterialTheme.colorScheme.surface)
                )
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.18f))
                        .border(1.5.dp, accent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = accent, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.width(14.dp))
                // The top bar already names the skill, so the header leads with the level.
                Column(Modifier.weight(1f)) {
                    Text(
                        text       = stringResource(R.string.enchanting_level, level),
                        style      = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text  = if (level >= 99) stringResource(R.string.enchanting_max_level)
                                else stringResource(R.string.enchanting_xp_to_next, (XpTable.xpForLevel(level + 1) - xp).coerceAtLeast(0L).formatXp(), level + 1),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress          = { if (level >= 99) 1f else XpTable.progressFraction(xp) },
                gapSize           = 0.dp,
                drawStopIndicator = {},
                color             = accent,
                trackColor        = MaterialTheme.colorScheme.surfaceVariant,
                modifier          = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (nextTier != null) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(nextTier.color()))
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text  = if (next != null && nextTier != null)
                                stringResource(R.string.enchanting_next_unlock, nextTier.label(), next.levelRequired)
                            else stringResource(R.string.enchanting_all_unlocked),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Scribe tab
// ---------------------------------------------------------------------------

@Composable
private fun ScribeTab(
    recipes: List<CraftableRecipe>,
    craftState: CraftingUiState,
    level: Int,
    onElderIsle: Boolean,
    onOpen: (CraftableRecipe) -> Unit,
    onFuse: (EnchantTier) -> Unit,
) {
    LazyColumn(
        modifier            = Modifier.fillMaxSize(),
        contentPadding      = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "intro") {
            Text(
                text  = stringResource(if (onElderIsle) R.string.enchanting_isle_note else R.string.enchanting_scribe_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(recipes, key = { it.key }) { recipe ->
            val tier = EnchantTier.forScroll(recipe.key) ?: EnchantTier.MINOR
            val nextLevel = tier.next()?.let { next -> recipes.firstOrNull { it.key == next.scrollKey }?.levelRequired }
            val owned = craftState.inventory[recipe.outputKey] ?: 0
            ScrollTierCard(
                canFuse  = !onElderIsle && nextLevel != null && level >= nextLevel && owned >= Enchanting.FUSE_COST,
                onFuse   = { onFuse(tier) },
                recipe   = recipe,
                tier     = tier,
                unlocked = level >= recipe.levelRequired && !onElderIsle,
                // Scribing is mainland-only, so the isle shows the cards without a way to start one.
                maxScribe = if (onElderIsle) 0 else craftState.maxCraftable(recipe),
                owned    = owned,
                inventory = craftState.effectiveInventory,
                questIndicators = if (onElderIsle) emptyList() else craftState.recipeQuests[recipe.outputKey].orEmpty(),
                onOpen   = { onOpen(recipe) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScrollTierCard(
    canFuse: Boolean,
    onFuse: () -> Unit,
    recipe: CraftableRecipe,
    tier: EnchantTier,
    unlocked: Boolean,
    maxScribe: Int,
    owned: Int,
    inventory: Map<String, Int>,
    questIndicators: List<QuestIndicator>,
    onOpen: () -> Unit,
) {
    val context = LocalContext.current
    val accent = tier.color()
    val canScribe = unlocked && maxScribe > 0
    Surface(
        shape  = RoundedCornerShape(16.dp),
        color  = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, if (unlocked) accent.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (unlocked) 1f else 0.6f)
            .then(if (canScribe) Modifier.clickable(onClick = onOpen) else Modifier),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = 0.16f))
                        .border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("📜", style = MaterialTheme.typography.titleLarge)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text       = tier.label(),
                        style      = MaterialTheme.typography.labelMedium,
                        color      = accent,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text       = GameStrings.itemName(context, recipe.outputKey),
                            style      = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier   = Modifier.weight(1f, fill = false),
                        )
                        QuestIndicatorIcons(questIndicators)
                        QueuedIndicator(Skills.ENCHANTING, recipe.key)
                    }
                    Text(
                        text  = stringResource(R.string.enchanting_scroll_xp, recipe.levelRequired, recipe.xpPerItem.toLong().formatXp()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (owned > 0) {
                    Surface(shape = RoundedCornerShape(50), color = accent.copy(alpha = 0.18f)) {
                        Text(
                            text       = stringResource(R.string.enchanting_owned, "%,d".format(owned)),
                            style      = MaterialTheme.typography.labelSmall,
                            color      = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold,
                            modifier   = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement   = Arrangement.spacedBy(6.dp),
            ) {
                recipe.materials.forEach { (item, need) ->
                    val have = inventory[item] ?: 0
                    val short = have < need
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (short && unlocked) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
                                else MaterialTheme.colorScheme.surface,
                    ) {
                        Text(
                            text  = "${GameStrings.itemName(context, item)} ×$need  ·  " +
                                    stringResource(R.string.enchanting_have, "%,d".format(have)),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (short && unlocked) MaterialTheme.colorScheme.onErrorContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                when {
                    !unlocked -> {
                        Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text  = stringResource(R.string.enchanting_locked, recipe.levelRequired),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    canScribe -> {
                        Text(
                            text     = stringResource(R.string.enchanting_can_scribe, "%,d".format(maxScribe)),
                            style    = MaterialTheme.typography.labelMedium,
                            color    = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        if (canFuse) {
                            OutlinedButton(onClick = onFuse) { Text(stringResource(R.string.enchant_fuse)) }
                            Spacer(Modifier.width(8.dp))
                        }
                        Button(
                            onClick = onOpen,
                            colors  = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color(0xFF1A1A1A)),
                        ) {
                            Text(stringResource(R.string.enchanting_tab_scribe), fontWeight = FontWeight.SemiBold)
                        }
                    }
                    else -> {
                        Text(
                            text     = stringResource(R.string.enchanting_missing_materials),
                            style    = MaterialTheme.typography.labelMedium,
                            color    = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f),
                        )
                        if (canFuse) OutlinedButton(onClick = onFuse) { Text(stringResource(R.string.enchant_fuse)) }
                    }
                }
            }
        }
    }
}
