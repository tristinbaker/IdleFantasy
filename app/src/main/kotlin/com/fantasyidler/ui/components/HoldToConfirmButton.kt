package com.fantasyidler.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val HOLD_MS = 800
private const val HINT_MS = 1_500L

/**
 * A button for actions that are easy to regret: it fires only after being held while a fill
 * sweeps across it, so a stray tap does nothing but swap the label for [holdHint] briefly.
 * [outlined] matches OutlinedButton; otherwise it matches a filled Button.
 */
@Composable
fun HoldToConfirmButton(
    text: String,
    holdHint: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    outlined: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }
    var showHint by remember { mutableStateOf(false) }
    val confirm by rememberUpdatedState(onConfirm)

    LaunchedEffect(showHint) {
        if (showHint) { delay(HINT_MS); showHint = false }
    }

    val container = when {
        outlined -> scheme.surface.copy(alpha = 0f)
        enabled  -> scheme.primary
        else     -> scheme.onSurface.copy(alpha = 0.12f)
    }
    val content = when {
        !enabled -> scheme.onSurface.copy(alpha = 0.38f)
        outlined -> scheme.primary
        else     -> scheme.onPrimary
    }
    val fill = if (outlined) scheme.primary.copy(alpha = 0.25f) else scheme.onPrimary.copy(alpha = 0.3f)

    Surface(
        shape  = ButtonDefaults.shape,
        color  = container,
        border = if (outlined) BorderStroke(1.dp, if (enabled) scheme.outline else scheme.onSurface.copy(alpha = 0.12f)) else null,
        modifier = modifier
            .defaultMinSize(minWidth = ButtonDefaults.MinWidth, minHeight = ButtonDefaults.MinHeight)
            .semantics {
                role = Role.Button
                if (enabled) onClick(label = holdHint) { confirm(); true }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = {
                        val hold = scope.launch {
                            progress.snapTo(0f)
                            progress.animateTo(1f, tween(HOLD_MS, easing = LinearEasing))
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            confirm()
                        }
                        tryAwaitRelease()
                        if (hold.isActive) {
                            hold.cancel()
                            showHint = true
                        }
                        scope.launch { progress.snapTo(0f) }
                    },
                )
            },
    ) {
        Box(
            contentAlignment        = Alignment.Center,
            propagateMinConstraints = true,
            modifier                = Modifier.drawBehind {
                drawRect(fill, size = Size(size.width * progress.value, size.height))
            },
        ) {
            Text(
                text      = if (showHint) holdHint else text,
                color     = content,
                style     = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
                modifier  = Modifier.padding(ButtonDefaults.ContentPadding),
            )
        }
    }
}
