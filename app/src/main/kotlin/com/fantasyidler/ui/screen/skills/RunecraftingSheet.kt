package com.fantasyidler.ui.screen.skills


import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fantasyidler.R
import com.fantasyidler.ui.components.rowPosition
import com.fantasyidler.data.model.Skills
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import com.fantasyidler.ui.viewmodel.SheetState
import com.fantasyidler.simulator.RuneYield
import com.fantasyidler.simulator.XpTable
import com.fantasyidler.ui.screen.QtyQuickButtons
import com.fantasyidler.util.GameStrings
import com.fantasyidler.util.formatDurationMs
import com.fantasyidler.ui.viewmodel.QuestFillSuggestion
import com.fantasyidler.ui.viewmodel.QuestIndicator


@Composable
internal fun RunecraftingSheet(
    guildDailyButton: (@Composable () -> Unit)? = null,
    /** Host-owned back interceptor: set while the quantity page is open so the system back button steps back to the item list (issue #1330). */
    backStep: MutableState<(() -> Unit)?>? = null,
    sheet: SheetState.Runecrafting,
    inventory: Map<String, Int> = emptyMap(),
    isStarting: Boolean,
    hasActiveSession: Boolean,
    isQueueFull: Boolean,
    sessionDurationMs: Long,
    onStart: (String, Int, String?) -> Unit,
    currentXp: Long = 0L,
    tierMaxQty: Int = Int.MAX_VALUE,
    xpBonusMult: Float = 1f,
    petBoostPct: Int = 0,
    questFills: Map<String, List<QuestFillSuggestion>> = emptyMap(),
    activeQuests: Map<String, List<QuestIndicator>> = emptyMap(),
    /** False for workers, whose sessions keep the starting level's runes per essence. */
    levelUpsMidSession: Boolean = true,
) {
    val context = LocalContext.current
    var selectedKey by remember { mutableStateOf<String?>(null) }
    val runeScrollState = rememberScrollState()
    if (backStep != null) {
        DisposableEffect(selectedKey) {
            backStep.value = if (selectedKey != null) ({ selectedKey = null }) else null
            onDispose { backStep.value = null }
        }
    }
    // Dialog-based sheets (material3 1.3+) deliver back presses to in-content handlers;
    // the host's onDismissRequest interception covers the older popup-based sheet.
    BackHandler(enabled = selectedKey != null) { selectedKey = null }
    val selectedRune = selectedKey?.let { sheet.availableRunes[it] }
    var selectedAshKey by remember { mutableStateOf<String?>(null) }
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)

    Column(modifier = Modifier.fillMaxWidth()) {
        if (selectedRune == null) {

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(runeScrollState, flingBehavior = rememberTapFriendlyFlingBehavior()),
            ) {
                // ── Rune type selection ──────────────────────────────────────
                SkillSheetHeader(
                    description = stringResource(R.string.skill_runecrafting_desc),
                    chips       = listOf(stringResource(R.string.skills_essence_qty, sheet.essenceQty)),
                )
                guildDailyButton?.invoke()
                Spacer(Modifier.height(4.dp))
                if (sheet.availableRunes.isEmpty()) {
                    Box(
                        modifier         = Modifier.fillMaxWidth().padding(32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text  = stringResource(R.string.skills_no_runes),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else if (sheet.essenceQty == 0) {
                    Box(
                        modifier         = Modifier.fillMaxWidth().padding(32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text  = stringResource(R.string.skills_no_essence),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    val rows = sheet.availableRunes.entries.toList()
                    rows.forEachIndexed { index, (key, rune) ->
                        SkillCard(onClick = { selectedKey = key }, position = rowPosition(index, rows.size)) {
                            SkillLevelTile(rune.levelRequired, (LocalSkillSheetInfo.current?.level ?: Int.MAX_VALUE) >= rune.levelRequired)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(GameStrings.itemName(context, key), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
                                    val questIndicators = activeQuests["${Skills.RUNECRAFTING}:$key"] ?: emptyList()
                                    if (questIndicators.isNotEmpty()) {
                                        QuestIndicatorIcons(questIndicators)
                                    }
                                    QueuedIndicator(Skills.RUNECRAFTING, key)
                                }
                                Text(
                                    text  = stringResource(R.string.skills_rune_desc, rune.xpPerRune.toInt(), rune.levelRequired),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(4.dp))
                                SkillOwnedPill(inventory[key] ?: 0)
                            }
                            // The card is the tap target; only a full queue needs saying here.
                            if (isQueueFull) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text  = stringResource(R.string.snackbar_queue_full),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        } else {
            val detailScrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(detailScrollState, flingBehavior = rememberTapFriendlyFlingBehavior())
                    .imePadding(),
            ) {
                // ── Quantity picker ──────────────────────────────────────────
            val inventoryMax = sheet.essenceQty
            val maxQty = minOf(inventoryMax, tierMaxQty)
            val maxCrafts = maxQty.coerceAtLeast(1)
            val xpPerRune = selectedRune.xpPerRune
            val rcBase = RuneYield.levelMultiplier(XpTable.levelForXp(currentXp))
            // The picker counts runes, so a goal can be typed straight in; the session runs the
            // fewest essence crafts that reach it with the chosen ash.
            fun craftsFor(target: Int, ashKey: String?) =
                RuneYield.craftsFor(target, currentXp, xpPerRune, RuneYield.ashBonus(ashKey), maxCrafts, levelUpsMidSession)
            val maxRunes = remember(selectedKey, selectedAshKey, maxCrafts, currentXp) {
                RuneYield.runesFor(maxCrafts, currentXp, xpPerRune, RuneYield.ashBonus(selectedAshKey), levelUpsMidSession)
            }
            var targetRunes by remember(selectedKey) { mutableIntStateOf(maxRunes) }
            val qty = targetRunes.coerceIn(1, maxRunes)
            var textValue by remember(selectedKey) { mutableStateOf(qty.toString()) }
            LaunchedEffect(maxRunes) {
                if (targetRunes > maxRunes) { targetRunes = maxRunes; textValue = maxRunes.toString() }
            }
            val crafts = remember(qty, selectedAshKey, maxCrafts, currentXp, selectedKey) { craftsFor(qty, selectedAshKey) }
            val producedRunes = remember(crafts, selectedAshKey, currentXp, selectedKey) {
                RuneYield.runesFor(crafts, currentXp, xpPerRune, RuneYield.ashBonus(selectedAshKey), levelUpsMidSession)
            }
            fun setTarget(v: Int) {
                targetRunes = v.coerceIn(1, maxRunes); textValue = targetRunes.toString()
            }

            TextButton(
                onClick  = { selectedKey = null },
                modifier = Modifier.padding(start = 4.dp),
            ) { Text(stringResource(R.string.btn_back_arrow)) }

            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                Text(
                    text  = GameStrings.itemName(context, selectedKey ?: ""),
                    style = MaterialTheme.typography.titleMedium,
                )
                val ownedRune = selectedKey?.let { inventory[it] } ?: 0
                Text(
                    text     = stringResource(R.string.skills_rune_selected, selectedRune.xpPerRune.toInt(), inventoryMax),
                    style    = MaterialTheme.typography.bodySmall,
                    color    = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
                Text(
                    text     = stringResource(R.string.crafting_owned, ownedRune),
                    style    = MaterialTheme.typography.labelSmall,
                    color    = if (ownedRune > 0) MaterialTheme.colorScheme.primary else dim,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
                Spacer(Modifier.height(12.dp))

                Row(
                    modifier              = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment     = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick  = { setTarget(qty - 1) },
                        enabled  = qty > 1,
                    ) { Icon(Icons.Filled.Remove, contentDescription = "Decrease") }

                    OutlinedTextField(
                        value         = textValue,
                        onValueChange = { new ->
                            val filtered = new.filter { it.isDigit() }
                            val parsed   = filtered.toIntOrNull()
                            if (parsed != null) {
                                setTarget(parsed)
                            } else {
                                textValue = filtered
                            }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction    = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = {
                            setTarget(textValue.toIntOrNull() ?: 1)
                        }),
                        textStyle  = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.Bold,
                            textAlign  = TextAlign.Center,
                        ),
                        singleLine = true,
                        modifier   = Modifier.width(130.dp),
                    )

                    IconButton(
                        onClick  = { setTarget(qty + 1) },
                        enabled  = qty < maxRunes,
                    ) { Icon(Icons.Filled.Add, contentDescription = "Increase") }
                }
                Spacer(Modifier.height(8.dp))
                // Presets stay 1/60/180 essence crafts now that the picker counts runes (issue #2251).
                val runePresets = remember(selectedKey, selectedAshKey, currentXp) {
                    listOf(1, 60, 180).map { RuneYield.runesFor(it, currentXp, xpPerRune, RuneYield.ashBonus(selectedAshKey), levelUpsMidSession) }
                }
                QtyQuickButtons(qty, maxRunes, presets = runePresets) { setTarget(it) }
                QuestFillRow(questFills[selectedKey ?: ""] ?: emptyList(), qty, maxRunes) { setTarget(it) }
                Spacer(Modifier.height(8.dp))

                Text(
                    text       = projectedXpLabel(currentXp, (producedRunes.toLong() * selectedRune.xpPerRune.toLong() * xpBonusMult * (1 + petBoostPct / 100.0)).toLong()),
                    style      = MaterialTheme.typography.bodyMedium,
                    color      = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    modifier   = Modifier.padding(vertical = 8.dp),
                )
                Text(
                    text     = stringResource(R.string.skills_rune_output, producedRunes),
                    style    = MaterialTheme.typography.bodySmall,
                    color    = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text     = stringResource(R.string.crafting_craft_count, crafts),
                    style    = MaterialTheme.typography.bodySmall,
                    color    = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                if (sessionDurationMs > 0) {
                    Text(
                        text     = "~${(crafts.toLong() * (sessionDurationMs / 60)).formatDurationMs(context)}",
                        style    = MaterialTheme.typography.bodySmall,
                        color    = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
            }

            val ashTiers = listOf("ashes","oak_ashes","willow_ashes","maple_ashes","yew_ashes","magic_ashes","redwood_ashes")
            val ownedAshes = ashTiers.filter { (inventory[it] ?: 0) > 0 }
            fun ashNeededFor(ashKey: String) = RuneYield.ashNeeded(craftsFor(qty, ashKey))
            LaunchedEffect(qty, inventory) {
                selectedAshKey?.let { if ((inventory[it] ?: 0) < ashNeededFor(it)) selectedAshKey = null }
            }
            if (ownedAshes.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.catalyst_optional), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(4.dp))
                (listOf(null) + ownedAshes).forEach { ashKey ->
                    val totalRunes = rcBase + RuneYield.ashBonus(ashKey)
                    val owned      = ashKey?.let { inventory[it] ?: 0 } ?: 0
                    val ashNeeded  = ashKey?.let { ashNeededFor(it) } ?: 0
                    val affordable = ashKey == null || owned >= ashNeeded
                    Row(
                        modifier          = Modifier.fillMaxWidth().clickable(enabled = affordable) { selectedAshKey = ashKey }.padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text  = if (ashKey == null) stringResource(R.string.catalyst_none) else GameStrings.itemName(context, ashKey),
                            style = MaterialTheme.typography.bodyMedium,
                            color = when {
                                !affordable              -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                                selectedAshKey == ashKey -> MaterialTheme.colorScheme.primary
                                else                     -> MaterialTheme.colorScheme.onSurface
                            },
                            fontWeight = if (selectedAshKey == ashKey) FontWeight.SemiBold else FontWeight.Normal,
                        )
                        if (ashKey != null) {
                            if (affordable) {
                                Text(stringResource(R.string.catalyst_rune_bonus, totalRunes), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                Text("$owned / $ashNeeded", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }

            Button(
                onClick  = { onStart(selectedKey!!, crafts, selectedAshKey) },
                enabled  = !isStarting && qty > 0 && maxQty > 0 && !isQueueFull,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                when {
                    isStarting  -> CircularProgressIndicator(Modifier.size(20.dp))
                    isQueueFull -> Text(stringResource(R.string.snackbar_queue_full))
                    hasActiveSession -> Text(stringResource(R.string.skills_add_to_queue))
                    else        -> Text(stringResource(R.string.btn_start_crafting))
                }
            }
        }
    }
}
}

// ---------------------------------------------------------------------------
// Session result sheet
// ---------------------------------------------------------------------------

