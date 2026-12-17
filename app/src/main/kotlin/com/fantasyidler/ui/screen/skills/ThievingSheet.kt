package com.fantasyidler.ui.screen.skills

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fantasyidler.R
import com.fantasyidler.ui.components.rowPosition
import com.fantasyidler.data.json.ThievingNpcData
import com.fantasyidler.data.model.Skills
import com.fantasyidler.simulator.ThievingSimulator
import com.fantasyidler.util.GameStrings
import com.fantasyidler.ui.viewmodel.QuestIndicator


@Composable
internal fun ThievingSheet(
    guildDailyButton: (@Composable () -> Unit)? = null,
    npcs: Map<String, ThievingNpcData>,
    thievingLevel: Int,
    currentXp: Long,
    isStarting: Boolean,
    hasActiveSession: Boolean,
    isQueueFull: Boolean,
    sessionDurationMs: Long,
    context: Context,
    npcEfficiency: Map<String, Float> = emptyMap(),
    petBoostPct: Int = 0,
    xpBonusMult: Float = 1f,
    successBonus: Double = 0.0,
    activeQuests: Map<String, List<QuestIndicator>> = emptyMap(),
    onSelect: (String) -> Unit,
) {
    val scrollState = rememberScrollState()
    Column {
        SkillSheetHeader(
            description = stringResource(R.string.skill_thieving_desc),
            chips       = listOfNotNull(if (sessionDurationMs > 0) stringResource(R.string.skills_session_duration, sessionDurationMs / 60_000) else null),
        )
        guildDailyButton?.invoke()
        Spacer(Modifier.height(4.dp))
        Column(Modifier.verticalScroll(scrollState, flingBehavior = rememberTapFriendlyFlingBehavior())) {
            val rows = npcs.values.sortedBy { it.levelRequired }
            rows.forEachIndexed { index, npc ->
                    val efficiency = npcEfficiency[npc.key] ?: 1.0f
                    val successChance = (ThievingSimulator.successChance(thievingLevel, npc.levelRequired, efficiency, successBonus) * 100).toInt()
                    val xpGain = (ThievingSimulator.expectedSessionXp(npc, thievingLevel, efficiency, successBonus, petBoostPct) * xpBonusMult).toLong()
                    ActivityRow(
                        name             = GameStrings.thievingNpcName(context, npc.key),
                        levelRequired    = npc.levelRequired,
                        xpEach           = npc.baseXp.toString(),
                        extraChip        = stringResource(R.string.skill_row_success, successChance),
                        projectedLabel   = projectedXpLabel(currentXp, xpGain),
                        isStarting       = isStarting,
                        hasActiveSession = hasActiveSession,
                        isQueueFull      = isQueueFull,
                        questIndicators  = activeQuests["${Skills.THIEVING}:${npc.key}"] ?: emptyList(),
                        queuedCount      = LocalQueuedActivities.current.count(Skills.THIEVING, npc.key),
                        position         = rowPosition(index, rows.size),
                        onClick          = { onSelect(npc.key) },
                    )
                }
        }
    }
}
