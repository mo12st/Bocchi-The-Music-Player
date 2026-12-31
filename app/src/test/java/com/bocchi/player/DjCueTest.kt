package com.bocchi.player

import com.bocchi.player.playback.DjCue
import org.junit.Assert.assertEquals
import org.junit.Test

class DjCueTest {
    @Test fun splitMasterLeftCueRight() {
        val (a, b) = DjCue.gainsFor(
            DjCue.State(mode = DjCue.Mode.SPLIT, cueIsB = true, cueVolume = 0.8f),
        )
        assertEquals(1f to 0f, a)
        assertEquals(0f to 0.8f, b)
    }

    @Test fun reverseAndCueSourceA() {
        val (a, b) = DjCue.gainsFor(
            DjCue.State(mode = DjCue.Mode.REVERSE, cueIsB = false, cueVolume = 1f),
        )
        assertEquals(1f to 0f, a) // cue A left
        assertEquals(0f to 1f, b) // master (B) right
    }

    @Test fun offIsUnityAndBlendSplits() {
        val (a, b) = DjCue.gainsFor(DjCue.State())
        assertEquals(1f to 1f, a); assertEquals(1f to 1f, b)
        val (a2, b2) = DjCue.gainsFor(
            DjCue.State(mode = DjCue.Mode.BLEND, blend = 0.25f, cueVolume = 1f),
        )
        assertEquals(0.75f to 0.75f, a2)
        assertEquals(0.25f to 0.25f, b2)
    }
}
