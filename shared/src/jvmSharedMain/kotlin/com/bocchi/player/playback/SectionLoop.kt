package com.bocchi.player.playback

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * One stretch of one track, played on repeat — what the player calls a section
 * loop, and what an old cassette deck called A-B.
 *
 * [trackKey] is the song's identity, not its position in the queue: the same
 * track can come round again later, and a loop that outlives the queue entry
 * belongs to the song, not to the slot it was in. See [SectionLoop.active].
 */
data class LoopSection(
    val trackKey: String,
    val startMs: Long,
    val endMs: Long,
) {
    val lengthMs: Long get() = (endMs - startMs).coerceAtLeast(0L)

    /** Where a playhead inside the section is, as a fraction of it. */
    fun fractionOf(positionMs: Long): Float {
        if (lengthMs <= 0L) return 0f
        return ((positionMs - startMs).toFloat() / lengthMs).coerceIn(0f, 1f)
    }
}

/**
 * The loop that is armed right now, if any — process-wide, because the thing
 * that enforces it is the playback service and the thing that sets it is the
 * player screen, and they are not the same object graph.
 *
 * Deliberately not a playback setting: it is one transient decision about one
 * track, so it lives here rather than in [com.bocchi.player.data.settings]. The
 * screen remembers it per track and re-arms it on the way back in; this object
 * only carries the live one.
 */
object SectionLoop {

    /**
     * Shortest loop worth arming. Below this the wrap is faster than the seek
     * itself, so the player spends its time seeking and never plays.
     */
    const val MIN_LENGTH_MS = 1_000L

    /** Nothing wraps later than this into the section, so a B at the very end still loops. */
    const val WRAP_EARLY_MS = 60L

    private val _active = MutableStateFlow<LoopSection?>(null)

    /** The armed section, or null. Read by the service's ticker and by the player UI. */
    val active: StateFlow<LoopSection?> = _active.asStateFlow()

    /** Arms [section], or disarms when it is too short to be a loop. */
    fun arm(section: LoopSection) {
        _active.value = section.takeIf { it.lengthMs >= MIN_LENGTH_MS }
    }

    fun clear() {
        _active.value = null
    }

    /** The section for [trackKey], if the armed one is this track's. */
    fun activeFor(trackKey: String): LoopSection? =
        _active.value?.takeIf { it.trackKey == trackKey }

    /**
     * Whether a playhead at [positionMs] should be sent back to the start of
     * [section] instead of being allowed to play on.
     *
     * Pure, so the wrap rule can be tested without a player. It wraps at the
     * end of the section, [WRAP_EARLY_MS] early so the last fraction of a
     * second is not played over the seek — and it wraps from *anywhere* past
     * that point, which covers the listener scrubbing beyond B: a loop that is
     * armed but not holding the playhead is not a loop, and staying quiet about
     * it is how a "broken" repeat gets reported.
     *
     * A playhead *before* the section start is left alone on purpose. That is
     * the intro playing into the section, which is what pressing play at the
     * top of a looped track should do.
     */
    fun shouldWrap(section: LoopSection, positionMs: Long): Boolean =
        positionMs >= section.endMs - WRAP_EARLY_MS
}
