package com.fantasyidler.ui.screen.skills

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import com.fantasyidler.ui.components.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.fantasyidler.R
import com.fantasyidler.data.json.EquipmentData
import com.fantasyidler.ui.screen.buildEquipDetail
import com.fantasyidler.data.model.EnchantCategory
import com.fantasyidler.data.model.EnchantEffect
import com.fantasyidler.data.model.EnchantLine
import com.fantasyidler.data.model.EnchantQuality
import com.fantasyidler.data.model.EnchantTier
import com.fantasyidler.data.model.Enchanting
import com.fantasyidler.data.model.EquipSlot
import com.fantasyidler.data.model.PendingEnchant
import com.fantasyidler.ui.viewmodel.EnchantGearRow
import com.fantasyidler.ui.viewmodel.EnchantingUiState
import com.fantasyidler.util.GameStrings
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// Shared labels
// ---------------------------------------------------------------------------

/** "+9% Power", "+40 Max HP", "Empowered: +32% all stats". */
@Composable
internal fun EnchantLine.text(): String {
    val res = when (EnchantEffect.forKey(effect)) {
        EnchantEffect.ACCURACY     -> R.string.enchant_effect_accuracy
        EnchantEffect.POWER        -> R.string.enchant_effect_power
        EnchantEffect.DEFENSE      -> R.string.enchant_effect_defense
        EnchantEffect.VITALITY     -> R.string.enchant_effect_vitality
        EnchantEffect.CONSERVATION -> R.string.enchant_effect_conservation
        EnchantEffect.EFFICIENCY   -> R.string.enchant_effect_efficiency
        EnchantEffect.WISDOM       -> R.string.enchant_effect_wisdom
        EnchantEffect.EMPOWERED, null -> R.string.enchant_effect_empowered
    }
    return stringResource(res, value)
}

@Composable
private fun EnchantEffect.label(): String = stringResource(when (this) {
    EnchantEffect.ACCURACY     -> R.string.enchant_name_accuracy
    EnchantEffect.POWER        -> R.string.enchant_name_power
    EnchantEffect.DEFENSE      -> R.string.enchant_name_defense
    EnchantEffect.VITALITY     -> R.string.enchant_name_vitality
    EnchantEffect.CONSERVATION -> R.string.enchant_name_conservation
    EnchantEffect.EFFICIENCY   -> R.string.enchant_name_efficiency
    EnchantEffect.WISDOM       -> R.string.enchant_name_wisdom
    EnchantEffect.EMPOWERED    -> R.string.enchant_name_empowered
})

@Composable
private fun EnchantEffect.description(): String = stringResource(when (this) {
    EnchantEffect.ACCURACY     -> R.string.enchant_desc_accuracy
    EnchantEffect.POWER        -> R.string.enchant_desc_power
    EnchantEffect.DEFENSE      -> R.string.enchant_desc_defense
    EnchantEffect.VITALITY     -> R.string.enchant_desc_vitality
    EnchantEffect.CONSERVATION -> R.string.enchant_desc_conservation
    EnchantEffect.EFFICIENCY   -> R.string.enchant_desc_efficiency
    EnchantEffect.WISDOM       -> R.string.enchant_desc_wisdom
    EnchantEffect.EMPOWERED    -> R.string.enchant_desc_empowered
})

@Composable
internal fun EnchantQuality.label(): String = stringResource(when (this) {
    EnchantQuality.FAINT   -> R.string.enchant_quality_faint
    EnchantQuality.STEADY  -> R.string.enchant_quality_steady
    EnchantQuality.STRONG  -> R.string.enchant_quality_strong
    EnchantQuality.PERFECT -> R.string.enchant_quality_perfect
})

private fun EnchantEffect.unit(): String = if (this == EnchantEffect.VITALITY) "" else "%"

