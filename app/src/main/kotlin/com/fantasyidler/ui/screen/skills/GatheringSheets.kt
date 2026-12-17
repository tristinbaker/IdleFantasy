package com.fantasyidler.ui.screen.skills


import androidx.compose.foundation.clickable
import com.fantasyidler.ui.screen.AppBannerCenter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fantasyidler.R
import com.fantasyidler.ui.components.rowPosition
import com.fantasyidler.data.json.FishData
import com.fantasyidler.data.json.OreData
import com.fantasyidler.data.json.TreeData
import com.fantasyidler.data.model.Skills
import com.fantasyidler.simulator.SkillSimulator
import com.fantasyidler.simulator.XpTable
import com.fantasyidler.util.GameStrings
import com.fantasyidler.util.formatXp
import com.fantasyidler.ui.viewmodel.QuestIndicator


@Composable
internal fun MiningSheet(
    guildDailyButton: (@Composable () -> Unit)? = null,
    ores: Map<String, OreData>,
    isStarting: Boolean,
    hasActiveSession: Boolean,
    isQueueFull: Boolean,
    sessionDurationMs: Long,
    currentXp: Long = 0L,
    efficiency: Float = 1f,
    petBoostPct: Int = 0,
    xpBonusMult: Float = 1f,
    activeQuests: Map<String, List<QuestIndicator>> = emptyMap(),
    inventory: Map<String, Int> = emptyMap(),
    onSelect: (String) -> Unit,
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    Column() {
        SkillSheetHeader(
            description = stringResource(R.string.skill_mining_desc),
            chips       = listOfNotNull(
                if (sessionDurationMs > 0) stringResource(R.string.skills_session_duration, sessionDurationMs / 60_000) else null,
                if (sessionDurationMs > 0) stringResource(R.string.skill_mining_qty_estimate, SkillSimulator.estimateGatheringQty(efficiency)) else null,
            ),
        )
        guildDailyButton?.invoke()
        Spacer(Modifier.height(4.dp))
        Column(Modifier.verticalScroll(scrollState, flingBehavior = rememberTapFriendlyFlingBehavior())) {
            val rows = ores.entries.sortedBy { it.value.levelRequired }
            rows.forEachIndexed { index, (key, ore) ->
                    val xpGain = (SkillSimulator.estimateGatheringXp(ore.xpPerOre, efficiency * xpBonusMult) * (1 + petBoostPct / 100.0)).toLong()
                    ActivityRow(
                        name             = GameStrings.itemName(context, key),
                        levelRequired    = ore.levelRequired,
                        xpEach           = ore.xpPerOre.toString(),
                        projectedLabel   = projectedXpLabel(currentXp, xpGain),
                        isStarting       = isStarting,
                        hasActiveSession = hasActiveSession,
                        isQueueFull      = isQueueFull,
                        questIndicators  = activeQuests["${Skills.MINING}:$key"] ?: emptyList(),
                        queuedCount      = LocalQueuedActivities.current.count(Skills.MINING, key),
                        ownedQty         = inventory[key] ?: 0,
                        position         = rowPosition(index, rows.size),
                        onClick          = { onSelect(key) },
                    )
                }
        }
    }
}

@Composable
internal fun WoodcuttingSheet(
    guildDailyButton: (@Composable () -> Unit)? = null,
    trees: Map<String, TreeData>,
    isStarting: Boolean,
    hasActiveSession: Boolean,
    isQueueFull: Boolean,
    sessionDurationMs: Long,
    currentXp: Long = 0L,
    efficiency: Float = 1f,
    petBoostPct: Int = 0,
    xpBonusMult: Float = 1f,
    activeQuests: Map<String, List<QuestIndicator>> = emptyMap(),
    inventory: Map<String, Int> = emptyMap(),
    onSelect: (String) -> Unit,
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    Column {
        SkillSheetHeader(
            description = stringResource(R.string.skill_woodcutting_desc),
            chips       = listOfNotNull(if (sessionDurationMs > 0) stringResource(R.string.skills_session_duration, sessionDurationMs / 60_000) else null),
        )
        guildDailyButton?.invoke()
        Spacer(Modifier.height(4.dp))
        Column(Modifier.verticalScroll(scrollState, flingBehavior = rememberTapFriendlyFlingBehavior())) {
            val rows = trees.entries.sortedBy { it.value.levelRequired }
            rows.forEachIndexed { index, (key, tree) ->
                    val xpGain = (SkillSimulator.estimateGatheringXp(tree.xpPerLog, efficiency * xpBonusMult) * (1 + petBoostPct / 100.0)).toLong()
                    ActivityRow(
                        name             = GameStrings.itemName(context, tree.logName),
                        levelRequired    = tree.levelRequired,
                        xpEach           = tree.xpPerLog.toString(),
                        projectedLabel   = projectedXpLabel(currentXp, xpGain),
                        isStarting       = isStarting,
                        hasActiveSession = hasActiveSession,
                        isQueueFull      = isQueueFull,
                        questIndicators  = activeQuests["${Skills.WOODCUTTING}:${tree.logName}"] ?: emptyList(),
                        queuedCount      = LocalQueuedActivities.current.count(Skills.WOODCUTTING, key),
                        ownedQty         = inventory[tree.logName] ?: 0,
                        position         = rowPosition(index, rows.size),
                        onClick          = { onSelect(key) },
                    )
                }
        }
    }
}

