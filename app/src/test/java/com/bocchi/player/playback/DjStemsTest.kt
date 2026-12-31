package com.bocchi.player.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DjStemsTest {
    @Test
    fun wienerMaskIsSoftAndBounded() {
        assertEquals(0f, DjStems.wienerMask(1f, 0f), 1e-6f)
        assertEquals(1f, DjStems.wienerMask(1f, 1f), 1e-6f)
        // Half vocal magnitude is a quarter of the power, not a
        // sharpened near-binary decision.
        assertEquals(0.2f, DjStems.wienerMask(1f, 0.5f), 1e-6f)
        // A prediction above the mix clamps instead of exceeding 1.
        assertEquals(1f, DjStems.wienerMask(0.5f, 2f), 1e-6f)
        assertEquals(0f, DjStems.wienerMask(0f, 0f), 1e-6f)
    }

    @Test
    fun maskSmoothingRemovesIsolatedSpike() {
        val bins = 2049
        val frames = 960
        val mask = FloatArray(2 * bins * frames)
        val spike = (0 * bins + 100) * frames + 100
        mask[spike] = 1f
        DjStems.smoothMask(mask, FloatArray(mask.size))
        // The spike spreads to its neighbours instead of staying a
        // single-bin musical-noise chirp.
        assertTrue(mask[spike] < 0.3f)
        assertTrue(mask[spike + 1] > 0f)
        assertTrue(mask[spike + frames] > 0f)
        assertTrue(mask.all { it in 0f..1f })
    }
}