/** A stand-in picture per slot until gear has sprites. */
private fun gearEmoji(item: EquipmentData): String = when (item.slot) {
    EquipSlot.WEAPON -> when (item.combatStyle) {
        "ranged" -> "🏹"
        "magic"  -> "🪄"
        else     -> "⚔️"
    }
    EquipSlot.HEAD           -> "🪖"
    EquipSlot.BODY           -> "🛡️"
    EquipSlot.LEGS           -> "👖"
    EquipSlot.BOOTS          -> "🥾"
    EquipSlot.CAPE           -> "🧣"
    EquipSlot.RING           -> "💍"
    EquipSlot.NECKLACE       -> "📿"
    EquipSlot.SHIELD         -> "🛡️"
    EquipSlot.PICKAXE        -> "⛏️"
    EquipSlot.AXE            -> "🪓"
    EquipSlot.FISHING_ROD    -> "🎣"
    EquipSlot.HOE            -> "🌾"
    EquipSlot.HAMMER         -> "🔨"
    EquipSlot.TINDERBOX      -> "🔥"
    EquipSlot.GRAPPLING_HOOK -> "🪝"
    EquipSlot.FRYING_PAN     -> "🍳"
    EquipSlot.LOCKPICK       -> "🔑"
    else                     -> "✨"
}

@Composable
private fun EnchantCategory.label(): String = stringResource(when (this) {
    EnchantCategory.WEAPON -> R.string.enchant_section_weapons
    EnchantCategory.ARMOR  -> R.string.enchant_section_armor
    EnchantCategory.TOOL   -> R.string.enchant_section_tools
})

// ---------------------------------------------------------------------------
// Enchant tab
// ---------------------------------------------------------------------------

private enum class GearSort { LEVEL, NAME, TIER }

/** Sub-filter key for [row]: combat style group for weapons, equipment slot for armor and tools. */
private fun subKey(row: EnchantGearRow): String = when (row.category) {
    EnchantCategory.WEAPON -> when (row.item.combatStyle) {
        "ranged" -> "ranged"
        "magic"  -> "magic"
        else     -> "melee"
    }
    else -> row.item.slot
}

@Composable
private fun subLabel(category: EnchantCategory, key: String): String {
    val context = LocalContext.current
    return if (category == EnchantCategory.WEAPON) stringResource(when (key) {
        "ranged" -> R.string.label_ranged_style
        "magic"  -> R.string.label_magic_style
        else     -> R.string.label_melee
    }) else GameStrings.slotName(context, key)
}

