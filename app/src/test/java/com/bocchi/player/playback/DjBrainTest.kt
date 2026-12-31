package com.bocchi.player.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DjBrainTest {

    private fun song(bpm: Double, key: Int = 0, drop: Long = -1, vocal: Float = 0f) =
        DjAnalysis.Song(
            bpm = bpm, beatMs = 60_000.0 / bpm,
            energy = List(60) { 0.8f }, dropMs = drop,
            keyCamelot = key, vocalish = vocal,
        )

    @Test fun personalitiesChangeRealParameters() {
        val lounge = DjBrain.style(DjBrain.Personality.LOUNGE)
        val festival = DjBrain.style(DjBrain.Personality.FESTIVAL)
        val wedding = DjBrain.style(DjBrain.Personality.WEDDING)
        assertTrue(lounge.scratchRate < festival.scratchRate)
        assertTrue(festival.fxIntensity > wedding.fxIntensity)
        assertTrue(lounge.transitionBeats > wedding.transitionBeats)
        assertTrue(festival.energyTarget > lounge.energyTarget)
    }

    @Test fun plannerNeverRepeatsTransition() {
        val a = song(128.0); val b = song(128.0, drop = 30_000)
        var last: DjBrain.Transition? = null
        repeat(20) { seed ->
            val plan = DjBrain.planTransition(
                seed.toLong(), DjBrain.Personality.CLUB, a, b, last, seed * 13,
            )
            assertNotEquals(last, plan.transition)
            last = plan.transition
        }
    }

    @Test fun plannerAvoidsScratchOverVocals() {
        val plan = DjBrain.planTransition(
            1, DjBrain.Personality.CLUB, song(120.0),
            song(120.0, drop = 10_000, vocal = 0.9f), null, 42,
        )
        assertNotEquals(DjBrain.Transition.SCRATCH, plan.transition)
    }

    @Test fun bpmDistanceFoldsHalfDouble() {
        assertEquals(0.0, DjBrain.bpmDistance(128.0, 64.0), 0.001)
        assertTrue(DjBrain.bpmDistance(128.0, 90.0) > 0.1)
        assertEquals(1.0, DjBrain.bpmDistance(0.0, 128.0), 0.001)
    }

    @Test fun keyDistanceCamelot() {
        assertEquals(0, DjBrain.keyDistance(0, 0))
        assertEquals(1, DjBrain.keyDistance(0, 12)) // same number, mode flip
        assertEquals(1, DjBrain.keyDistance(-1, 5)) // unknown neutral
    }

    @Test fun scratchPatternsAreBeatTimedAndDistinct() {
        val baby = DjBrain.pattern(DjBrain.ScratchTechnique.BABY, 500)
        val transform = DjBrain.pattern(DjBrain.ScratchTechnique.TRANSFORM, 500)
        assertEquals(1000L, baby.sumOf { it.millis })
        assertTrue(transform.any { it.gain == 0f })
        assertTrue(baby.all { it.gain == 1f })
        val stop = DjBrain.pattern(DjBrain.ScratchTechnique.VINYL_STOP, 500)
        assertEquals(0f, stop.last().velocity)
    }

    @Test fun pickNextPrefersCompatibleUnplayed() {
        val current = song(128.0, key = 0)
        val pick = DjBrain.pickNext(
            DjBrain.Personality.CLUB, current,
            listOf(
                DjBrain.Candidate(1, song(90.0, key = 6), played = false),
                DjBrain.Candidate(2, song(128.0, key = 0), played = false),
                DjBrain.Candidate(3, song(128.0, key = 0), played = true),
            ),
        )
        assertEquals(2, pick)
    }

    @Test fun energyStagesProgress() {
        assertEquals(
            DjBrain.EnergyStage.WARM_UP,
            DjBrain.energyStage(0, 0.4f, 0.8f),
        )
        assertEquals(
            DjBrain.EnergyStage.PEAK,
            DjBrain.energyStage(6, 0.9f, 0.8f),
        )
    }
}
