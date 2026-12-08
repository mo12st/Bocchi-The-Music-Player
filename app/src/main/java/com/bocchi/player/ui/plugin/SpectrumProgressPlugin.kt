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
import kotlin.math.abs
import kotlin.math.sin

/**
 * The Spectrum plugin: slim bars across the row, the ones already played in the
 * accent and the rest in the outline colour, tallest around the playhead so the
 * row still points at where the track is.
 *
 * The heights are a fixed shape per column, moved by a phase that advances
 * while the track plays: the row reads as a level meter travelling with the
 * music, and it freezes when the player pauses instead of pretending to hear
 * something. Drawn in Compose, no artwork.
 */
object SpectrumProgressPlugin : ProgressPlugin {
    override val id = "spectrum_progress"
    override val labelRes = R.string.plugin_spectrum
    override val descriptionRes = R.string.plugin_spectrum_desc
    override val noteRes = R.string.plugin_note_row_only

    private const val BARS = 32
    private const val TICK_MS = 90L
    private const val STEP = 0.17f

    @Composable
    override fun Track(state: ProgressState, modifier: Modifier) {
        val phase by produceState(0f, state.playing) {
            value = 0f
            if (!state.playing) return@produceState
            while (true) {
                delay(TICK_MS)
                value += STEP
            }
        }
        val played = MaterialTheme.colorScheme.primary
        val ahead = MaterialTheme.colorScheme.outline
        Canvas(modifier) {
            val h = size.height
            val w = size.width
            if (h <= 0f || w <= 0f) return@Canvas
            val slot = w / BARS
            val barWidth = slot * 0.55f
            val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
            val fraction = state.fraction.coerceIn(0f, 1f)
            for (i in 0 until BARS) {
                val at = (i + 0.5f) / BARS
                val pattern = 0.35f + 0.65f * abs(sin(i * 0.55f + phase))
                val near = 1f - 0.55f * abs(at - fraction)
                val barHeight = (h * 0.22f + h * 0.78f * pattern * near)
                    .coerceIn(h * 0.14f, h)
                drawRoundRect(
                    color = if (at <= fraction) played else ahead.copy(alpha = 0.45f),
                    topLeft = Offset(slot * i + (slot - barWidth) / 2f, (h - barHeight) / 2f),
                    size = Size(barWidth, barHeight),
                    cornerRadius = corner,
                )
            }
        }
    }
}
