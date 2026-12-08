package com.bocchi.player.ui.plugin

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import com.bocchi.player.R

/**
 * The Cover backdrop plugin: the song's own cover, large and soft, drifting
 * behind the player.
 *
 * The softness is not a blur filter. `Modifier.blur` does nothing before Android
 * 12, and this app runs on phones older than that, so the cover is loaded at a
 * tiny size and drawn large: a 40-pixel cover stretched over the screen is a
 * wash of the record's own colours on every version of Android, and it costs one
 * small decode instead of a full-screen effect.
 *
 * With no cover there is nothing to show, and the player's own surface colour
 * fills the frame rather than the plugin drawing a guess.
 */
object CoverBackdropPlugin : BackdropPlugin {
    override val id = "cover_backdrop"
    override val labelRes = R.string.plugin_cover_backdrop
    override val descriptionRes = R.string.plugin_cover_backdrop_desc
    override val noteRes = R.string.plugin_note_backdrop_only

    /** How many pixels the cover is decoded at before it is stretched. */
    private const val SOFT_PIXELS = 40

    @Composable
    override fun Draw(trackKey: String, imageUrl: String?, modifier: Modifier) {
        val context = LocalPlatformContext.current
        val request = remember(imageUrl) {
            imageUrl?.takeIf { it.isNotBlank() }?.let { url ->
                ImageRequest.Builder(context).data(url).size(SOFT_PIXELS).build()
            }
        }
        // A slow drift, not a loop that restarts: it reverses at each end, so
        // there is never a visible jump back to the start.
        val drift = rememberInfiniteTransition(label = "coverBackdrop")
        val dx by drift.animateFloat(
            initialValue = -0.035f,
            targetValue = 0.035f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 26_000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "coverBackdropX",
        )
        val dy by drift.animateFloat(
            initialValue = 0.03f,
            targetValue = -0.03f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 33_000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "coverBackdropY",
        )
        Box(modifier.clipToBounds()) {
            if (request != null) {
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = 1.4f
                            scaleY = 1.4f
                            translationX = size.width * dx
                            translationY = size.height * dy
                        },
                )
            }
            // Enough of the app's own surface over it that the sleeve, the
            // labels and the transport keep the contrast they were drawn for.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.42f)),
            )
        }
    }
}
