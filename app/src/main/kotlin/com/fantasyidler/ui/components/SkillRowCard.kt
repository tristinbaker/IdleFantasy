package com.fantasyidler.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Where a row sits in its section's rounded block, so neighbouring rows join into one group. */
enum class RowGroupPosition { SINGLE, FIRST, MIDDLE, LAST }

/** The [RowGroupPosition] of row [index] in a section of [count] rows. */
fun rowPosition(index: Int, count: Int): RowGroupPosition = when {
    count <= 1         -> RowGroupPosition.SINGLE
    index == 0         -> RowGroupPosition.FIRST
    index == count - 1 -> RowGroupPosition.LAST
    else               -> RowGroupPosition.MIDDLE
}

/**
 * Reusable icon + 4-row info card: icon (left), header row, optional progress bar,
 * optional description row, optional action row. Rows that pass null simply don't
 * render, collapsing the layout rather than leaving blank space.
 *
 * Rows in one section join into a single rounded block ([position]) with hairline
 * dividers, like a settings list. [accent] tints the progress bar (null = the theme
 * primary); [highlighted] draws an accent bar down the left edge, for the skill that's
 * training right now.
 */
@Composable
fun SkillRowCard(
    onClick: () -> Unit,
    icon: @Composable BoxScope.() -> Unit,
    header: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    description: (@Composable () -> Unit)? = null,
    action: (@Composable () -> Unit)? = null,
    accent: Color? = null,
    highlighted: Boolean = false,
    position: RowGroupPosition = RowGroupPosition.SINGLE,
) {
    val tint = accent ?: MaterialTheme.colorScheme.primary
    val r = 14.dp
    val shape = when (position) {
        RowGroupPosition.SINGLE -> RoundedCornerShape(r)
        RowGroupPosition.FIRST  -> RoundedCornerShape(topStart = r, topEnd = r)
        RowGroupPosition.MIDDLE -> RoundedCornerShape(0.dp)
        RowGroupPosition.LAST   -> RoundedCornerShape(bottomStart = r, bottomEnd = r)
    }
    val outerPadding = when (position) {
        RowGroupPosition.SINGLE -> Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        // No top gap on a group's first row: every row in a group starts at the same offset,
        // so desktop's tiled layout keeps neighbouring tiles level.
        RowGroupPosition.FIRST  -> Modifier.padding(horizontal = 12.dp)
        RowGroupPosition.MIDDLE -> Modifier.padding(horizontal = 12.dp)
        RowGroupPosition.LAST   -> Modifier.padding(start = 12.dp, end = 12.dp, bottom = 4.dp)
    }
    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(outerPadding)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .drawBehind {
                if (highlighted) drawRect(tint, size = Size(3.dp.toPx(), size.height))
            }
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier          = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.size(44.dp), content = icon)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                header()
                if (progress != null) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = tint,
                        trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                    )
                }
                if (description != null) {
                    Spacer(Modifier.height(4.dp))
                    description()
                }
                if (action != null) {
                    Spacer(Modifier.height(4.dp))
                    action()
                }
            }
        }
        if (position == RowGroupPosition.FIRST || position == RowGroupPosition.MIDDLE) {
            HorizontalDivider(modifier = Modifier.padding(start = 68.dp), color = dividerColor)
        }
    }
}
