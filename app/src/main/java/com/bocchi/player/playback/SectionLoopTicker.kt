package com.bocchi.player.playback

import android.os.Handler
import android.os.Looper
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Holds the armed [LoopSection] on whichever player is playing right now.
 *
 * It lives in the service rather than the player screen for one reason: a loop
 * that stops working when the phone is locked is not a loop. He will set a
 * section and put the phone down.
 *
 * Two things make it safe next to the rest of the playback path:
 *
 * - It never holds a player. [player] is read on every tick, because a crossfade
 *   hands playback from the session player to a spare and back (`adoptPlayer`),
 *   and a ticker holding the old instance would keep seeking a player nobody is
 *   listening to.
 * - It only ticks while a section is armed. Media3 has no callback for "the
 *   playhead reached this point", so the wrap has to be polled; with nothing
 *   armed the poll is not scheduled at all, so the feature costs nothing until
 *   it is used.
 *
 * The rule itself is [SectionLoop.shouldWrap] — pure, and tested on its own.
 */
class SectionLoopTicker(
    private val player: () -> ExoPlayer?,
    private val scope: CoroutineScope,
    /** 40 ms is inside a frame of the beat at any tempo a person loops. */
    private val tickMs: Long = 40L,
) {

    private val handler = Handler(Looper.getMainLooper())
    private var watching: Job? = null

    private val tick = object : Runnable {
        override fun run() {
            wrapIfNeeded()
            handler.postDelayed(this, tickMs)
        }
    }

    /** Starts following the armed section. Safe to call once, from `onCreate`. */
    fun start() {
        if (watching != null) return
        watching = scope.launch {
            SectionLoop.active.collect { section ->
                handler.removeCallbacks(tick)
                if (section != null) handler.post(tick)
            }
        }
    }

    fun stop() {
        watching?.cancel()
        watching = null
        handler.removeCallbacks(tick)
    }

    private fun wrapIfNeeded() {
        val section = SectionLoop.active.value ?: return
        val exo = player() ?: return
        // The loop belongs to the track it was set on. If the queue has moved
        // on, the section is not this track's and nothing is wrapped; the armed
        // section is left alone so going back to that track resumes it.
        if (exo.currentMediaItem?.mediaId != section.trackKey) return
        if (!exo.isPlaying) return
        if (!SectionLoop.shouldWrap(section, exo.currentPosition)) return
        exo.seekTo(section.startMs)
    }
}
