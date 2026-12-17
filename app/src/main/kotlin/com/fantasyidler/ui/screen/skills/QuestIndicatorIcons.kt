package com.fantasyidler.ui.screen.skills

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.fantasyidler.R
import com.fantasyidler.ui.viewmodel.QuestIndicator
import com.fantasyidler.ui.viewmodel.QueuedActivities

private const val SUPERSCRIPTS = "⁰¹²³⁴⁵⁶⁷⁸⁹"

internal fun superscriptCount(count: Int): String =
    if (count < 2) "" else count.toString().map { SUPERSCRIPTS[it - '0'] }.joinToString("")

/**
 * Per-category quest icons shown next to an activity or skill name: one emoji per quest
 * category, dimmed when none of that category's quests are completable, with a superscript
 * count when several quests of the same category target the same thing.
 */
@Composable
internal fun QuestIndicatorIcons(indicators: List<QuestIndicator>) {
    if (indicators.isEmpty()) return
    indicators.groupBy { it.category }.entries.sortedBy { it.key }.forEach { (_, list) ->
        val alpha = if (list.any { it.isCompletable }) 1.0f else 0.38f
        Text(
            text     = " ${list.first().emoji}${superscriptCount(list.size)}",
            style    = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.alpha(alpha),
        )
    }
}

/** Marks an activity already queued or running, with a superscript count for duplicates (discussion #1568). */
@Composable
internal fun QueuedIndicator(count: Int) {
    if (count <= 0) return
    val desc = if (count == 1) stringResource(R.string.queued_indicator_desc)
               else stringResource(R.string.queued_indicator_desc_many, count)
    Text(
        text     = " ⏳${superscriptCount(count)}",
        style    = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.semantics { contentDescription = desc },
    )
}

/** Provided by each screen that lists activities, so rows can mark queued ones without threading it through every sheet. */
internal val LocalQueuedActivities = compositionLocalOf { QueuedActivities() }

@Composable
internal fun QueuedIndicator(skill: String, activityKey: String) =
    QueuedIndicator(LocalQueuedActivities.current.count(skill, activityKey))
