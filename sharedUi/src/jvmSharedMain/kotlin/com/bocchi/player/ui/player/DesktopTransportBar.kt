package com.bocchi.player.ui.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * The phone's own transport, in a column, for a window that puts it in a bar
 * across the bottom instead of under the sleeve.
 *
 * Nothing here draws anything: [PlayerScrubber], [TransportRow] and [VolumeRow]
 * are the same composables the phone uses, exposed because they are internal to
 * this module and the desktop app lives outside it. A desktop shell that drew
 * its own scrubber would be a second player, and the point of this one is that
 * it is the same player.
 */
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
    Column(modifier.fillMaxWidth()) {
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
