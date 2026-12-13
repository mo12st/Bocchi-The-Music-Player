package com.bocchi.player.ui.plugin

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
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
import kotlin.random.Random

/**
 * The Nyan Cat plugin: the cat rides the playhead and its rainbow trails behind
 * it, in place of the app's progress bar. The times under the row are the
 * player's own and are drawn either way, so elapsed and remaining are never
 * traded for the picture.
 *
 * The artwork is somebody else's, and it is only ever here because the user
 * picked it in Settings: it is never the default, and it is not the app's mark.
 *
 * The row is the plugin's own: a night sky with stars is the track, the rainbow
 * is what has been played, and the cat is the playhead. The stars are laid out
 * once from a fixed seed and never move - a sky that scrolls with the cat would
 * redraw the whole row every frame for the life of the screen, which is a
 * battery bill on a player for an effect nobody asked to pay for.
 *
 * At the edges: at 0 the cat sits at the left on bare sky, at 1 it sits at the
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
    // The art's own rainbow, measured off the sprite: its bands run from row 10
    // to row 46 of 54. These were 12 and 48, two rows low, so the drawn trail
    // met the cat's rainbow with a step at the top and hung below it at the
    // bottom - the seam that made the row look unfinished where the two meet.
    /**
     * The art's own rainbow, measured off the sprite: rows 10 to 46 of 54, so 36
     * rows of it.
     *
     * The row the plugin is handed is the rainbow, not the whole cat: the band is
     * the height the trail has to be, and the cat is drawn at the size that makes
     * its own rainbow exactly that tall — 54/36, one and a half times the band —
     * so its head, paws and tail overhang above and below the band the way the
     * original reads. The row clips it, so it can never reach the track title or
     * the times.
     */
    private const val TRAIL_ROWS = 36f
    private const val TRAIL_TOP = 0f
    private const val TRAIL_BOTTOM = 1f

    /** The night sky from the Nyan icon, so the row and the icon are one thing. */
    private val SKY = Color(0xFF014493)

    /**
     * Where the stars are: fixed fractions of the row, from a fixed seed, so the
     * same sky comes back every launch and nothing about it is animated.
     */
    private class Star(val x: Float, val y: Float, val radius: Float, val alpha: Float)

    private val STARS: List<Star> = run {
        val random = Random(20251207)
        List(26) {
            Star(
                x = random.nextFloat(),
                y = random.nextFloat(),
                radius = 0.018f + random.nextFloat() * 0.030f,
                alpha = 0.30f + random.nextFloat() * 0.65f,
            )
        }
    }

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
            val w = size.width
            if (h <= 0f || w <= 0f) return@Canvas
            // The band is the cat's rainbow; the cat itself is taller than the
            // band by the ratio its own rainbow gives it, and hangs over the top
            // and the bottom of it.
            val catHeight = h * SPRITE_H / TRAIL_ROWS
            val catWidth = catHeight * SPRITE_W / SPRITE_H
            val travel = (w - catWidth).coerceAtLeast(0f)
            val x = travel * state.fraction.coerceIn(0f, 1f)
            val pixel = catHeight / SPRITE_H
            // Two of the artwork's own pixels, so the hop reads at any size.
            val lift = if (state.playing && hop == 1) -2f * pixel else 0f
            val catTop = (h - catHeight) / 2f
            // The sky is the track, with the ends rounded like a bar. Everything
            // drawn on it is clipped to it, so no star or rainbow corner spills
            // past the rounded end.
            val corner = CornerRadius(h / 2f, h / 2f)
            val sky = Path().apply {
                addRoundRect(RoundRect(0f, 0f, w, h, corner))
            }
            drawPath(sky, SKY)
            clipPath(sky) {
                STARS.forEach { star ->
                    drawCircle(
                        color = Color.White.copy(alpha = star.alpha),
                        radius = star.radius * h,
                        center = Offset(star.x * w, star.y * h),
                    )
                }
                val trailEnd = x + pixel * TRAIL_X
                if (trailEnd > 0f) {
                    val bandHeight = h / TRAIL.size
                    TRAIL.forEachIndexed { index, color ->
                        drawRect(
                            color = color,
                            topLeft = Offset(0f, TRAIL_TOP * h + index * bandHeight),
                            // Half a pixel of overlap, so no hairline shows between bands.
                            size = Size(trailEnd, bandHeight + 0.5f),
                        )
                    }
                }
            }
            // The cat is drawn after the sky's clip and is taller than the band on
            // purpose, so it is the row that has to hold it in: PluginTrack clips
            // the row to its own bounds, which is what keeps the cat off the
            // track title above and the times below.
            drawImage(
                image = cat,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(SPRITE_W, SPRITE_H),
                dstOffset = IntOffset(x.roundToInt(), (catTop + lift).roundToInt()),
                dstSize = IntSize(catWidth.roundToInt(), catHeight.roundToInt()),
                // Nearest neighbour: the pixels stay square, which is the point.
                filterQuality = FilterQuality.None,
            )
        }
    }
}
