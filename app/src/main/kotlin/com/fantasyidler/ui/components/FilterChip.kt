package com.fantasyidler.ui.components

import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.material3.FilterChip as M3FilterChip

/** Unselected chips sit slightly darker than the page so they read as "off". */
internal val ChipUnselectedTint = Color.Black.copy(alpha = 0.16f)

/**
 * The app's filter chip. Material's default (filled = on, outlined = off) read backwards on
 * several themes, so selected chips get a muted primary fill and a primary border, and
 * unselected ones a slightly darker fill with dimmed text.
 */
@Composable
fun FilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    M3FilterChip(
        selected     = selected,
        onClick      = onClick,
        label        = label,
        modifier     = modifier,
        enabled      = enabled,
        leadingIcon  = leadingIcon,
        trailingIcon = trailingIcon,
        colors       = FilterChipDefaults.filterChipColors(
            containerColor             = ChipUnselectedTint,
            labelColor                 = scheme.onSurfaceVariant.copy(alpha = 0.8f),
            iconColor                  = scheme.onSurfaceVariant.copy(alpha = 0.8f),
            selectedContainerColor     = scheme.primary.copy(alpha = 0.22f),
            selectedLabelColor         = scheme.onSurface,
            selectedLeadingIconColor   = scheme.primary,
            selectedTrailingIconColor  = scheme.primary,
        ),
        border       = FilterChipDefaults.filterChipBorder(
            enabled             = enabled,
            selected            = selected,
            borderColor         = scheme.outlineVariant.copy(alpha = 0.6f),
            selectedBorderColor = scheme.primary,
            borderWidth         = 1.dp,
            selectedBorderWidth = 1.5.dp,
        ),
    )
}
