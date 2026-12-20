package com.bocchi.player.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.unit.dp

/**
 * The phone's own transport, in a column, for a window that puts it in a bar
 * across the bottom instead of under the sleeve.
 *
 * Nothing here draws anything: [PlayerScrubber], [TransportRow] and [VolumeRow]
 * are the same composables the phone uses, exposed because they are internal to
 * this module and the desktop app lives outside it. A desktop shell that drew
 * its own scrubber would be a second player, and the point of this one is that
 * it is the same player.
 *
 * The scrubber's own block is 45 px - a 40 px touch target with the times under
 * it - so the transport gets 38 of the bar and the scrubber the rest: the two
 * together are what the bar has to be tall enough for. The transport sits on
 * top and the progress bar under it, which is the order the desktop app uses.
 */
private val TransportBoxHeight = 38.dp

/**
 * The row spreads its three targets across the width it is given, so it is
 * given a width that puts their centres 64 px apart once scaled - the spacing
 * the measured bar has - and 0.53 makes the compact play button 31 px, the
 * 32 px circle the desktop app draws.
 */
private val TransportScale = 0.5f
private val TransportRowWidth = 373.dp

/** The measured progress bar: 518 px wide, 12 px tall. */
private val ScrubberWidth = 518.dp

@Composable
fun DesktopScrubberAndTransport(
    isPlaying: Boolean,
    isLoading: Boolean,
    previousEnabled: Boolean,
    nextEnabled: Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    shown: () -> Float,
    durationMs: Long,
    onScrub: (Float) -> Unit,
    onScrubFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().fillMaxHeight(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // Same composable, drawn at the size the bar has room for rather than
        // the size it takes on a phone. The box reports the scaled height so
        // the row does not push the progress bar out of the bar.
        Box(Modifier.height(TransportBoxHeight), contentAlignment = Alignment.Center) {
            Box(Modifier.requiredWidth(TransportRowWidth).scale(TransportScale)) {
                TransportRow(
                    isPlaying = isPlaying,
                    isLoading = isLoading,
                    previousEnabled = previousEnabled,
                    nextEnabled = nextEnabled,
                    onPrevious = onPrevious,
                    onPlayPause = onPlayPause,
                    onNext = onNext,
                    compact = true,
                )
            }
        }
        // The measured bar runs 518 px between its two times; the centre zone
        // is wider than that, so the progress bar stops at the measured width
        // instead of stretching to the zone. It takes the height that is left,
        // which is the height it asks for: compressing it would put its times
        // under the bar and out of the window.
        Box(Modifier.weight(1f).widthIn(max = ScrubberWidth).fillMaxWidth()) {
            PlayerScrubber(
                shown = shown,
                durationMs = durationMs,
                playing = isPlaying,
                loading = isLoading,
                mixing = false,
                transitionWindow = null,
                onScrub = onScrub,
                onScrubFinished = onScrubFinished,
            )
        }
    }
}

/** The phone's volume row, on its own, for the bar's right-hand zone. */
@Composable
fun DesktopVolumeRow(
    value: () -> Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    VolumeRow(
        value = value,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
    )
}
