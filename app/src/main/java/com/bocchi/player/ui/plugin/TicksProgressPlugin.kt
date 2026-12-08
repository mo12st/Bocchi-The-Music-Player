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
 * The Ticks plugin: a hairline with a tick at every minute of the track, filled
 * in the accent up to the playhead, and a short marker standing on the line where
 * the playhead is. The ticks come from the track's own duration, so a three
 * minute song has three and a two hour one has a hundred and twenty. Drawn in
 * Compose, no artwork.
 */
object TicksProgressPlugin : ProgressPlugin {
    override val id = "ticks_progress"
    override val labelRes = R.string.plugin_ticks
    override val descriptionRes = R.string.plugin_ticks_desc
    override val noteRes = R.string.plugin_note_row_only

    private const val MINUTE_MS = 60_000L
    /** Past this many ticks the row would be a solid bar of marks, so they stop. */
    private const val MAX_TICKS = 120

    @Composable
    override fun Track(state: ProgressState, modifier: Modifier) {
        val played = MaterialTheme.colorScheme.primary
        val ahead = MaterialTheme.colorScheme.outline
        Canvas(modifier) {
            val h = size.height
            val w = size.width
            if (h <= 0f || w <= 0f) return@Canvas
            val thickness = h * 0.18f
            val y = (h - thickness) / 2f
            val corner = CornerRadius(thickness / 2f, thickness / 2f)
            drawRoundRect(
                color = ahead.copy(alpha = 0.35f),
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
            // One tick a minute, until the marks would crowd the row.
            val minutes = state.durationMs / MINUTE_MS
            val ticks = minutes.coerceAtMost(MAX_TICKS.toLong()).toInt()
            if (ticks > 0 && state.durationMs > 0L) {
                for (i in 1..ticks) {
                    val x = w * (i.toFloat() / (state.durationMs.toFloat() / MINUTE_MS))
                    val playedHere = x <= head
                    drawRect(
                        color = (if (playedHere) played else ahead).copy(alpha = 0.55f),
                        topLeft = Offset(x - thickness * 0.18f, y - h * 0.16f),
                        size = Size(thickness * 0.36f, h * 0.32f),
                    )
                }
            }
            if (head > 0f) {
                drawRoundRect(
                    color = played,
                    topLeft = Offset(head - thickness * 0.4f, h * 0.12f),
                    size = Size(thickness * 0.8f, h * 0.76f),
                    cornerRadius = CornerRadius(thickness * 0.4f, thickness * 0.4f),
                )
            }
        }
    }
}
