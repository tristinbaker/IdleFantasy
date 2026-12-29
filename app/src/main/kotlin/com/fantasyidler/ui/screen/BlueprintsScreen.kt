package com.fantasyidler.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.fantasyidler.R
import com.fantasyidler.data.model.Blueprint
import com.fantasyidler.data.model.BlueprintIssue
import com.fantasyidler.data.model.BlueprintRun
import com.fantasyidler.data.model.BlueprintStep
import com.fantasyidler.data.model.Blueprints
import com.fantasyidler.data.model.Skills
import com.fantasyidler.ui.screen.skills.MiningSheet
import com.fantasyidler.ui.screen.skills.WoodcuttingSheet
import com.fantasyidler.ui.screen.skills.FishingSheet
import com.fantasyidler.ui.screen.skills.CraftSkillSheet
import com.fantasyidler.ui.viewmodel.CraftingViewModel
import com.fantasyidler.ui.screen.skills.SkillCard
import com.fantasyidler.ui.screen.skills.SkillLevelTile
import com.fantasyidler.ui.screen.skills.SkillSheetHeader
import com.fantasyidler.ui.components.rowPosition
import com.fantasyidler.ui.viewmodel.BlueprintViewModel
import com.fantasyidler.ui.viewmodel.BlueprintsUiState
import com.fantasyidler.util.GameStrings
import com.fantasyidler.util.formatCoins
import com.fantasyidler.util.formatDurationMs

