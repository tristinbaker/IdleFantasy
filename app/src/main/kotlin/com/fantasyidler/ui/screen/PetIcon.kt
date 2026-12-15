package com.fantasyidler.ui.screen

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle

// Decoded once per pet id and shared by every screen.
private val petIconCache = mutableMapOf<String, ImageBitmap?>()

private fun loadPetIcon(context: Context, petId: String): ImageBitmap? =
    petIconCache.getOrPut(petId) {
        try {
            context.assets.open("sprites/pets/$petId.png")
                .use { BitmapFactory.decodeStream(it) }
                ?.asImageBitmap()
        } catch (_: Exception) {
            null
        }
    }

/**
 * Pixel-art portrait for a pet, loaded from `assets/sprites/pets/<petId>.png`.
 * [silhouette] tints the art to a featureless shape (or fades the emoji) for pets the
 * player hasn't found yet. Pets without art render [fallbackEmoji] in [emojiStyle].
 */
@Composable
fun PetIcon(
    petId: String,
    fallbackEmoji: String,
    modifier: Modifier = Modifier,
    silhouette: Boolean = false,
    emojiStyle: TextStyle = MaterialTheme.typography.titleLarge,
) {
    val context = LocalContext.current
    val bitmap = remember(petId) { loadPetIcon(context, petId) }
    if (bitmap != null) {
        Image(
            bitmap             = bitmap,
            contentDescription = null,
            modifier           = modifier,
            filterQuality      = FilterQuality.None,
            colorFilter        = if (silhouette)
                ColorFilter.tint(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f))
            else null,
        )
    } else {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text  = fallbackEmoji,
                style = emojiStyle,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (silhouette) 0.38f else 1f),
            )
        }
    }
}
