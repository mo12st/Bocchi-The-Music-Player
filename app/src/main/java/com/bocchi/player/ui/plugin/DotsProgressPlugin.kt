package com.bocchi.player.ui.plugin

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import com.bocchi.player.R

/**
 * The Dots plugin: a row of dots across the row, the ones behind the playhead
 * filled in the accent and the rest drawn as rings. No motion of its own, so it
 * reads the same paused as playing. Drawn in Compose, no artwork.
 */
object DotsProgressPlugin : ProgressPlugin {
    override val id = "dots_progress"
    override val labelRes = R.string.plugin_dots
    override val descriptionRes = R.string.plugin_dots_desc
    override val noteRes = R.string.plugin_note_row_only

    private const val DOTS = 20

    @Composable
    override fun Track(state: ProgressState, modifier: Modifier) {
        val played = MaterialTheme.colorScheme.primary
        val ahead = MaterialTheme.colorScheme.outline
        Canvas(modifier) {
            val h = size.height
            val w = size.width
            if (h <= 0f || w <= 0f) return@Canvas
            val slot = w / DOTS
            val radius = (slot * 0.28f).coerceAtMost(h * 0.34f)
            val stroke = (radius * 0.45f).coerceAtLeast(1f)
            val reached = state.fraction.coerceIn(0f, 1f) * DOTS
            for (i in 0 until DOTS) {
                val center = Offset(slot * (i + 0.5f), h / 2f)
                if (i + 1 <= reached) {
                    drawCircle(color = played, radius = radius, center = center)
                } else if (i < reached) {
                    // The dot the playhead is inside is half filled, so the row
                    // still moves smoothly between one dot and the next.
                    drawCircle(color = played, radius = radius, center = center, alpha = 0.55f)
                } else {
                    drawCircle(
                        color = ahead.copy(alpha = 0.5f),
                        radius = radius,
                        center = center,
                        style = Stroke(width = stroke),
                    )
                }
            }
        }
    }
}