/** A worker's blueprints, opened from the worker screen. The player's own live in a Skills tab. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlueprintsScreen(
    onBack: () -> Unit,
    viewModel: BlueprintViewModel = hiltViewModel(),
) {
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.blueprints_worker_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
    ) { padding ->
        BlueprintsContent(viewModel = viewModel, modifier = Modifier.padding(padding))
    }
}

/** List, editor and run sheet; the Skills tab and the worker screen both host it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlueprintsContent(
    modifier: Modifier = Modifier,
    viewModel: BlueprintViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    AppBannerEffect(state.snackbarMessage, viewModel::snackbarConsumed)

    var editing by remember { mutableStateOf<Blueprint?>(null) }
    var running by remember { mutableStateOf<Blueprint?>(null) }
    BackHandler(enabled = editing != null) { editing = null }

    if (state.isLoading) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val draft = editing
    if (draft != null) {
        BlueprintEditor(
            draft     = draft,
            isNew     = !viewModel.isSaved(draft.id),
            viewModel = viewModel,
            onChange  = { editing = it },
            onSave    = { viewModel.save(it) { editing = null } },
            onClose   = { editing = null },
            modifier  = modifier,
        )
    } else {
        BlueprintList(
            state     = state,
            viewModel = viewModel,
            onNew     = { editing = viewModel.newDraft() },
            onEdit    = { editing = it },
            onRun     = { running = it },
            onCopy    = { editing = viewModel.copyOf(it) },
            onImport  = { editing = it },
            modifier  = modifier,
        )
    }

    running?.let { bp ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            modifier         = Modifier.statusBarsPadding(),
            sheetState       = sheetState,
            onDismissRequest = { running = null },
        ) {
            BlueprintRunSheet(
                blueprint = bp,
                state     = state,
                viewModel = viewModel,
                onStart   = { target, stock -> viewModel.run(bp, target, stock) { running = null } },
            )
        }
    }
}

/** Entry row on the Skills tab and the worker screen. */
@Composable
internal fun BlueprintsEntryRow(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick),
        colors   = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(stringResource(R.string.blueprints_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                text  = stringResource(R.string.blueprints_entry_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// List
// ---------------------------------------------------------------------------

@Composable
private fun BlueprintList(
    state: BlueprintsUiState,
    viewModel: BlueprintViewModel,
    onNew: () -> Unit,
    onEdit: (Blueprint) -> Unit,
    onRun: (Blueprint) -> Unit,
    onCopy: (Blueprint) -> Unit,
    onImport: (Blueprint) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var deleting by remember { mutableStateOf<Blueprint?>(null) }
    var importing by remember { mutableStateOf(false) }
    var cancelling by remember { mutableStateOf<BlueprintRun?>(null) }

    LazyColumn(
        modifier            = modifier.fillMaxSize(),
        contentPadding      = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "intro") {
            Text(
                text  = stringResource(R.string.blueprints_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!state.hasWorker) {
            item(key = "no_worker") {
                Text(stringResource(R.string.blueprints_no_worker), color = MaterialTheme.colorScheme.error)
            }
        }
        state.activeRun?.let { run ->
            item(key = "active_run") {
                BlueprintRunCard(
                    run       = run,
                    viewModel = viewModel,
                    onResume  = { viewModel.resume(run.id) },
                    onCancel  = { cancelling = run },
                )
            }
        }
        items(state.finishedRunNames, key = { "done_$it" }) { name ->
            Text(
                text  = stringResource(R.string.blueprint_finished_collect, name),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        items(state.blueprints, key = { it.id }) { bp ->
            val finalOutput = bp.steps.lastOrNull()?.let { viewModel.outputOf(it) }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(bp.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        text  = stringResource(
                            R.string.blueprints_steps_count,
                            bp.steps.size,
                            finalOutput?.let { GameStrings.itemName(context, it) } ?: "",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onRun(bp) }, enabled = state.hasWorker) { Text(stringResource(R.string.blueprints_run)) }
                        OutlinedButton(onClick = { onEdit(bp) }) { Text(stringResource(R.string.blueprints_edit)) }
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.blueprint_more))
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text    = { Text(stringResource(R.string.blueprints_copy)) },
                                    onClick = { menu = false; onCopy(bp) },
                                )
                                DropdownMenuItem(
                                    text    = { Text(stringResource(R.string.blueprints_share)) },
                                    onClick = {
                                        menu = false
                                        clipboard.setText(AnnotatedString(viewModel.shareCode(bp)))
                                        viewModel.notifyShared()
                                    },
                                )
                                DropdownMenuItem(
                                    text    = { Text(stringResource(R.string.blueprints_delete)) },
                                    onClick = { menu = false; deleting = bp },
                                )
                            }
                        }
                    }
                }
            }
        }
        if (state.blueprints.isEmpty()) {
            item(key = "empty") {
                Text(
                    text  = stringResource(R.string.blueprints_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item(key = "new") {
            Button(onClick = onNew, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.blueprints_new, Blueprints.CREATE_COST.formatCoins()))
            }
        }
        item(key = "import") {
            OutlinedButton(onClick = { importing = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.blueprints_import))
            }
        }
    }

    if (importing) {
        var code by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { importing = false },
            title            = { Text(stringResource(R.string.blueprints_import)) },
            text             = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.blueprint_import_hint), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value         = code,
                        onValueChange = { code = it },
                        maxLines      = 4,
                        modifier      = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton    = {
                TextButton(onClick = {
                    viewModel.importCode(code)?.let { importing = false; onImport(it) }
                }, enabled = code.isNotBlank()) { Text(stringResource(R.string.blueprint_import_open)) }
            },
            dismissButton    = { TextButton(onClick = { importing = false }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }

    deleting?.let { bp ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title            = { Text(stringResource(R.string.blueprints_delete_confirm, bp.name)) },
            confirmButton    = {
                TextButton(onClick = { viewModel.delete(bp.id); deleting = null }) { Text(stringResource(R.string.blueprints_delete)) }
            },
            dismissButton    = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
    cancelling?.let { run ->
        AlertDialog(
            onDismissRequest = { cancelling = null },
            title            = { Text(stringResource(R.string.blueprint_cancel)) },
            text             = { Text(stringResource(R.string.blueprint_cancel_confirm, run.name, Blueprints.RUN_COST.formatCoins())) },
            confirmButton    = {
                TextButton(onClick = { viewModel.cancel(run.id); cancelling = null }) { Text(stringResource(R.string.blueprint_cancel)) }
            },
            dismissButton    = { TextButton(onClick = { cancelling = null }) { Text(stringResource(R.string.btn_close)) } },
        )
    }
}

/** The active run: current step, any pause reason, and Resume / Cancel. Shared with Home. */
@Composable
internal fun BlueprintRunCard(
    run: BlueprintRun,
    viewModel: BlueprintViewModel? = null,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    stepLabel: (BlueprintStep) -> String? = { null },
) {
    val context = LocalContext.current
    val step = run.steps.getOrNull(run.stepIndex)
    val stepName = step?.let { s ->
        stepLabel(s) ?: viewModel?.outputOf(s)?.let { GameStrings.itemName(context, it) } ?: s.activityKey
    }
    val paused = run.status == BlueprintRun.STATUS_PAUSED
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors   = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text       = stringResource(R.string.blueprint_active_title, run.name),
                style      = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (step != null && stepName != null) {
                Text(
                    stringResource(
                        R.string.blueprint_active_step,
                        run.stepIndex + 1,
                        run.steps.size,
                        GameStrings.skillName(context, step.skill),
                        stepName,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (paused) {
                Text(
                    text  = blueprintPauseText(run),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (paused) Button(onClick = onResume) { Text(stringResource(R.string.blueprint_resume)) }
                OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.blueprint_cancel)) }
            }
        }
    }
}

