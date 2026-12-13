package com.bocchi.player.ui.plugin

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import com.bocchi.player.R
import kotlin.math.PI
import kotlin.math.sin

/**
 * The Ribbon plugin: one soft wave across the row, filled up to the playhead in
 * the accent and left in the outline colour beyond it. The wave is a shape, not
 * a reading of the music: it does not move on its own, so the row stays still
 * while the track plays. Drawn in Compose, no artwork.
 */
object RibbonProgressPlugin : ProgressPlugin {
    override val id = "ribbon_progress"
    override val labelRes = R.string.plugin_ribbon
    override val descriptionRes = R.string.plugin_ribbon_desc
    override val noteRes = R.string.plugin_note_row_only

    private const val WAVES = 3.0

    @Composable
    override fun Track(state: ProgressState, modifier: Modifier) {
        val played = MaterialTheme.colorScheme.primary
        val ahead = MaterialTheme.colorScheme.outline
        Canvas(modifier) {
            val h = size.height
            val w = size.width
            if (h <= 0f || w <= 0f) return@Canvas
            val amplitude = h * 0.22f
            val mid = h / 2f
            val steps = 96
            val path = Path()
            for (i in 0..steps) {
                val x = w * i / steps
                val y = mid + amplitude * sin(2.0 * PI * WAVES * i / steps).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            val stroke = Stroke(width = h * 0.26f, cap = StrokeCap.Round)
            drawPath(path, color = ahead.copy(alpha = 0.45f), style = stroke)
            val head = w * state.fraction.coerceIn(0f, 1f)
            if (head > 0f) {
                clipRect(right = head) {
                    drawPath(path, color = played, style = stroke)
                }
                drawCircle(color = played, radius = h * 0.2f, center = Offset(head, mid))
            }
        }
    }
}
