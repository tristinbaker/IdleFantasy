package com.fantasyidler.ui.screen

import android.R as AndroidR
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.fantasyidler.R
import kotlinx.coroutines.launch
import com.fantasyidler.ui.theme.LocalTabSwipeEnabled
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import com.fantasyidler.data.json.BossData
import com.fantasyidler.data.model.AwakenedBoss
import com.fantasyidler.data.model.HardMode
import com.fantasyidler.data.model.Tempering
import com.fantasyidler.ui.theme.ScaledSheetContent
import com.fantasyidler.ui.viewmodel.CombatViewModel
import com.fantasyidler.ui.viewmodel.TemperRow
import com.fantasyidler.ui.viewmodel.TrialsRung
import com.fantasyidler.ui.viewmodel.TrialsUiState
import com.fantasyidler.ui.viewmodel.TrialsViewModel
import com.fantasyidler.util.GameStrings
import com.fantasyidler.util.stringByName

/**
 * Hard Mode's home: the 12-rung ladder. Fighting reuses the Combat tab's dungeon sheet (and
 * its CombatViewModel), so loadout, spell, arrows, potion, repeat count and queueing all work
 * exactly as for a normal dungeon.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrialsScreen(
    viewModel: TrialsViewModel = hiltViewModel(),
    combatVm: CombatViewModel = hiltViewModel(),
    onBack: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsState()
    val combat by combatVm.uiState.collectAsState()
    val pagerState = rememberPagerState(pageCount = { 3 })
    val scope = rememberCoroutineScope()

    AppBannerEffect(combat.snackbarMessage, combatVm::snackbarConsumed)
    AppBannerEffect(state.message, viewModel::messageConsumed)

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.trials_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
    ) { padding ->
        if (state.isLoading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }
        Column(Modifier.fillMaxSize().padding(padding)) {
        TabRow(selectedTabIndex = pagerState.currentPage) {
            Tab(selected = pagerState.currentPage == 0, onClick = { scope.launch { pagerState.animateScrollToPage(0) } }, text = { Text(stringResource(R.string.trials_tab_ladder)) })
            Tab(selected = pagerState.currentPage == 1, onClick = { scope.launch { pagerState.animateScrollToPage(1) } }, text = { Text(stringResource(R.string.trials_tab_tempering)) })
            Tab(selected = pagerState.currentPage == 2, onClick = { scope.launch { pagerState.animateScrollToPage(2) } }, text = { Text(stringResource(R.string.trials_tab_awakened)) })
        }
        HorizontalPager(state = pagerState, modifier = Modifier.weight(1f), userScrollEnabled = LocalTabSwipeEnabled.current) { page ->
        when (page) {
        1 -> TemperingTab(state = state, onOpen = viewModel::openTemper)
        2 -> AwakenedTab(state = state, onFight = { combatVm.selectBoss(it) }, onAwaken = viewModel::awaken)
        else -> LazyColumn(
            modifier            = Modifier.fillMaxSize(),
            contentPadding      = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column {
                    Text(
                        text  = stringResource(R.string.trials_intro),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text       = stringResource(R.string.trials_marks_progress, state.marks, HardMode.LADDER.size),
                        style      = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color      = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            items(state.rungs, key = { it.dungeon.name }) { rung ->
                TrialsRungCard(rung = rung, onFight = { combatVm.selectDungeon(rung.dungeon) })
            }
        }
        }
        }
        }
    }

    state.openTemperKey?.let { key ->
        state.temperRows.firstOrNull { it.key == key }?.let { row ->
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { viewModel.openTemper(null) },
                sheetState       = sheetState,
                dragHandle       = { BottomSheetDefaults.DragHandle() },
            ) {
                ScaledSheetContent {
                    TemperSheet(
                        row      = row,
                        stones   = state.stones,
                        socketed = state.sockets[key],
                        gems     = state.gems,
                        onTemper = { viewModel.temper(key) },
                        onSocket = { gem -> viewModel.socket(key, gem) },
                    )
                }
            }
        }
    }

    state.revealed?.let { (key, tier) ->
        val haptic = LocalHapticFeedback.current
        LaunchedEffect(key, tier) { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
        AlertDialog(
            onDismissRequest = viewModel::dismissReveal,
            title = { Text("⚒  " + stringResource(R.string.temper_badge, temperTierNumeral(tier)), color = MaterialTheme.colorScheme.tertiary) },
            text  = { Text(stringResource(R.string.temper_reveal_body, GameStrings.itemName(LocalContext.current, key), Tempering.PCT_PER_TIER * tier)) },
            confirmButton = { TextButton(onClick = viewModel::dismissReveal) { Text(stringResource(R.string.btn_close)) } },
        )
    }

    combat.selectedDungeon?.let { dungeon ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { combatVm.selectDungeon(null) },
            sheetState       = sheetState,
            dragHandle       = { BottomSheetDefaults.DragHandle() },
        ) {
            ScaledSheetContent {
                DungeonInfoSheet(
                    dungeon              = dungeon,
                    skillLevels          = combat.skillLevels,
                    equippedWeapon       = combat.equippedWeapon,
                    equippedWeapons      = combat.equippedWeapons,
                    selectedWeaponSlot   = combat.selectedWeaponSlot,
                    selectedSpell        = combat.selectedSpell,
                    availablePotions     = combat.availablePotions,
                    potionEffects        = combatVm.potionEffects,
                    selectedPotionKey    = combat.selectedPotionKey,
                    isStarting           = combat.startingSession,
                    isQueueFull          = combat.isQueueFull,
                    repeatCount          = combat.selectedDungeonRepeatCount,
                    enemies              = combatVm.enemyMap,
                    onWeaponSlotSelected = combatVm::selectWeaponSlot,
                    onPotionSelected     = combatVm::selectPotion,
                    onRepeatCountChanged = combatVm::selectDungeonRepeatCount,
                    onStart              = { combatVm.startDungeonSession(dungeon.name) },
                    onDismiss            = { combatVm.selectDungeon(null) },
                )
            }
        }
    }

    combat.selectedBoss?.let { boss ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { combatVm.selectBoss(null) },
            sheetState       = sheetState,
            dragHandle       = { BottomSheetDefaults.DragHandle() },
        ) {
            ScaledSheetContent {
                BossInfoSheet(
                    boss                 = boss,
                    skillLevels          = combat.skillLevels,
                    equippedWeapon       = combat.equippedWeapon,
                    equippedWeapons      = combat.equippedWeapons,
                    selectedWeaponSlot   = combat.selectedWeaponSlot,
                    selectedSpell        = combat.selectedSpell,
                    availablePotions     = combat.availablePotions,
                    potionEffects        = combatVm.potionEffects,
                    selectedPotionKey    = combat.selectedPotionKey,
                    isStarting           = combat.startingSession,
                    isQueueFull          = combat.isQueueFull,
                    repeatCount          = combat.selectedBossRepeatCount,
                    fullCoinKillsLeft    = combat.bossFullCoinKillsLeft,
                    onWeaponSlotSelected = combatVm::selectWeaponSlot,
                    onPotionSelected     = combatVm::selectPotion,
                    onRepeatCountChanged = combatVm::selectBossRepeatCount,
                    onStart              = { combatVm.startBossSession(boss.id) },
                    onDismiss            = { combatVm.selectBoss(null) },
                )
            }
        }
    }

    if (combat.noFoodWarningPending) {
        AlertDialog(
            onDismissRequest = combatVm::dismissNoFoodWarning,
            title = { Text(stringResource(R.string.combat_no_food_title)) },
            text  = { Text(stringResource(R.string.combat_no_food_body)) },
            confirmButton = {
                TextButton(onClick = combatVm::confirmStartWithoutFood) {
                    Text(stringResource(R.string.combat_start_anyway))
                }
            },
            dismissButton = {
                TextButton(onClick = combatVm::dismissNoFoodWarning) {
                    Text(stringResource(AndroidR.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun TrialsRungCard(rung: TrialsRung, onFight: () -> Unit) {
    val context = LocalContext.current
    val affix = rung.dungeon.affix
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors   = CardDefaults.cardColors(
            containerColor = if (rung.unlocked) MaterialTheme.colorScheme.surfaceContainerHigh
                             else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text  = stringResource(R.string.trials_rung, rung.number),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text       = GameStrings.dungeonName(context, rung.dungeon.name),
                        style      = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (rung.marked) {
                    Text(text = "🏅", style = MaterialTheme.typography.titleLarge)
                }
            }
            if (affix != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text       = context.stringByName("hard_affix_${affix.type}_name") ?: affix.type,
                    style      = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text  = context.stringByName("hard_affix_${affix.type}_desc").orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            rung.immuneToday?.let { family ->
                Spacer(Modifier.height(4.dp))
                Text(
                    text  = stringResource(R.string.trials_today_immune, context.stringByName("trials_style_$family") ?: family),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text  = stringResource(R.string.trials_kill_target, rung.dungeon.clearKills),
                style = MaterialTheme.typography.bodySmall,
            )
            if (rung.unlocked) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (rung.clears.toFloat() / HardMode.MARK_CLEARS).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text  = if (rung.marked) stringResource(R.string.trials_mark_earned)
                                    else stringResource(R.string.trials_clears, rung.clears, HardMode.MARK_CLEARS),
                            style = MaterialTheme.typography.labelMedium,
                        )
                        if (rung.bestKills > 0) {
                            Text(
                                text  = stringResource(R.string.trials_best_kills, rung.bestKills),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Button(onClick = onFight) { Text(stringResource(R.string.trials_fight)) }
                }
            } else {
                Spacer(Modifier.height(8.dp))
                Text(
                    text  = stringResource(
                        R.string.trials_locked,
                        rung.previousKey?.let { GameStrings.dungeonName(context, it) }.orEmpty(),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TemperingTab(state: TrialsUiState, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    LazyColumn(
        modifier            = Modifier.fillMaxSize(),
        contentPadding      = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column {
                Text(
                    text  = stringResource(R.string.temper_intro, Tempering.PCT_PER_TIER, Tempering.MAX_TIER),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text  = Tempering.STONES.joinToString("   ") { "${GameStrings.itemName(context, it)} ×${state.stones[it] ?: 0}" },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        if (state.temperRows.isEmpty()) {
            item {
                Text(
                    text  = stringResource(R.string.temper_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        // Worn gear first, as its own section, so what you fight with is right at the top.
        val sections = listOf(
            R.string.temper_group_equipped to state.temperRows.filter { it.worn },
            R.string.temper_group_weapons to state.temperRows.filter { !it.worn && it.isWeapon },
            R.string.temper_group_armor to state.temperRows.filter { !it.worn && !it.isWeapon },
        )
        for ((labelRes, rows) in sections) {
            if (rows.isEmpty()) continue
            item {
                Text(
                    text       = stringResource(labelRes),
                    style      = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier   = Modifier.padding(top = 8.dp),
                )
            }
            items(rows, key = { it.key }) { row ->
                Card(
                    onClick  = { onOpen(row.key) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(GameStrings.itemName(context, row.key), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text(
                            text  = buildEquipDetail(Tempering.applyToItem(row.base, row.tier), context, showReq = false),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (row.tier > 0) TemperBadge(row.tier)
                    }
                }
            }
        }
    }
}

@Composable
private fun TemperSheet(
    row: TemperRow,
    stones: Map<String, Int>,
    socketed: String?,
    gems: Map<String, Int>,
    onTemper: () -> Unit,
    onSocket: (String?) -> Unit,
) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
        Text(GameStrings.itemName(context, row.key), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        if (row.tier > 0) TemperBadge(row.tier)
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.temper_now), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(buildEquipDetail(Tempering.applyToItem(row.base, row.tier), context, showReq = false), style = MaterialTheme.typography.bodyMedium)
        val stone = Tempering.stoneForNext(row.tier)
        if (stone == null) {
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.temper_maxed), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.socket_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                text  = socketed?.let { "💎 ${GameStrings.itemName(context, it)}: ${GameStrings.itemDesc(context, it)}" } ?: stringResource(R.string.socket_empty),
                style = MaterialTheme.typography.bodySmall,
            )
            if (socketed != null) {
                TextButton(onClick = { onSocket(null) }) { Text(stringResource(R.string.socket_remove)) }
            }
            if (gems.isEmpty()) {
                Text(stringResource(R.string.socket_no_gems), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                gems.forEach { (gem, count) ->
                    if (gem != socketed) {
                        TextButton(onClick = { onSocket(gem) }) { Text("💎 ${GameStrings.itemName(context, gem)} ×$count") }
                    }
                }
            }
        } else {
            Spacer(Modifier.height(8.dp))
            Text(
                text  = stringResource(R.string.temper_next, temperTierNumeral(row.tier + 1)),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text       = buildEquipDetail(Tempering.applyToItem(row.base, row.tier + 1), context, showReq = false),
                style      = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color      = MaterialTheme.colorScheme.tertiary,
            )
            Spacer(Modifier.height(12.dp))
            val owned = stones[stone] ?: 0
            Text(
                text  = stringResource(R.string.temper_cost, GameStrings.itemName(context, stone), owned),
                style = MaterialTheme.typography.bodySmall,
                color = if (owned > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = onTemper, enabled = owned > 0, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.temper_button))
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.socket_locked), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun AwakenedTab(state: TrialsUiState, onFight: (BossData) -> Unit, onAwaken: (AwakenedBoss) -> Unit) {
    val context = LocalContext.current
    LazyColumn(
        modifier            = Modifier.fillMaxSize(),
        contentPadding      = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                text  = stringResource(R.string.awakened_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(state.awakenedRows, key = { it.info.awakenedKey }) { row ->
            val mech = row.boss.awakened
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(row.boss.emoji, style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text       = GameStrings.bossName(context, row.boss.id),
                            style      = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier   = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text  = mech?.weakStyle?.let { stringResource(R.string.awakened_weak_to, context.stringByName("trials_style_$it") ?: it) }
                                ?: stringResource(R.string.awakened_no_weakness),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (mech != null) {
                        val lines = buildList {
                            if (mech.enrageMinute > 0) add(stringResource(R.string.awakened_mech_enrage, mech.enrageMinute))
                            if (mech.addEveryMinutes > 0) add(stringResource(R.string.awakened_mech_adds, mech.addEveryMinutes))
                            if (mech.burstEveryAttacks > 0) add(stringResource(R.string.awakened_mech_burst))
                            mech.phases.forEach { add(stringResource(R.string.awakened_mech_phase, context.stringByName("trials_style_${it.resistStyle}") ?: it.resistStyle, it.belowHpPct)) }
                        }
                        lines.forEach {
                            Text("• $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text     = stringResource(R.string.awakened_effigies, row.effigies),
                            style    = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Button(onClick = { onFight(row.boss) }, enabled = row.effigies > 0) {
                            Text(stringResource(R.string.awakened_fight))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text  = stringResource(R.string.awakened_core_line, GameStrings.itemName(context, row.info.core), row.cores),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    if (row.ownsAwakened) {
                        Text(
                            text  = "${GameStrings.itemName(context, row.info.awakenedItem)}: ${stringResource(R.string.awakened_owned)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    if (row.cores > 0) {
                        Text(
                            text  = stringResource(R.string.awakened_awaken_needs, GameStrings.itemName(context, row.info.core), GameStrings.itemName(context, row.info.baseItem)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text  = stringResource(R.string.awakened_awaken_warning),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        TextButton(onClick = { onAwaken(row.info) }, enabled = row.hasBaseItem) {
                            Text(stringResource(R.string.awakened_awaken_button))
                        }
                    }
                }
            }
        }
    }
}