@Composable
internal fun blueprintPauseText(run: BlueprintRun): String {
    val context = LocalContext.current
    val detail = run.pauseDetail
    return when (run.pauseReason) {
        BlueprintRun.PAUSE_LEVEL    -> stringResource(R.string.blueprint_pause_level, detail?.let { GameStrings.skillName(context, it) } ?: "")
        BlueprintRun.PAUSE_STOCK    -> stringResource(R.string.blueprint_pause_stock, detail?.let { GameStrings.itemName(context, it) } ?: "")
        BlueprintRun.PAUSE_LOCATION -> stringResource(if (run.isElder) R.string.blueprint_pause_location_isle else R.string.blueprint_pause_location_mainland)
        else                        -> stringResource(R.string.blueprint_pause_unavailable)
    }
}

// ---------------------------------------------------------------------------
// Editor
// ---------------------------------------------------------------------------

@Composable
private fun BlueprintEditor(
    draft: Blueprint,
    isNew: Boolean,
    viewModel: BlueprintViewModel,
    onChange: (Blueprint) -> Unit,
    onSave: (Blueprint) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val issues = viewModel.issues(draft)
    var pickingSkill by remember { mutableStateOf(false) }
    var pickingActivityFor by remember { mutableStateOf<String?>(null) }

    fun moveStep(from: Int, to: Int) {
        if (to !in draft.steps.indices) return
        val steps = draft.steps.toMutableList()
        steps.add(to, steps.removeAt(from))
        onChange(draft.copy(steps = steps))
    }

    LazyColumn(
        modifier            = modifier.fillMaxSize(),
        contentPadding      = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "name") {
            OutlinedTextField(
                value         = draft.name,
                onValueChange = { onChange(draft.copy(name = it.take(Blueprints.MAX_NAME_LENGTH))) },
                label         = { Text(stringResource(R.string.blueprint_name_label)) },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth(),
            )
        }
        item(key = "steps_hint") {
            Text(
                text  = stringResource(R.string.blueprint_steps_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        itemsIndexed(draft.steps, key = { i, s -> "step_${i}_${s.skill}_${s.activityKey}" }) { index, step ->
            val output = viewModel.outputOf(step)
            val stepIssues = issues.filter {
                when (it) {
                    is BlueprintIssue.MissingInput    -> it.stepIndex == index
                    is BlueprintIssue.DuplicateOutput -> it.stepIndex == index
                    is BlueprintIssue.UnknownActivity -> it.stepIndex == index
                    else                              -> false
                }
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text     = "${index + 1}. " + stringResource(
                                R.string.blueprint_step_line,
                                GameStrings.skillName(context, step.skill),
                                output?.let { GameStrings.itemName(context, it) } ?: step.activityKey,
                            ),
                            style    = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { moveStep(index, index - 1) }, enabled = index > 0) {
                            Icon(Icons.Filled.KeyboardArrowUp, contentDescription = stringResource(R.string.blueprint_move_up))
                        }
                        IconButton(onClick = { moveStep(index, index + 1) }, enabled = index < draft.steps.lastIndex) {
                            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.blueprint_move_down))
                        }
                        IconButton(onClick = { onChange(draft.copy(steps = draft.steps.filterIndexed { i, _ -> i != index })) }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.blueprint_remove_step))
                        }
                    }
                    if (step.skill in Blueprints.CATALYST_SKILLS) {
                        var ashMenu by remember { mutableStateOf(false) }
                        Box {
                            TextButton(onClick = { ashMenu = true }) {
                                Text(stringResource(
                                    R.string.blueprint_catalyst_label,
                                    step.catalyst?.let { GameStrings.itemName(context, it) } ?: stringResource(R.string.catalyst_none),
                                ))
                            }
                            DropdownMenu(expanded = ashMenu, onDismissRequest = { ashMenu = false }) {
                                (listOf<String?>(null) + Blueprints.ASHES).forEach { ash ->
                                    DropdownMenuItem(
                                        text    = { Text(ash?.let { GameStrings.itemName(context, it) } ?: stringResource(R.string.catalyst_none)) },
                                        onClick = {
                                            ashMenu = false
                                            onChange(draft.copy(steps = draft.steps.mapIndexed { i, s -> if (i == index) s.copy(catalyst = ash) else s }))
                                        },
                                    )
                                }
                            }
                        }
                    }
                    if (viewModel.isIsleStep(step)) {
                        Text(
                            text  = stringResource(R.string.blueprint_isle_step),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    for (issue in stepIssues) {
                        when (issue) {
                            is BlueprintIssue.MissingInput -> Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text     = stringResource(R.string.blueprint_issue_missing, GameStrings.itemName(context, issue.item)),
                                    style    = MaterialTheme.typography.bodySmall,
                                    color    = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { onChange(draft.copy(fromStock = draft.fromStock + issue.item)) }) {
                                    Text(stringResource(R.string.blueprint_from_stock))
                                }
                            }
                            is BlueprintIssue.DuplicateOutput -> Text(
                                text  = stringResource(R.string.blueprint_issue_duplicate, GameStrings.itemName(context, issue.item)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            else -> Text(
                                text  = stringResource(R.string.blueprint_issue_unknown),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
        if (draft.fromStock.isNotEmpty()) {
            item(key = "from_stock") {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.blueprint_from_stock_title), style = MaterialTheme.typography.titleSmall)
                    for (item in draft.fromStock.sorted()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = true, onCheckedChange = { onChange(draft.copy(fromStock = draft.fromStock - item)) })
                            Text(GameStrings.itemName(context, item))
                        }
                    }
                }
            }
        }
        item(key = "add") {
            OutlinedButton(onClick = { pickingSkill = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.blueprint_add_step))
            }
        }
        if (draft.steps.isEmpty()) {
            item(key = "empty_hint") {
                Text(stringResource(R.string.blueprint_issue_empty), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item(key = "save") {
            Button(
                onClick  = { onSave(draft) },
                enabled  = issues.isEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (isNew) stringResource(R.string.blueprint_save_cost, Blueprints.CREATE_COST.formatCoins())
                    else stringResource(R.string.blueprint_save)
                )
            }
        }
        item(key = "close") {
            TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.btn_cancel)) }
        }
    }

    if (pickingSkill) {
        AlertDialog(
            onDismissRequest = { pickingSkill = false },
            title            = { Text(stringResource(R.string.blueprint_pick_skill)) },
            text             = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(Blueprints.GATHERING_SKILLS.toList() + Blueprints.CRAFTING_SKILLS.toList()) { skill ->
                        Text(
                            text     = GameStrings.skillName(context, skill),
                            style    = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { pickingSkill = false; pickingActivityFor = skill }
                                .padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { pickingSkill = false }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
    pickingActivityFor?.let { skill ->
        BlueprintActivityPicker(
            skill     = skill,
            viewModel = viewModel,
            onPick    = { key ->
                pickingActivityFor = null
                onChange(draft.copy(steps = draft.steps + BlueprintStep(skill, key)))
            },
            onDismiss = { pickingActivityFor = null },
        )
    }
}

/**
 * The skill's own activity page, in pick mode: gathering spots and recipes with the same rows
 * and filters as the Skills tab; tapping one adds it as a step.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BlueprintActivityPicker(
    skill: String,
    viewModel: BlueprintViewModel,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        modifier         = Modifier.statusBarsPadding(),
        sheetState       = sheetState,
        onDismissRequest = onDismiss,
    ) {
        when (skill) {
            Skills.MINING -> MiningSheet(
                ores = viewModel.ores(), isStarting = false, hasActiveSession = false, isQueueFull = false,
                sessionDurationMs = 0L, onSelect = onPick,
            )
            Skills.WOODCUTTING -> WoodcuttingSheet(
                trees = viewModel.trees(), isStarting = false, hasActiveSession = false, isQueueFull = false,
                sessionDurationMs = 0L, onSelect = onPick,
            )
            Skills.FISHING -> FishingSheet(
                fish = viewModel.fish(), isStarting = false, hasActiveSession = false, isQueueFull = false,
                sessionDurationMs = 0L, onSelect = onPick,
            )
            Skills.FIREMAKING, Skills.RUNECRAFTING -> {
                val activities = remember(skill) { viewModel.activities(skill) }
                Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                    SkillSheetHeader(description = GameStrings.skillDesc(context, skill), skill = skill)
                    activities.forEachIndexed { index, activity ->
                        SkillCard(onClick = { onPick(activity.activityKey) }, position = rowPosition(index, activities.size)) {
                            SkillLevelTile(activity.levelRequired, unlocked = true)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text       = GameStrings.itemName(context, activity.output),
                                style      = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier   = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
            else -> {
                val craftingViewModel: CraftingViewModel = hiltViewModel()
                val craftState by craftingViewModel.uiState.collectAsState()
                CraftSkillSheet(
                    skillName         = skill,
                    craftState        = craftState,
                    craftingViewModel = craftingViewModel,
                    hasActiveSession  = false,
                    sessionDurationMs = 0L,
                    context           = context,
                    onDismiss         = onDismiss,
                    onPick            = { recipe -> onPick(recipe.key) },
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Run sheet
// ---------------------------------------------------------------------------

@Composable
private fun BlueprintRunSheet(
    blueprint: Blueprint,
    state: BlueprintsUiState,
    viewModel: BlueprintViewModel,
    onStart: (Int, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val finalOutput = blueprint.steps.lastOrNull()?.let { viewModel.outputOf(it) }
    val finalName = finalOutput?.let { GameStrings.itemName(context, it) } ?: blueprint.name
    var qtyText by remember { mutableStateOf("1") }
    var useStock by remember { mutableStateOf(true) }
    val target = qtyText.toIntOrNull()?.coerceAtLeast(0) ?: 0
    val preview = remember(blueprint, target, useStock, state.player) { viewModel.preview(blueprint, target, useStock) }

    Column(
        modifier            = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(R.string.blueprint_run_title, blueprint.name), style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value           = qtyText,
            onValueChange   = { qtyText = it.filter(Char::isDigit).take(7) },
            label           = { Text(stringResource(R.string.blueprint_run_quantity, finalName)) },
            singleLine      = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier        = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.blueprint_use_stock), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.blueprint_use_stock_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(checked = useStock, onCheckedChange = { useStock = it })
        }
        HorizontalDivider()
        if (preview != null && preview.stepUnits.isNotEmpty()) {
            blueprint.steps.forEachIndexed { i, step ->
                val name = viewModel.outputOf(step)?.let { GameStrings.itemName(context, it) } ?: step.activityKey
                val skill = GameStrings.skillName(context, step.skill)
                val units = preview.stepUnits.getOrElse(i) { 0 }
                val runs = preview.stepRuns.getOrElse(i) { 0 }
                val time = preview.stepMs.getOrElse(i) { 0L }.formatDurationMs(context)
                val extras = preview.stepExtras.getOrNull(i).orEmpty()
                val made = extras.entries.fold(name) { acc, (gem, n) ->
                    stringResource(R.string.blueprint_plan_and, acc, n, GameStrings.itemName(context, gem))
                }
                Text(
                    text  = when {
                        units == 0 && extras.isEmpty()       -> stringResource(R.string.blueprint_run_plan_skip, skill, name)
                        step.skill in Blueprints.GATHERING_SKILLS -> stringResource(R.string.blueprint_run_plan_gather, skill, units, made, runs, time)
                        else                                 -> stringResource(R.string.blueprint_run_plan_craft, skill, units, name, runs, time)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text(
                text       = stringResource(R.string.blueprint_run_estimate, preview.totalMs.formatDurationMs(context)),
                style      = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text  = stringResource(R.string.blueprint_run_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (preview?.wrongPlace == true) {
            Text(stringResource(R.string.blueprint_run_wrong_place), color = MaterialTheme.colorScheme.error)
        }
        Button(
            onClick  = { onStart(target, useStock) },
            enabled  = target > 0 && preview != null && preview.issues.isEmpty() && !preview.wrongPlace && state.coins >= Blueprints.RUN_COST,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.blueprint_run_start, Blueprints.RUN_COST.formatCoins()))
        }
    }
}

