package com.bocchi.player.playback

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Professional headphone cue (split cue). Real channel routing in
 * each deck's audio processor: master (deck A) and cue (deck B by
 * default) are sent to separate ears, so deck B can be prepared —
 * tempo, EQ, scratch — while deck A plays to the room. Gains ramp
 * click-free inside DjFxProcessor. Cue never touches the queue,
 * playback state or the crossfader position; it only floors the
 * cue deck's volume so it stays audible in the headphones even
 * with the crossfader fully across.
 *
 * Honest limit: this needs stereo output. Mono speakers and some
 * Bluetooth routes collapse channels, and then split cue cannot
 * separate the ears — the UI says so.
 */
object DjCue {
    enum class Mode(val label: String) {
        OFF("Off"), SPLIT("Split"), REVERSE("Reverse"),
        CUE_ONLY("Cue only"), BLEND("Blend"),
    }

    data class State(
        val mode: Mode = Mode.OFF,
        /** true = cue deck B (prepare incoming), false = cue deck A. */
        val cueIsB: Boolean = true,
        val cueVolume: Float = 0.9f,
        val blend: Float = 0.5f,
        /** Jog/scratch sensitivity 0.5..2. */
        val sensitivity: Float = 1f,
    ) {
        val active: Boolean get() = mode != Mode.OFF
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    /**
     * Pure routing table: returns (deckA left/right, deckB left/right).
     * Master is deck A, cue is the chosen deck; when cue is A the
     * roles swap so A is the prepared deck in the cue ear.
     */
    fun gainsFor(s: State): Pair<Pair<Float, Float>, Pair<Float, Float>> {
        val cue = s.cueVolume.coerceIn(0f, 1f)
        // (masterL, masterR, cueL, cueR)
        val m = when (s.mode) {
            Mode.OFF -> floatArrayOf(1f, 1f, 1f, 1f)
            Mode.SPLIT -> floatArrayOf(1f, 0f, 0f, cue)
            Mode.REVERSE -> floatArrayOf(0f, 1f, cue, 0f)
            Mode.CUE_ONLY -> floatArrayOf(0f, 0f, cue, cue)
            Mode.BLEND -> {
                val b = s.blend.coerceIn(0f, 1f)
                floatArrayOf(1f - b, 1f - b, b * cue, b * cue)
            }
        }
        val master = m[0] to m[1]
        val cueGains = m[2] to m[3]
        return if (s.cueIsB) master to cueGains else cueGains to master
    }

    private fun apply() {
        val (a, b) = gainsFor(_state.value)
        DjDeckAFx.processor.leftGain = a.first
        DjDeckAFx.processor.rightGain = a.second
        DjRemix.setCueGains(b.first, b.second)
    }

    fun setMode(mode: Mode) { _state.value = _state.value.copy(mode = mode); apply() }
    fun setCueIsB(isB: Boolean) { _state.value = _state.value.copy(cueIsB = isB); apply() }
    fun setCueVolume(v: Float) {
        _state.value = _state.value.copy(cueVolume = v.coerceIn(0f, 1f)); apply()
    }
    fun setBlend(v: Float) {
        _state.value = _state.value.copy(blend = v.coerceIn(0f, 1f)); apply()
    }
    fun setSensitivity(v: Float) {
        _state.value = _state.value.copy(sensitivity = v.coerceIn(0.5f, 2f))
    }
    fun reset() { _state.value = State(); apply() }

    /** Volume floor so the cue deck is audible in headphones. */
    fun floorFor(deckIsB: Boolean): Float {
        val s = _state.value
        if (!s.active || s.cueIsB != deckIsB) return 0f
        return (s.cueVolume * 0.9f).coerceIn(0f, 1f)
    }
}
