package com.bocchi.player.ui.plugin

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.bocchi.player.R
import com.bocchi.player.ui.plugin.ProgressPlugin
import com.bocchi.player.ui.plugin.ProgressState
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * The Nyan Cat plugin: the cat rides the playhead and its rainbow trails behind
 * it, in place of the app's progress bar. The times under the row are the
 * player's own and are drawn either way, so elapsed and remaining are never
 * traded for the picture.
 *
 * The artwork is somebody else's, and it is only ever here because the user
 * picked it in Settings: it is never the default, and it is not the app's mark.
 *
 * At the edges: at 0 the cat sits at the left with no trail, at 1 it sits at the
 * right with the whole row behind it, a seek jumps it to the new position on the
 * next frame, and a pause holds both its place and its hop.
 */
object NyanProgressPlugin : ProgressPlugin {
    override val id = "nyan_progress"
    override val labelRes = R.string.plugin_nyan
    override val descriptionRes = R.string.plugin_nyan_desc
    override val noteRes = R.string.plugin_note_row_only

    // The sprite is the artwork's own 3-pixel cells: 76 of them across, 54 down.
    // Its left 14 columns are the tail end of the rainbow, so the trail drawn
    // behind it meets the picture's own colours with no seam.
    private const val SPRITE_W = 76
    private const val SPRITE_H = 54
    private const val TRAIL_X = 14
    private const val TRAIL_TOP = 12f / SPRITE_H
    private const val TRAIL_BOTTOM = 48f / SPRITE_H

    /** The six bands, sampled from the artwork itself, top to bottom. */
    private val TRAIL = listOf(
        Color(0xFFFE1B03),
        Color(0xFFFF8F18),
        Color(0xFFFFF306),
        Color(0xFF21DC0A),
        Color(0xFF018FF2),
        Color(0xFF6A42FB),
    )

    @Composable
    override fun Track(state: ProgressState, modifier: Modifier) {
        val cat = ImageBitmap.imageResource(R.drawable.nyan_cat)
        // One hop step every 140ms while the track runs, held still when it does
        // not. The hop is the only thing in the row that moves on its own, so it
        // is also what tells a glance that playback is going.
        val hop by produceState(0, state.playing) {
            value = 0
            if (!state.playing) return@produceState
            while (true) {
                delay(140)
                value = 1 - value
            }
        }
        Canvas(modifier) {
            val h = size.height
            if (h <= 0f || size.width <= 0f) return@Canvas
            val catWidth = h * SPRITE_W / SPRITE_H
            val travel = (size.width - catWidth).coerceAtLeast(0f)
            val x = travel * state.fraction.coerceIn(0f, 1f)
            val pixel = h / SPRITE_H
            // Two of the artwork's own pixels, so the hop reads at any size.
            val lift = if (state.playing && hop == 1) -2f * pixel else 0f
            val trailEnd = x + pixel * TRAIL_X
            if (trailEnd > 0f) {
                val bandHeight = (TRAIL_BOTTOM - TRAIL_TOP) * h / TRAIL.size
                TRAIL.forEachIndexed { index, color ->
                    drawRect(
                        color = color,
                        topLeft = Offset(0f, TRAIL_TOP * h + index * bandHeight),
                        // Half a pixel of overlap, so no hairline shows between bands.
                        size = Size(trailEnd, bandHeight + 0.5f),
                    )
                }
            }
            drawImage(
                image = cat,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(SPRITE_W, SPRITE_H),
                dstOffset = IntOffset(x.roundToInt(), lift.roundToInt()),
                dstSize = IntSize(catWidth.roundToInt(), h.roundToInt()),
                // Nearest neighbour: the pixels stay square, which is the point.
                filterQuality = FilterQuality.None,
            )
        }
    }
}
