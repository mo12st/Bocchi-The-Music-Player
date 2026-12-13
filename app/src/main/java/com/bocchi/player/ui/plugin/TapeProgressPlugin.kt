package com.bocchi.player.ui.plugin

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import com.bocchi.player.R
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.PI

/**
 * The Tape plugin: a cassette's two reels at the ends of the row, the tape
 * between them being the track. The tape already played is in the accent, the
 * rest is the outline colour, and the reels turn while the track plays - the
 * take-up reel faster than the supply one, the way a real cassette empties one
 * and fills the other. Drawn in Compose, no artwork.
 */
object TapeProgressPlugin : ProgressPlugin {
    override val id = "tape_progress"
    override val labelRes = R.string.plugin_tape
    override val descriptionRes = R.string.plugin_tape_desc
    override val noteRes = R.string.plugin_note_row_only

    private const val TICK_MS = 40L
    private const val STEP = 0.045f

    @Composable
    override fun Track(state: ProgressState, modifier: Modifier) {
        val turn by produceState(0f, state.playing) {
            value = 0f
            if (!state.playing) return@produceState
            while (true) {
                delay(TICK_MS)
                value = (value + STEP) % 1f
            }
        }
        val played = MaterialTheme.colorScheme.primary
        val ahead = MaterialTheme.colorScheme.outline
        val reel = MaterialTheme.colorScheme.onSurfaceVariant
        Canvas(modifier) {
            val h = size.height
            val w = size.width
            if (h <= 0f || w <= 0f) return@Canvas
            val radius = h * 0.32f
            val cy = h / 2f
            val leftX = radius + h * 0.06f
            val rightX = w - radius - h * 0.06f
            if (rightX <= leftX) return@Canvas
            val tape = h * 0.18f
            val fraction = state.fraction.coerceIn(0f, 1f)
            drawLine(
                color = ahead.copy(alpha = 0.5f),
                start = Offset(leftX, cy),
                end = Offset(rightX, cy),
                strokeWidth = tape,
                cap = StrokeCap.Round,
            )
            val head = leftX + (rightX - leftX) * fraction
            if (head > leftX) {
                drawLine(
                    color = played,
                    start = Offset(leftX, cy),
                    end = Offset(head, cy),
                    strokeWidth = tape,
                    cap = StrokeCap.Round,
                )
            }
            val rim = radius * 0.20f
            // The supply reel turns slower than the take-up one, as it would.
            listOf(leftX to 1f, rightX to 1.7f).forEach { (cx, speed) ->
                drawCircle(reel, radius = radius, center = Offset(cx, cy), style = Stroke(width = rim))
                val base = turn * 360f * speed
                repeat(3) { spoke ->
                    val angle = (base + spoke * 120f) * (PI.toFloat() / 180f)
                    drawLine(
                        color = reel,
                        start = Offset(cx, cy),
                        end = Offset(
                            cx + cos(angle) * (radius - rim),
                            cy + sin(angle) * (radius - rim),
                        ),
                        strokeWidth = rim * 0.8f,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
    }
}
