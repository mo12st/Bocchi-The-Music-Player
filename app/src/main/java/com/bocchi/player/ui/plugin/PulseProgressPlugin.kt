package com.bocchi.player.ui.plugin

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.bocchi.player.R
import kotlinx.coroutines.delay

/**
 * The Pulse plugin: a hairline across the row with one dot at the playhead that
 * breathes while the track plays and holds still when it does not. The played
 * part of the line is the accent. Drawn in Compose, no artwork.
 */
object PulseProgressPlugin : ProgressPlugin {
    override val id = "pulse_progress"
    override val labelRes = R.string.plugin_pulse
    override val descriptionRes = R.string.plugin_pulse_desc
    override val noteRes = R.string.plugin_note_row_only

    private const val TICK_MS = 130L

    @Composable
    override fun Track(state: ProgressState, modifier: Modifier) {
        val beat by produceState(false, state.playing) {
            value = false
            if (!state.playing) return@produceState
            while (true) {
                delay(TICK_MS)
                value = !value
            }
        }
        val played = MaterialTheme.colorScheme.primary
        val ahead = MaterialTheme.colorScheme.outline
        Canvas(modifier) {
            val h = size.height
            val w = size.width
            if (h <= 0f || w <= 0f) return@Canvas
            val thickness = h * 0.16f
            val y = (h - thickness) / 2f
            val corner = CornerRadius(thickness / 2f, thickness / 2f)
            drawRoundRect(
                color = ahead.copy(alpha = 0.4f),
                topLeft = Offset(0f, y),
                size = Size(w, thickness),
                cornerRadius = corner,
            )
            val head = w * state.fraction.coerceIn(0f, 1f)
            if (head > 0f) {
                drawRoundRect(
                    color = played,
                    topLeft = Offset(0f, y),
                    size = Size(head, thickness),
                    cornerRadius = corner,
                )
            }
            // Two of the artwork's own beats: the dot is a touch larger on the
            // tick, which is what says the track is running.
            val radius = h * 0.34f * (if (state.playing && beat) 1.22f else 1f)
            drawCircle(color = played, radius = radius, center = Offset(head, h / 2f))
        }
    }
}
