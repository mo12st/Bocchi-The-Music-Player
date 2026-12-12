package com.bocchi.player.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.bocchi.player.playback.LoopSection
import com.bocchi.player.playback.SectionLoop

/**
 * The section loop as the player screen holds it: what is armed, and the A that
 * has been set and is still waiting for its B.
 *
 * The loop is set with taps, never a drag on the bar. The first tap puts A where
 * the song is right now, the second puts B, and the same control tapped while a
 * section is armed lets it go. A thumb on a phone cannot aim at a hairline, but
 * it can hit a button twice at the two moments it hears the two ends.
 */
@Stable
internal class SectionLoopUi(
    /** The armed section, or null. */
    val section: LoopSection?,
    /** The A already set, waiting for its B — drawn as a marker so the first tap is visibly something. */
    val pendingStartMs: Long?,
    /** The one control: sets A, sets B, or lets go. */
    val onButton: () -> Unit,
    /** The chip's close button, and anything else that clears. */
    val onClear: () -> Unit,
)

/**
 * Holds the loop for [trackKey], restoring the one remembered for that track and
 * arming it so a practice loop is there when he comes back to the song. Arming
 * is what makes it worth remembering: re-setting the same 28 seconds by hand
 * every time is the feature getting in the way. The chip and the lit control are
 * what stop a restored loop from reading as a song that will not advance.
 */
@Composable
internal fun rememberSectionLoop(
    trackKey: String,
    /** The playhead, read when the button is tapped — never at composition. */
    playhead: () -> Long,
    /** Where to put the playhead once a section is armed. */
    onArm: (LoopSection) -> Unit,
): SectionLoopUi {
    val host = PlayerPlatform.host
    var section by remember(trackKey) { mutableStateOf<LoopSection?>(null) }
    var pendingStart by remember(trackKey) { mutableStateOf<Long?>(null) }

    LaunchedEffect(trackKey) {
        pendingStart = null
        val remembered = host.rememberedLoop(trackKey)
            ?.takeIf { it.lengthMs >= SectionLoop.MIN_LENGTH_MS }
        section = remembered
        if (remembered != null) SectionLoop.arm(remembered) else SectionLoop.clear()
    }

    val clear: () -> Unit = {
        pendingStart = null
        section = null
        SectionLoop.clear()
        host.rememberLoop(trackKey, null)
    }

    val onButton: () -> Unit = button@{
        if (section != null) {
            clear()
            return@button
        }
        val a = pendingStart
        if (a == null) {
            pendingStart = playhead()
            return@button
        }
        val b = playhead()
        val loop = LoopSection(trackKey, minOf(a, b), maxOf(a, b))
        // A press that lands inside the same second as A is a slip, not a loop:
        // drop the A rather than arm something that seeks faster than it plays.
        if (loop.lengthMs < SectionLoop.MIN_LENGTH_MS) {
            pendingStart = null
            return@button
        }
        pendingStart = null
        section = loop
        SectionLoop.arm(loop)
        host.rememberLoop(trackKey, loop)
        onArm(loop)
    }

    return SectionLoopUi(
        section = section,
        pendingStartMs = pendingStart,
        onButton = onButton,
        onClear = clear,
    )
}
