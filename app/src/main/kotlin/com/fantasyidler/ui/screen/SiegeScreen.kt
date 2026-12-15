package com.fantasyidler.ui.screen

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.fantasyidler.R
import com.fantasyidler.data.model.SiegeLoadout
import com.fantasyidler.repository.PlayerRepository
import com.fantasyidler.repository.SiegeCollectResult
import com.fantasyidler.repository.SiegeRepository
import com.fantasyidler.ui.theme.LocalTabSwipeEnabled
import com.fantasyidler.ui.viewmodel.SiegeSupplyKind
import com.fantasyidler.ui.viewmodel.SiegeSupplyUi
import com.fantasyidler.ui.viewmodel.SiegeUiState
import com.fantasyidler.ui.viewmodel.SiegeViewModel
import com.fantasyidler.util.GameStrings
import com.fantasyidler.util.formatCoins
import com.fantasyidler.util.formatDurationMs
import com.fantasyidler.util.toClockTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SiegeScreen(
    onBack: () -> Unit = {},
    onWatch: () -> Unit = {},
    onOpenBuilder: () -> Unit = {},
    onRewatch: () -> Unit = {},
    viewModel: SiegeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    AppBannerEffect(state.snackbarMessage, viewModel::snackbarConsumed)
    state.result?.let { SiegeResultDialog(it, onDismiss = viewModel::resultConsumed) }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.siege_title))
                        if (state.unlocked) Text(
                            text  = stringResource(R.string.siege_threat_line, state.threat),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) }
                },
            )
        },
    ) { innerPadding ->
        Box(Modifier.fillMaxSize().padding(innerPadding)) {
            if (state.isLoading) CircularProgressIndicator(Modifier.align(Alignment.Center))
            else SiegeTabs(state, viewModel, onWatch, onOpenBuilder, onRewatch)
        }
    }
}

@Composable
private fun SiegeTabs(state: SiegeUiState, viewModel: SiegeViewModel, onWatch: () -> Unit, onOpenBuilder: () -> Unit, onRewatch: () -> Unit) {
    val pagerState = rememberPagerState(pageCount = { 3 })
    val scope = rememberCoroutineScope()
    val titles = listOf(R.string.siege_tab_siege, R.string.siege_tab_defenses, R.string.siege_tab_history)
    Column {
        TabRow(selectedTabIndex = pagerState.currentPage) {
            titles.forEachIndexed { i, res ->
                Tab(selected = pagerState.currentPage == i, onClick = { scope.launch { pagerState.animateScrollToPage(i) } },
                    text = { Text(stringResource(res)) })
            }
        }
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize(), userScrollEnabled = LocalTabSwipeEnabled.current) { page ->
            when (page) {
                0    -> SiegeTab(state, viewModel, onWatch, onOpenBuilder)
                1    -> DefensesTab(state, viewModel)
                else -> HistoryTab(state, viewModel, onRewatch)
            }
        }
    }
}

