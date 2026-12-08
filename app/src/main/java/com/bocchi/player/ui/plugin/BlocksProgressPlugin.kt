package com.bocchi.player.ui.plugin

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.bocchi.player.R

/**
 * The Blocks plugin: the row cut into equal blocks that fill one after another,
 * the block under the playhead standing taller than the rest. Played blocks are
 * the accent, the rest the outline colour, so the row still says where the track
 * is without a moving part. Drawn in Compose, no artwork.
 */
object BlocksProgressPlugin : ProgressPlugin {
    override val id = "blocks_progress"
    override val labelRes = R.string.plugin_blocks
    override val descriptionRes = R.string.plugin_blocks_desc
    override val noteRes = R.string.plugin_note_row_only

    private const val BLOCKS = 24

    @Composable
    override fun Track(state: ProgressState, modifier: Modifier) {
        val played = MaterialTheme.colorScheme.primary
        val ahead = MaterialTheme.colorScheme.outline
        Canvas(modifier) {
            val h = size.height
            val w = size.width
            if (h <= 0f || w <= 0f) return@Canvas
            val gap = w * 0.008f
            val slot = (w - gap * (BLOCKS - 1)) / BLOCKS
            if (slot <= 0f) return@Canvas
            val head = state.fraction.coerceIn(0f, 1f) * BLOCKS
            val short = h * 0.52f
            for (i in 0 until BLOCKS) {
                // The block the playhead is inside is drawn full height, so the
                // eye finds the playhead without a separate marker.
                val atHead = head > i && head < i + 1
                val tall = if (atHead) h else short
                drawRoundRect(
                    color = if (i + 1 <= head) played else ahead.copy(alpha = 0.45f),
                    topLeft = Offset(i * (slot + gap), (h - tall) / 2f),
                    size = Size(slot, tall),
                    cornerRadius = CornerRadius(slot * 0.4f, slot * 0.4f),
                )
            }
        }
    }
}
