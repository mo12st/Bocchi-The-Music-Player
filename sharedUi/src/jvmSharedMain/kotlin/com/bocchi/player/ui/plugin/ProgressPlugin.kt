package com.bocchi.player.ui.plugin

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.dp

/**
 * What a plugin is told about the track it is drawing: the playhead as a
 * fraction, whether the track is running, and how long it is. Nothing else. A
 * plugin draws one row; it does not get the player, the session or the disk.
 */
class ProgressState(
    /** The playhead, 0 to 1, as the bar would show it. */
    val fraction: Float,
    /** True only while the track is actually advancing. */
    val playing: Boolean,
    /** The track's length in milliseconds, 0 when it is not known yet. */
    val durationMs: Long,
)

/**
 * A component the app already contains that draws the player's progress row.
 *
 * This is the whole plugin surface, and it is deliberately small. The app ships
 * the implementations, one setting picks between them, and nothing is ever
 * loaded from outside the APK: no downloaded code, no dex from disk, no
 * reflection over files, no network. A plugin is a class in this project behind
 * this interface, so the worst a bad one can do is draw badly.
 *
 * The contract a plugin keeps: it draws only inside the box it is handed, it
 * reads nothing but [ProgressState], and the elapsed and remaining times stay
 * readable, because [PlayerScrubber] draws them under the row whether a plugin
 * is on or not.
 */
interface ProgressPlugin {
    /** Stable id, and the value settings stores. */
    val id: String

    /** The plugin's name, as Settings and the Plugins screen show it. */
    val labelRes: Int

    /** One line on what it draws, for the Plugins screen. */
    val descriptionRes: Int

    /**
     * One line on what it does besides drawing the row, which today is
     * nothing. The Plugins screen prints it under every card rather than
     * letting the user guess what else a plugin might be doing.
     */
    val noteRes: Int

    @Composable
    fun Track(state: ProgressState, modifier: Modifier)
}

/**
 * The plugin the user picked, or null for the app's own bar. Null is the
 * default, and a plugin is only here because it was chosen.
 */
val LocalProgressPlugin = staticCompositionLocalOf<ProgressPlugin?> { null }

/**
 * How tall the row a plugin draws in is: the height of the picture itself.
 *
 * It was 30dp, which drew a band more than twice the height of the app's own bar
 * and read as a block sitting in the player rather than as a progress bar. It is
 * 18dp now, which is the thinnest the Nyan row can go and still show a cat with
 * a face, ears and a tail rather than a smudge — measured by rendering the row
 * at 14, 16, 18, 20 and 30dp and looking at each. The app's own bar draws 7dp of
 * ink inside a 34dp touch target, so a plugin row is now shorter than the bar it
 * stands in for.
 */
internal val PLUGIN_TRACK_HEIGHT = 18.dp

/**
 * The row's own height: a little more than [PLUGIN_TRACK_HEIGHT], so a plugin can
 * draw past its band without leaving the row.
 *
 * The picture a plugin is handed is the band — for Nyan, the rainbow — and a
 * plugin is allowed to draw beyond it: the cat is one and a half times the band,
 * hanging over the top and the bottom. This is the room for that overhang, and
 * the row clips to it, which is what stops the cat reaching the track title above
 * or the times below.
 *
 * The times are no longer lifted into the row: with the cat filling the row's
 * full height there is nowhere in it for a label to sit, so the scrubber draws
 * them under the row instead. See [PluginTrack].
 */
internal val PLUGIN_ROW_HEIGHT = 28.dp

/**
 * The row a plugin draws in, carrying the seek gesture: a press jumps the
 * playhead to that point and a drag carries it, the same way the bar's own
 * gesture does. Plugins get seeking for free and cannot ship without it.
 */
@Composable
internal fun PluginTrack(
    plugin: ProgressPlugin,
    state: () -> ProgressState,
    onScrub: (Float) -> Unit,
    onScrubFinished: () -> Unit,
) {
    val current by rememberUpdatedState(state)
    // While a finger is down the finger is the playhead, even if the player has
    // not caught up with the seek yet.
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val shown = current()
    val drawn = dragFraction?.let {
        ProgressState(fraction = it, playing = shown.playing, durationMs = shown.durationMs)
    } ?: shown
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(PLUGIN_ROW_HEIGHT)
            // A plugin may draw outside the band it is handed; the row is the
            // bound it may not cross.
            .clipToBounds()
            .pointerInput(plugin.id) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var fraction = (down.position.x / size.width).coerceIn(0f, 1f)
                    dragFraction = fraction
                    onScrub(fraction)
                    while (true) {
                        val event = awaitPointerEvent()
                        val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!pointer.pressed) {
                            pointer.consume()
                            break
                        }
                        if (pointer.positionChanged()) {
                            fraction = (pointer.position.x / size.width).coerceIn(0f, 1f)
                            dragFraction = fraction
                            onScrub(fraction)
                        }
                    }
                    dragFraction = null
                    onScrubFinished()
                }
            },
    ) {
        plugin.Track(
            state = drawn,
            modifier = Modifier
                .fillMaxWidth()
                .height(PLUGIN_TRACK_HEIGHT)
                // Centred, so the overhang is even above and below the band.
                .align(Alignment.Center),
        )
    }
}