@Composable
private fun SiegeTab(state: SiegeUiState, viewModel: SiegeViewModel, onWatch: () -> Unit, onOpenBuilder: () -> Unit) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.warband?.arrivesAt, state.session?.endsAt) {
        while (true) {
            now = System.currentTimeMillis()
            val due = state.session?.takeIf { !it.completed }?.endsAt ?: state.warband?.takeIf { state.session == null && it.pausedAt == null }?.arrivesAt
            if (due != null && now >= due) { viewModel.refresh(); delay(5_000) } else delay(1_000)
        }
    }
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!state.unlocked) {
            item(key = "locked") {
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.siege_locked_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(stringResource(R.string.siege_locked_desc), style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = onOpenBuilder) { Text(stringResource(R.string.siege_open_builder)) }
                    }
                }
            }
            item(key = "intro") { Text(stringResource(R.string.siege_intro), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            return@LazyColumn
        }
        item(key = "toggle") {
            ElevatedCard(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(stringResource(R.string.siege_toggle), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text(stringResource(R.string.siege_toggle_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = !state.siegesOff, onCheckedChange = viewModel::setSiegesOn)
                }
            }
        }
        item(key = "status") { StatusCard(state, now, viewModel, onWatch) }
        item(key = "supplies_hdr") { SectionHeader(stringResource(R.string.siege_supplies)) }
        item(key = "supplies_note") { Text(stringResource(R.string.siege_supplies_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(state.supplies, key = { "supply_${it.kind}" }) { s -> SupplyPicker(s, viewModel) }
        item(key = "garrison_hdr") { SectionHeader(stringResource(R.string.siege_garrison)) }
        item(key = "garrison") { GarrisonCard(state, viewModel) }
        item(key = "rules") {
            Text(stringResource(R.string.siege_rules_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun StatusCard(state: SiegeUiState, now: Long, viewModel: SiegeViewModel, onWatch: () -> Unit) {
    val context = LocalContext.current
    val faction = state.faction
    val factionName = faction?.let { GameStrings.siegeFactionName(context, it.id) }.orEmpty()
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val session = state.session
            val wb = state.warband
            when {
                session != null && (session.completed || now >= session.endsAt) -> {
                    Text(stringResource(R.string.siege_over_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Button(onClick = viewModel::collect, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.siege_collect)) }
                    OutlinedButton(onClick = onWatch, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.siege_watch_end)) }
                }
                session != null -> {
                    Text(stringResource(R.string.siege_underway, "${faction?.emoji.orEmpty()} $factionName"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.siege_ends_in, (session.endsAt - now).coerceAtLeast(0L).formatDurationMs(context)), style = MaterialTheme.typography.bodySmall)
                    Button(onClick = onWatch, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.siege_watch)) }
                }
                wb != null -> {
                    Text("${faction?.emoji.orEmpty()} $factionName", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.siege_warband_line, wb.threat, state.waves, state.waveSize), style = MaterialTheme.typography.bodyMedium)
                    if (wb.warlord && faction != null) Text(
                        text  = stringResource(R.string.siege_warlord_leads, "${state.let { viewModel.data.warlords[faction.warlord]?.emoji.orEmpty() }} ${GameStrings.siegeWarlordName(context, faction.warlord)}"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.tertiary,
                        fontWeight = FontWeight.Bold,
                    )
                    state.weakPoint?.let { Text(stringResource(R.string.siege_weak_point, siegeStyleWord(context, it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                    when {
                        state.onElderIsle || wb.pausedAt != null -> Text(stringResource(R.string.siege_paused_isle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else -> {
                            val left = stringResource(R.string.siege_arrives_in, (wb.arrivesAt - now).coerceAtLeast(0L).formatDurationMs(context))
                            Text(if (state.showEndTime) "$left (${wb.arrivesAt.toClockTime(context)})" else left, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Button(onClick = viewModel::meetNow, enabled = !state.onElderIsle, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.siege_meet_now)) }
                }
                state.siegesOff -> Text(stringResource(R.string.siege_off_note), style = MaterialTheme.typography.bodyMedium)
                else -> Text(stringResource(R.string.siege_no_warband_note), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private fun supplyTitle(kind: SiegeSupplyKind): Int = when (kind) {
    SiegeSupplyKind.ARROWS -> R.string.siege_supply_arrows
    SiegeSupplyKind.RUNES  -> R.string.siege_supply_runes
    SiegeSupplyKind.LOGS   -> R.string.siege_supply_logs
    SiegeSupplyKind.SPIKES -> R.string.siege_supply_spikes
    SiegeSupplyKind.FOOD   -> R.string.siege_supply_food
    SiegeSupplyKind.REPAIR -> R.string.siege_supply_repair
}

private fun supplyNeeds(kind: SiegeSupplyKind): Int = when (kind) {
    SiegeSupplyKind.ARROWS -> R.string.siege_supply_needs_archer
    SiegeSupplyKind.RUNES  -> R.string.siege_supply_needs_mage
    SiegeSupplyKind.LOGS   -> R.string.siege_supply_needs_cauldron
    SiegeSupplyKind.SPIKES -> R.string.siege_supply_needs_pit
    else                   -> R.string.siege_defense_not_built
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SupplyPicker(s: SiegeSupplyUi, viewModel: SiegeViewModel) {
    val context = LocalContext.current
    fun optionName(key: String) = s.options.firstOrNull { it.key == key }?.label?.let { "${GameStrings.itemName(context, key)} ($it)" }
        ?: GameStrings.itemName(context, key)
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(supplyTitle(s.kind)), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            if (!s.available) {
                Text(stringResource(supplyNeeds(s.kind)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            var expanded by remember { mutableStateOf(false) }
            val current = when (s.choice) {
                null              -> stringResource(R.string.siege_supply_none)
                SiegeLoadout.BEST -> stringResource(R.string.siege_supply_best)
                else              -> optionName(s.choice)
            }
            ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                OutlinedTextField(
                    value         = current,
                    onValueChange = {},
                    readOnly      = true,
                    singleLine    = true,
                    trailingIcon  = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                    colors        = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
                    modifier      = Modifier.menuAnchor().fillMaxWidth(),
                )
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.siege_supply_best)) }, onClick = { viewModel.setSupply(s.kind, SiegeLoadout.BEST); expanded = false })
                    DropdownMenuItem(text = { Text(stringResource(R.string.siege_supply_none)) }, onClick = { viewModel.setSupply(s.kind, null); expanded = false })
                    for (o in s.options) DropdownMenuItem(
                        text    = { Text("${optionName(o.key)}  ${"%,d".format(o.owned)}") },
                        enabled = o.usable,
                        onClick = { viewModel.setSupply(s.kind, o.key); expanded = false },
                    )
                }
            }
            Text(
                text  = s.resolved?.let { stringResource(R.string.siege_supply_will_use, optionName(it), "%,d".format(s.resolvedCount)) }
                    ?: stringResource(R.string.siege_supply_nothing),
                style = MaterialTheme.typography.bodySmall,
                color = if (s.resolved != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GarrisonCard(state: SiegeUiState, viewModel: SiegeViewModel) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (g in state.garrison) Text("${g.emoji} ${g.name}  ${stringResource(R.string.siege_hp, g.hp)}", style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.siege_garrison_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.siege_guard_pet), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            var expanded by remember { mutableStateOf(false) }
            val chosen = state.pets.firstOrNull { it.first == state.guardPet }?.second ?: stringResource(R.string.siege_supply_none)
            ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                OutlinedTextField(
                    value = chosen, onValueChange = {}, readOnly = true, singleLine = true,
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                    colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
                    modifier = Modifier.menuAnchor().fillMaxWidth(),
                )
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.siege_supply_none)) }, onClick = { viewModel.setGuardPet(null); expanded = false })
                    for ((id, label) in state.pets) DropdownMenuItem(text = { Text(label) }, onClick = { viewModel.setGuardPet(id); expanded = false })
                }
            }
        }
    }
}

@Composable
private fun DefensesTab(state: SiegeUiState, viewModel: SiegeViewModel) {
    val context = LocalContext.current
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(stringResource(R.string.siege_defenses_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(SiegeRepository.DEFENSES, key = { it }) { key ->
            BuildingUpgradeCard(
                buildingKey           = key,
                currentTier           = state.defenseTiers[key] ?: 0,
                buildingDef           = viewModel.gameData.townBuildings[key],
                townRepository        = viewModel.townRepo,
                constructionLevel     = state.constructionLevel,
                extraDiscountPerMille = state.extraDiscountPerMille,
                coins                 = state.coins,
                inventory             = state.inventory,
                onUpgrade             = { viewModel.upgrade(key) },
                bonusText             = { tier -> siegeDefenseText(context, key, tier, viewModel.data) },
            )
        }
    }
}

@Composable
private fun HistoryTab(state: SiegeUiState, viewModel: SiegeViewModel, onRewatch: () -> Unit) {
    val context = LocalContext.current
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.siege_record, state.wins, state.losses), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    Text(stringResource(R.string.siege_best_threat, state.bestThreat), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.siege_warlords_slain, state.warlordsSlain), style = MaterialTheme.typography.bodyMedium)
                    SiegeRepository.TITLES.firstOrNull { state.bestThreat < it.first }?.let { (threat, _) ->
                        Text(stringResource(R.string.siege_next_title, threat), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    if (state.canRewatch) {
                        Spacer(Modifier.height(4.dp))
                        OutlinedButton(onClick = onRewatch, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.siege_rewatch)) }
                    }
                }
            }
        }
        if (state.history.isEmpty()) item {
            Text(stringResource(R.string.siege_history_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(state.history, key = { "${it.at}_${it.threat}" }) { r ->
            val faction = viewModel.data.factions.firstOrNull { it.id == r.factionId }
            Text(
                text  = stringResource(
                    if (r.held) R.string.siege_history_held else R.string.siege_history_breached,
                    "${faction?.emoji.orEmpty()} ${GameStrings.siegeFactionName(context, r.factionId)}", r.threat, r.kills,
                ) + if (r.warlord) "  ⚔️" else "",
                style = MaterialTheme.typography.bodyMedium,
                color = if (r.held) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            )
        }
    }
}

/** The collect screen for a siege: how it went, the chest, the loot, the new threat level. */
@Composable
fun SiegeResultDialog(result: SiegeCollectResult, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val o = result.outcome
    AlertDialog(
        onDismissRequest = onDismiss,
        title            = { Text(stringResource(if (result.held) R.string.siege_result_held else R.string.siege_result_breached)) },
        text             = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.siege_result_summary, GameStrings.siegeFactionName(context, result.factionId), result.threat, o.kills, o.wavesCleared, o.waves),
                    style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.siege_result_wall, o.wallLeft, o.wallMax), style = MaterialTheme.typography.bodySmall)
                if (o.warlordSlain) Text(stringResource(R.string.siege_result_warlord), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.tertiary)
                if (result.guardianFirst) Text(stringResource(R.string.siege_result_guardian), style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.tertiary)
                else if (result.guardianPieces.isNotEmpty()) Text(
                    text  = stringResource(R.string.siege_result_guardian_replaced, result.guardianPieces.joinToString(", ") { GameStrings.itemName(context, it) }),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
                result.petDrop?.takeIf { it != PlayerRepository.PetDrop.DUPLICATE }?.let { drop ->
                    val name = GameStrings.petName(context, o.petDrop.orEmpty())
                    Text(stringResource(R.string.home_found_pet, if (drop == PlayerRepository.PetDrop.ASCENDED) stringResource(R.string.pet_drop_ascended, name) else name),
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.tertiary)
                }
                if (result.lootHalved) Text(stringResource(R.string.siege_result_halved), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                if (result.coins > 0 || result.loot.isNotEmpty() || o.chestItems.isNotEmpty()) {
                    Text(stringResource(R.string.siege_result_loot), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    if (result.coins > 0) Text(stringResource(R.string.pet_arena_results_coins, result.coins.formatCoins()), style = MaterialTheme.typography.bodyMedium)
                    val all = (result.loot - "coins").toMutableMap()
                    for ((k, q) in o.chestItems) all[k] = (all[k] ?: 0) + q
                    for ((key, qty) in all.entries.sortedByDescending { it.value }) Text("${"%,d".format(qty)} ${GameStrings.itemName(context, key)}", style = MaterialTheme.typography.bodyMedium)
                }
                if (o.used.isNotEmpty()) {
                    Text(stringResource(R.string.siege_result_used), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(o.used.entries.joinToString(", ") { (k, q) -> "${"%,d".format(q)} ${GameStrings.itemName(context, k)}" }, style = MaterialTheme.typography.bodySmall)
                }
                if (result.held) Text(
                    text  = stringResource(R.string.siege_result_climb, o.wallLeft * 100 / o.wallMax.coerceAtLeast(1), SiegeRepository.threatGain(o)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(stringResource(R.string.siege_result_threat, result.newThreat), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            }
        },
        confirmButton    = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_close)) } },
    )
}
