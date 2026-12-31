package com.bocchi.player.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class DjSoundsTest {
    @Test
    fun everyPadIsAudibleStereoAndNotClipping() {
        for (pad in DjSounds.pads) {
            val pcm = DjSounds.render(pad)
            assertTrue("$pad too short", pcm.size > 44_100)
            var peak = 0
            var sumSq = 0.0
            var stereoDiff = 0L
            for (i in pcm.indices) {
                peak = maxOf(peak, abs(pcm[i].toInt()))
                sumSq += pcm[i].toDouble() * pcm[i]
            }
            for (i in 0 until pcm.size / 2) {
                stereoDiff += abs(pcm[i * 2].toInt() - pcm[i * 2 + 1].toInt())
            }
            val rms = sqrt(sumSq / pcm.size)
            assertTrue("$pad peak $peak", peak in 20_000..32_767)
            assertTrue("$pad rms $rms", rms > 800.0)
            assertTrue("$pad is mono", stereoDiff > 0)
        }
    }

    @Test
    fun scratchAngleMapsExactlyToSongTime() {
        // 200 degrees = one second of song at 33 1/3 rpm.
        assertEquals(44_100.0, DjScratchBuffer.degreesToFrames(200f), 0.001)
        assertEquals(-22_050.0, DjScratchBuffer.degreesToFrames(-100f), 0.001)
        assertEquals(0.0, DjScratchBuffer.degreesToFrames(0f), 0.001)
    }
}