@Composable
internal fun EnchantTab(state: EnchantingUiState, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var subFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    // null = any, true = enchanted only, false = not enchanted only
    var enchantedFilter by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var sort by rememberSaveable { mutableStateOf(GearSort.LEVEL) }
    val activeCategory = filter?.let { name -> EnchantCategory.entries.firstOrNull { it.name == name } }
    val subKeys = activeCategory?.let { c -> state.gear.filter { it.category == c }.map(::subKey).distinct().sorted() }.orEmpty()
    val needle = query.trim()
    val shown = state.gear
        .filter { activeCategory == null || it.category == activeCategory }
        .filter { subFilter == null || subKey(it) == subFilter }
        .filter { enchantedFilter == null || it.lines.isNotEmpty() == enchantedFilter }
        .filter { needle.isEmpty() || GameStrings.itemName(context, it.key).contains(needle, ignoreCase = true) }
        .let { rows ->
            when (sort) {
                GearSort.LEVEL -> rows
                GearSort.NAME  -> rows.sortedBy { GameStrings.itemName(context, it.key).lowercase() }
                GearSort.TIER  -> rows.sortedWith(
                    compareByDescending<EnchantGearRow> { r -> r.lines.maxOfOrNull { EnchantTier.forKey(it.tier)?.ordinal ?: -1 } ?: -1 }
                        .thenByDescending { r -> r.lines.maxOfOrNull { it.quality } ?: -1f }
                )
            }
        }
    LazyColumn(
        modifier       = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item(key = "intro") {
            Text(
                text     = stringResource(R.string.enchant_tab_intro),
                style    = MaterialTheme.typography.bodyMedium,
                color    = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
            )
        }
        item(key = "filters") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    value         = query,
                    onValueChange = { query = it },
                    placeholder   = { Text(stringResource(R.string.enchant_search_hint)) },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
                Row(
                    modifier              = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(selected = filter == null, onClick = { filter = null; subFilter = null }, label = { Text(stringResource(R.string.enchant_filter_all)) })
                    EnchantCategory.entries.forEach { category ->
                        if (state.gear.any { it.category == category }) {
                            FilterChip(
                                selected = filter == category.name,
                                onClick  = { filter = category.name; subFilter = null },
                                label    = { Text(category.label()) },
                            )
                        }
                    }
                }
                if (activeCategory != null && subKeys.size > 1) {
                    Row(
                        modifier              = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        subKeys.forEach { key ->
                            FilterChip(
                                selected = subFilter == key,
                                onClick  = { subFilter = if (subFilter == key) null else key },
                                label    = { Text(subLabel(activeCategory, key)) },
                            )
                        }
                    }
                }
                Row(
                    modifier              = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment     = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = enchantedFilter == true,
                        onClick  = { enchantedFilter = if (enchantedFilter == true) null else true },
                        label    = { Text(stringResource(R.string.enchant_filter_enchanted)) },
                    )
                    FilterChip(
                        selected = enchantedFilter == false,
                        onClick  = { enchantedFilter = if (enchantedFilter == false) null else false },
                        label    = { Text(stringResource(R.string.enchant_filter_unenchanted)) },
                    )
                    Text(
                        text  = stringResource(R.string.enchant_sort_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                    GearSort.entries.forEach { option ->
                        FilterChip(
                            selected = sort == option,
                            onClick  = { sort = option },
                            label    = { Text(stringResource(when (option) {
                                GearSort.LEVEL -> R.string.enchant_sort_level
                                GearSort.NAME  -> R.string.enchant_sort_name
                                GearSort.TIER  -> R.string.enchant_sort_tier
                            })) },
                        )
                    }
                }
            }
        }
        if (state.gear.isNotEmpty() && shown.isEmpty()) {
            item(key = "no_match") {
                Text(
                    text      = stringResource(R.string.enchant_no_match),
                    style     = MaterialTheme.typography.bodyMedium,
                    color     = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier  = Modifier.fillMaxWidth().padding(32.dp),
                )
            }
        }
        if (state.gear.isEmpty() && !state.isLoading) {
            item(key = "empty") {
                Text(
                    text      = stringResource(R.string.enchant_empty),
                    style     = MaterialTheme.typography.bodyMedium,
                    color     = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier  = Modifier.fillMaxWidth().padding(32.dp),
                )
            }
        }
        EnchantCategory.entries.forEach { category ->
            val rows = shown.filter { it.category == category }
            if (rows.isEmpty()) return@forEach
            item(key = "header_${category.name}") {
                Text(
                    text       = category.label().uppercase(),
                    style      = MaterialTheme.typography.labelSmall,
                    color      = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                    modifier   = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
                )
            }
            items(rows, key = { it.key }) { row ->
                GearRow(row = row, strengthMult = state.strengthMult, onClick = { onOpen(row.key) })
            }
        }
        if (state.lockedGearCount > 0) {
            item(key = "locked") {
                Text(
                    text     = stringResource(R.string.enchant_locked_note),
                    style    = MaterialTheme.typography.bodySmall,
                    color    = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
                )
            }
        }
    }
}