@Composable
internal fun FishingSheet(
    guildDailyButton: (@Composable () -> Unit)? = null,
    fish: Map<String, FishData>,
    isStarting: Boolean,
    hasActiveSession: Boolean,
    isQueueFull: Boolean,
    sessionDurationMs: Long,
    currentXp: Long = 0L,
    efficiency: Float = 1f,
    petBoostPct: Int = 0,
    xpBonusMult: Float = 1f,
    activeQuests: Map<String, List<QuestIndicator>> = emptyMap(),
    inventory: Map<String, Int> = emptyMap(),
    onSelect: (String) -> Unit,
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    Column {
        SkillSheetHeader(
            description = stringResource(R.string.skill_fishing_desc),
            chips       = listOfNotNull(if (sessionDurationMs > 0) stringResource(R.string.skills_session_duration, sessionDurationMs / 60_000) else null),
        )
        guildDailyButton?.invoke()
        Spacer(Modifier.height(4.dp))
        Column(Modifier.verticalScroll(scrollState, flingBehavior = rememberTapFriendlyFlingBehavior())) {
            val rows = fish.entries.sortedBy { it.value.levelRequired }
            rows.forEachIndexed { index, (key, f) ->
                    val xpGain = (SkillSimulator.estimateGatheringXp(f.xpPerCatch, efficiency * xpBonusMult) * (1 + petBoostPct / 100.0)).toLong()
                    ActivityRow(
                        name             = GameStrings.itemName(context, key),
                        levelRequired    = f.levelRequired,
                        xpEach           = f.xpPerCatch.toString(),
                        projectedLabel   = projectedXpLabel(currentXp, xpGain),
                        isStarting       = isStarting,
                        hasActiveSession = hasActiveSession,
                        isQueueFull      = isQueueFull,
                        questIndicators  = activeQuests["${Skills.FISHING}:$key"] ?: emptyList(),
                        queuedCount      = LocalQueuedActivities.current.count(Skills.FISHING, key),
                        ownedQty         = inventory[key] ?: 0,
                        position         = rowPosition(index, rows.size),
                        onClick          = { onSelect(key) },
                    )
                }
        }
    }
}


@Composable
internal fun ComingSoonSheet() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text  = stringResource(R.string.label_coming_soon),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun projectedXpLabel(currentXp: Long, xpGain: Long): String {
    val currentLevel  = XpTable.levelForXp(currentXp)
    val projectedLevel = XpTable.levelForXp(currentXp + xpGain)
    return if (projectedLevel > currentLevel)
        stringResource(R.string.skills_projected_xp_level, xpGain.formatXp(), projectedLevel)
    else
        "+${xpGain.formatXp()} XP"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ActivityRow(
    name: String,
    levelRequired: Int,
    xpEach: String,
    /** An extra fact chip, e.g. Thieving's success chance. */
    extraChip: String? = null,
    projectedLabel: String? = null,
    isStarting: Boolean,
    hasActiveSession: Boolean,
    isQueueFull: Boolean,
    questIndicators: List<QuestIndicator> = emptyList(),
    queuedCount: Int = 0,
    ownedQty: Int? = null,
    position: com.fantasyidler.ui.components.RowGroupPosition = com.fantasyidler.ui.components.RowGroupPosition.SINGLE,
    onClick: () -> Unit,
) {
    val queueFullMessage = stringResource(R.string.snackbar_queue_full)
    val unlocked = (LocalSkillSheetInfo.current?.level ?: Int.MAX_VALUE) >= levelRequired
    SkillCard(
        enabled  = !isStarting,
        locked   = !unlocked,
        position = position,
        onClick = {
            if (isQueueFull) AppBannerCenter.enqueue(queueFullMessage) else onClick()
        },
    ) {
        SkillLevelTile(levelRequired, unlocked)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text       = name,
                    style      = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier   = Modifier.weight(1f, fill = false),
                )
                if (questIndicators.isNotEmpty()) {
                    QuestIndicatorIcons(questIndicators)
                }
                QueuedIndicator(queuedCount)
            }
            Text(
                text  = stringResource(R.string.skill_row_xp_each, xpEach),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (ownedQty != null || extraChip != null || (projectedLabel != null && unlocked)) {
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (ownedQty != null) SkillOwnedPill(ownedQty)
                    if (extraChip != null) SkillInfoChip(extraChip)
                    if (projectedLabel != null && unlocked) SkillInfoChip(projectedLabel, highlight = true)
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        when {
            isStarting -> CircularProgressIndicator(modifier = Modifier.size(20.dp))
            !unlocked  -> SkillUnlocksAt(levelRequired)
            // A full queue greys the pill but keeps its label: a wider "Queue is full." pill
            // squeezed every card taller and jumped the list under the player's finger (issue #2223).
            else       -> SkillActionPill(
                text    = when {
                    hasActiveSession || isQueueFull -> stringResource(R.string.skill_row_queue)
                    else             -> stringResource(R.string.btn_start)
                },
                enabled = !isQueueFull,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Agility sheet
// ---------------------------------------------------------------------------

