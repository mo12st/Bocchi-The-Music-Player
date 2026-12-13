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
 * The Comet plugin: a bright head at the playhead with a tail fading back along
 * the row behind it. The tail is the accent at falling opacity, so the row points
 * at where the track is without a second marker. Drawn in Compose, no artwork.
 */
object CometProgressPlugin : ProgressPlugin {
    override val id = "comet_progress"
    override val labelRes = R.string.plugin_comet
    override val descriptionRes = R.string.plugin_comet_desc
    override val noteRes = R.string.plugin_note_row_only

    private const val TAIL = 26

    @Composable
    override fun Track(state: ProgressState, modifier: Modifier) {
        val played = MaterialTheme.colorScheme.primary
        val ahead = MaterialTheme.colorScheme.outline
        Canvas(modifier) {
            val h = size.height
            val w = size.width
            if (h <= 0f || w <= 0f) return@Canvas
            val thickness = h * 0.22f
            val y = (h - thickness) / 2f
            val corner = CornerRadius(thickness / 2f, thickness / 2f)
            drawRoundRect(
                color = ahead.copy(alpha = 0.35f),
                topLeft = Offset(0f, y),
                size = Size(w, thickness),
                cornerRadius = corner,
            )
            val head = w * state.fraction.coerceIn(0f, 1f)
            if (head <= 0f) return@Canvas
            // The tail is drawn as slices rather than a gradient: a gradient per
            // frame allocates, and this runs while the player is open.
            val tailLength = (w * 0.18f).coerceAtMost(head)
            for (i in 0 until TAIL) {
                val from = head - tailLength * (i + 1) / TAIL
                val to = head - tailLength * i / TAIL
                if (to <= 0f) continue
                val alpha = 0.85f * (1f - i.toFloat() / TAIL)
                drawRect(
                    color = played.copy(alpha = alpha),
                    topLeft = Offset(from.coerceAtLeast(0f), y),
                    size = Size((to - from).coerceAtLeast(0f), thickness),
                )
            }
            drawCircle(color = played, radius = thickness * 1.05f, center = Offset(head, h / 2f))
        }
    }
}