@Composable
private fun GearRow(row: EnchantGearRow, strengthMult: Double, onClick: () -> Unit) {
    val context = LocalContext.current
    val tier = row.lines.firstOrNull()?.let { EnchantTier.forKey(it.tier) }
    val accent = tier?.color() ?: MaterialTheme.colorScheme.outlineVariant
    Surface(
        shape  = RoundedCornerShape(14.dp),
        color  = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, if (tier != null) accent.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(gearEmoji(row.item), style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text       = GameStrings.itemName(context, row.key),
                        style      = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        modifier   = Modifier.weight(1f, fill = false),
                    )
                    if (row.equipped) {
                        Spacer(Modifier.width(6.dp))
                        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)) {
                            Text(
                                text     = stringResource(R.string.enchant_equipped),
                                style    = MaterialTheme.typography.labelSmall,
                                color    = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                if (row.lines.isNotEmpty()) {
                    row.lines.forEach { line ->
                        Text(
                            text       = "✦ ${line.text()}  ·  ${EnchantQuality.of(line, strengthMult).label()}",
                            style      = MaterialTheme.typography.labelMedium,
                            color      = (EnchantTier.forKey(line.tier) ?: EnchantTier.MINOR).color(),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                } else {
                    Text(
                        text  = stringResource(R.string.enchant_none),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---------------------------------------------------------------------------
// Item sheet: pick a scroll, see what it can roll, enchant
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EnchantItemSheet(
    row: EnchantGearRow,
    state: EnchantingUiState,
    onEnchant: (EnchantTier, String?, Int) -> Unit,
) {
    val context = LocalContext.current
    var gemKey by rememberSaveable(row.key) { mutableStateOf<String?>(null) }
    // Drop a picked gem the moment the player runs out of it.
    val gem = gemKey?.takeIf { (state.gems[it] ?: 0) > 0 }
    val ownedTiers = EnchantTier.entries.filter { (state.scrolls[it] ?: 0) > 0 }
    var tierKey by rememberSaveable(row.key) { mutableStateOf(ownedTiers.lastOrNull()?.key ?: EnchantTier.MINOR.key) }
    val tier = EnchantTier.forKey(tierKey) ?: EnchantTier.MINOR
    val have = state.scrolls[tier] ?: 0
    val accent = tier.color()
    val secondOpen = Enchanting.secondLineOpen(row.lines, state.extraLineOwned)
    var slot by rememberSaveable(row.key) { mutableIntStateOf(0) }
    val target = if (secondOpen) slot else 0

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = 0.16f))
                    .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(gearEmoji(row.item), style = MaterialTheme.typography.headlineSmall)
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text(
                    text       = GameStrings.itemName(context, row.key),
                    style      = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    // Weapons name their style's slot ("Weapon (Ranged)"); the bare weapon slot reads "Weapons".
                    text  = GameStrings.slotName(context, if (row.item.slot == EquipSlot.WEAPON)
                                EquipSlot.WEAPON_SLOTS.firstOrNull { EquipSlot.combatStyleForSlot(it) == (row.item.combatStyle ?: "attack") } ?: row.item.slot
                            else row.item.slot),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionLabel(stringResource(R.string.enchant_current))
        Spacer(Modifier.height(6.dp))
        CurrentEnchantCard(row.lines.getOrNull(0), state.strengthMult)
        if (secondOpen) {
            Spacer(Modifier.height(8.dp))
            CurrentEnchantCard(row.lines.getOrNull(1), state.strengthMult)
            Spacer(Modifier.height(12.dp))
            SectionLabel(stringResource(R.string.enchant_target_line))
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 1).forEach { i ->
                    GemChip(
                        label    = stringResource(R.string.enchant_line_n, i + 1),
                        count    = null,
                        selected = target == i,
                        color    = accent,
                    ) { slot = i }
                }
            }
            Text(
                text  = stringResource(R.string.enchant_second_line_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        StatsPreview(base = row.item, lines = row.lines, modifier = Modifier.padding(top = 12.dp))

        Spacer(Modifier.height(18.dp))
        SectionLabel(stringResource(R.string.enchant_choose_scroll))
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            EnchantTier.entries.forEach { t ->
                val count = state.scrolls[t] ?: 0
                val selected = t == tier
                Surface(
                    shape  = RoundedCornerShape(50),
                    color  = if (selected) t.color().copy(alpha = 0.28f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) t.color() else t.color().copy(alpha = 0.35f)),
                    modifier = Modifier
                        .alpha(if (count > 0) 1f else 0.45f)
                        .clickable { tierKey = t.key },
                ) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(t.color()))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text       = "${t.label()} ×$count",
                            style      = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Surface(
            shape  = RoundedCornerShape(14.dp),
            color  = accent.copy(alpha = 0.08f),
            border = BorderStroke(1.dp, accent.copy(alpha = 0.3f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(14.dp)) {
                Text(
                    text       = stringResource(R.string.enchant_possible_rolls, tier.label()),
                    style      = MaterialTheme.typography.labelLarge,
                    color      = accent,
                    fontWeight = FontWeight.Bold,
                )
                val pool = Enchanting.pool(row.item, state.ironman) +
                    if (tier == EnchantTier.LEGENDARY) listOf(EnchantEffect.EMPOWERED) else emptyList()
                pool.forEach { effect ->
                    val (min, max) = Enchanting.scaledRange(effect, tier, state.strengthMult)
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            Text(effect.label(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(effect.description(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text       = if (min == max) "+$min${effect.unit()}" else stringResource(R.string.enchant_range_value, min, max, effect.unit()),
                            style      = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                if (state.ironman && row.category == EnchantCategory.TOOL) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.enchant_ironman_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionLabel(stringResource(R.string.enchant_gem_title))
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GemChip(label = stringResource(R.string.enchant_gem_none), count = null, selected = gem == null, color = MaterialTheme.colorScheme.outline) { gemKey = null }
            Enchanting.GEM_FLOORS.keys.forEach { key ->
                val count = state.gems[key] ?: 0
                GemChip(
                    label    = GameStrings.itemName(context, key),
                    count    = count,
                    selected = gem == key,
                    color    = gemColor(key),
                    enabled  = count > 0,
                ) { gemKey = key }
            }
        }
        Spacer(Modifier.height(10.dp))
        val floor = gem?.let { Enchanting.GEM_FLOORS[it] } ?: 0f
        QualityRangeBar(floor = floor, color = accent)
        Spacer(Modifier.height(6.dp))
        Text(
            text  = if (gem == null) stringResource(R.string.enchant_gem_floor_none)
                    else stringResource(R.string.enchant_gem_floor, GameStrings.itemName(context, gem), ((1f - floor) * 100).roundToInt()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text  = stringResource(R.string.enchant_gem_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(18.dp))
        Button(
            onClick  = { onEnchant(tier, gem, target) },
            enabled  = have > 0 && state.pending == null,
            colors   = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color(0xFF1A1A1A)),
            shape    = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().height(54.dp),
        ) {
            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.enchant_button, tier.label()), fontWeight = FontWeight.Bold)
        }
        if (have <= 0) {
            Spacer(Modifier.height(8.dp))
            Text(
                text      = stringResource(R.string.enchant_no_scrolls),
                style     = MaterialTheme.typography.bodySmall,
                color     = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier  = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun gemColor(key: String): Color = when (key) {
    "sapphire" -> Color(0xFF3F7FE0)
    "emerald"  -> Color(0xFF2FB36B)
    "ruby"     -> Color(0xFFE0455A)
    else       -> Color(0xFFBFE6F2)
}

@Composable
private fun GemChip(label: String, count: Int?, selected: Boolean, color: Color, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        shape  = RoundedCornerShape(50),
        color  = if (selected) color.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) color else color.copy(alpha = 0.35f)),
        modifier = Modifier
            .alpha(if (enabled) 1f else 0.45f)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            if (count != null) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text       = if (count != null) "$label ×$count" else label,
                style      = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            )
        }
    }
}

/** The tier's range as a bar: the part a roll can land in is lit, the cut-off part dimmed. */
@Composable
private fun QualityRangeBar(floor: Float, color: Color) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(5.dp))
    ) {
        if (floor > 0f) Box(Modifier.weight(floor).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceVariant))
        Box(
            Modifier
                .weight(1f - floor)
                .fillMaxHeight()
                .background(Brush.horizontalGradient(listOf(color.copy(alpha = 0.55f), color)))
        )
    }
}

/** Base stats, plus the enchanted stats when [lines] change them, so small rolls are easy to see. */
@Composable
private fun StatsPreview(base: EquipmentData, lines: List<EnchantLine>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val baseText = buildEquipDetail(base, context, showReq = false)
    if (baseText.isEmpty()) return
    val enchanted = Enchanting.applyToItem(base, lines)
    Column(modifier.fillMaxWidth()) {
        StatLine(stringResource(R.string.enchant_stats_base), baseText)
        if (enchanted != base) {
            val tier = lines.firstOrNull()?.let { EnchantTier.forKey(it.tier) } ?: EnchantTier.MINOR
            StatLine(stringResource(R.string.enchant_stats_enchanted), buildEquipDetail(enchanted, context, showReq = false), tier.color())
        }
    }
}

@Composable
private fun StatLine(label: String, text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(
        text  = "$label: $text",
        style = MaterialTheme.typography.bodySmall,
        color = color,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text       = text.uppercase(),
        style      = MaterialTheme.typography.labelSmall,
        color      = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun CurrentEnchantCard(line: EnchantLine?, strengthMult: Double) {
    val tier = line?.let { EnchantTier.forKey(it.tier) }
    val accent = tier?.color() ?: MaterialTheme.colorScheme.outlineVariant
    Surface(
        shape  = RoundedCornerShape(14.dp),
        color  = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, accent.copy(alpha = if (tier != null) 0.6f else 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (line == null || tier == null) {
            Text(
                text     = stringResource(R.string.enchant_none),
                style    = MaterialTheme.typography.bodyMedium,
                color    = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(14.dp),
            )
        } else {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(line.text(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = accent)
                    Text(
                        text  = "${tier.label()}  ·  ${EnchantQuality.of(line, strengthMult).label()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                QualityPips(EnchantQuality.of(line, strengthMult), accent)
            }
        }
    }
}

/** Four pips that fill with the roll's quality step (Faint 1 to Perfect 4). */
@Composable
private fun QualityPips(quality: EnchantQuality, color: Color) {
    val filled = quality.ordinal + 1
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(4) { i ->
            Box(
                Modifier
                    .size(width = 10.dp, height = 18.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (i < filled) color else color.copy(alpha = 0.2f))
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Roll reveal
// ---------------------------------------------------------------------------

@Composable
internal fun EnchantRevealDialog(
    pending: PendingEnchant,
    oldLine: EnchantLine?,
    /** The item's row, for the before/after stat preview; null hides it. */
    row: EnchantGearRow? = null,
    strengthMult: Double,
    onKeep: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val line = pending.line
    val tier = EnchantTier.forKey(line.tier) ?: EnchantTier.MINOR
    val accent = tier.color()
    val quality = EnchantQuality.of(line, strengthMult)
    val haptics = LocalHapticFeedback.current
    val pop = remember(pending) { Animatable(0.7f) }
    LaunchedEffect(pending) {
        if (quality == EnchantQuality.PERFECT) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow))
    }
    val glow by rememberInfiniteTransition(label = "enchant_glow").animateFloat(
        initialValue  = 0.25f,
        targetValue   = if (quality == EnchantQuality.PERFECT) 0.7f else 0.45f,
        animationSpec = infiniteRepeatable(tween(1200), RepeatMode.Reverse),
        label         = "enchant_glow_alpha",
    )

    // A choice is required: the scroll is already spent, so there's no cancel.
    Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Surface(
            shape  = RoundedCornerShape(24.dp),
            color  = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.5.dp, accent.copy(alpha = 0.8f)),
            modifier = Modifier.fillMaxWidth().scale(pop.value),
        ) {
            Box(
                Modifier.background(
                    Brush.verticalGradient(listOf(accent.copy(alpha = glow), MaterialTheme.colorScheme.surface))
                )
            ) {
                Column(
                    modifier            = Modifier.padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = accent, modifier = Modifier.size(40.dp))
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.enchant_reveal_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text  = GameStrings.itemName(context, pending.itemKey),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text       = line.text(),
                        style      = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color      = accent,
                        textAlign  = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text       = "${tier.label()}  ·  ${quality.label()}",
                            style      = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.width(10.dp))
                        QualityPips(quality, accent)
                    }
                    EnchantEffect.forKey(line.effect)?.let { effect ->
                        val (min, max) = Enchanting.scaledRange(effect, tier, strengthMult)
                        if (min != max) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text  = stringResource(R.string.enchant_range, stringResource(R.string.enchant_range_value, min, max, effect.unit())),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth()) {
                        CompareCell(stringResource(R.string.enchant_old_label), oldLine, strengthMult, Modifier.weight(1f))
                        Spacer(Modifier.width(10.dp))
                        CompareCell(stringResource(R.string.enchant_new_label), line, strengthMult, Modifier.weight(1f))
                    }
                    if (row != null) {
                        val newLines = row.lines.toMutableList().also {
                            if (pending.slot < it.size) it[pending.slot] = line else it.add(line)
                        }
                        val oldItem = Enchanting.applyToItem(row.item, row.lines)
                        val newItem = Enchanting.applyToItem(row.item, newLines)
                        if (oldItem != newItem) {
                            Spacer(Modifier.height(10.dp))
                            StatLine(stringResource(R.string.enchant_old_label), buildEquipDetail(oldItem, context, showReq = false))
                            StatLine(stringResource(R.string.enchant_new_label), buildEquipDetail(newItem, context, showReq = false), accent)
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick  = { onKeep(false) },
                            shape    = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(50.dp),
                        ) { Text(stringResource(R.string.enchant_keep_old)) }
                        Button(
                            onClick  = { onKeep(true) },
                            shape    = RoundedCornerShape(14.dp),
                            colors   = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color(0xFF1A1A1A)),
                            modifier = Modifier.weight(1f).height(50.dp),
                        ) { Text(stringResource(R.string.enchant_keep_new), fontWeight = FontWeight.Bold) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text      = stringResource(R.string.enchant_keep_old_hint),
                        style     = MaterialTheme.typography.bodySmall,
                        color     = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompareCell(label: String, line: EnchantLine?, strengthMult: Double, modifier: Modifier) {
    val tier = line?.let { EnchantTier.forKey(it.tier) }
    val accent = tier?.color() ?: MaterialTheme.colorScheme.outlineVariant
    Surface(
        shape    = RoundedCornerShape(12.dp),
        color    = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        border   = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
        modifier = modifier,
    ) {
        Column(Modifier.padding(10.dp)) {
            Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            if (line == null || tier == null) {
                Text(stringResource(R.string.enchant_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(line.text(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = accent)
                Text(
                    text  = "${tier.label()}  ·  ${EnchantQuality.of(line, strengthMult).label()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Fusing
// ---------------------------------------------------------------------------

@Composable
internal fun FuseDialog(tier: EnchantTier, have: Int, onFuse: (Int) -> Unit, onDismiss: () -> Unit) {
    val next = tier.next() ?: return
    val canMake = have / Enchanting.FUSE_COST
    AlertDialog(
        onDismissRequest = onDismiss,
        icon  = { Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = next.color()) },
        title = { Text(stringResource(R.string.enchant_fuse_title, tier.label())) },
        text  = {
            Text(stringResource(
                R.string.enchant_fuse_body,
                Enchanting.FUSE_COST,
                tier.label(),
                next.label(),
                "%,d".format(have),
                "%,d".format(canMake),
            ))
        },
        confirmButton = {
            Button(
                onClick = { onFuse(canMake) },
                enabled = canMake > 0,
                colors  = ButtonDefaults.buttonColors(containerColor = next.color(), contentColor = Color(0xFF1A1A1A)),
            ) { Text(stringResource(R.string.enchant_fuse_all, "%,d".format(canMake)), fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            TextButton(onClick = { onFuse(1) }, enabled = canMake > 0) {
                Text(stringResource(R.string.enchant_fuse_one))
            }
        },
    )
}
