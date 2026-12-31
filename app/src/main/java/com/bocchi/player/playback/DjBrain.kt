package com.bocchi.player.playback

import kotlin.math.abs
import kotlin.math.min

/**
 * AI DJ Brain: pure decision logic, no Android, no audio thread.
 *
 * Personalities, transition planning, scratch patterns, track
 * selection and energy staging live here as deterministic functions
 * of measured analysis ([DjAnalysis.Song]) so they are unit-testable
 * and never block playback. The LLM planner in [SmartDj] only picks
 * among options this brain already considers musical; execution is
 * local code in SmartDj/DjRemix. Nothing here claims a measurement
 * that was not made: unknown BPM/key score as neutral, never fake.
 */
object DjBrain {

    enum class Personality(val label: String) {
        WEDDING("Wedding"), CLUB("Club"), FESTIVAL("Festival"),
        LOUNGE("Lounge"), ADAPTIVE("Adaptive"),
    }

    /** Real performance parameters a personality drives. */
    data class Style(
        /** Probability a suitable moment gets a scratch, 0..1. */
        val scratchRate: Float,
        val scratchTechniques: List<ScratchTechnique>,
        /** Transition length in beats. */
        val transitionBeats: Int,
        /** Effects wetness ceiling 0..1. */
        val fxIntensity: Float,
        /** Target energy 0..1 the set steers toward. */
        val energyTarget: Float,
        /** Long blends (club) vs quick cuts (wedding/festival). */
        val longBlends: Boolean,
        val transitions: List<Transition>,
    )

    fun style(personality: Personality, energy: Float = 0.6f): Style = when (personality) {
        Personality.WEDDING -> Style(
            scratchRate = 0.35f,
            scratchTechniques = listOf(
                ScratchTechnique.BABY, ScratchTechnique.FORWARD,
                ScratchTechnique.BACKSPIN,
            ),
            transitionBeats = 8, fxIntensity = 0.35f, energyTarget = 0.75f,
            longBlends = false,
            transitions = listOf(
                Transition.SMOOTH_CROSSFADE, Transition.ECHO_OUT,
                Transition.DROP_SWAP, Transition.BACKSPIN,
            ),
        )
        Personality.CLUB -> Style(
            scratchRate = 0.7f,
            scratchTechniques = ScratchTechnique.entries.toList(),
            transitionBeats = 32, fxIntensity = 0.6f, energyTarget = 0.8f,
            longBlends = true,
            transitions = Transition.entries.toList(),
        )
        Personality.FESTIVAL -> Style(
            scratchRate = 0.55f,
            scratchTechniques = listOf(
                ScratchTechnique.BABY, ScratchTechnique.TRANSFORM,
                ScratchTechnique.FLARE, ScratchTechnique.BACKSPIN,
                ScratchTechnique.VINYL_STOP,
            ),
            transitionBeats = 16, fxIntensity = 0.8f, energyTarget = 0.95f,
            longBlends = false,
            transitions = listOf(
                Transition.DROP_SWAP, Transition.SCRATCH,
                Transition.BACKSPIN, Transition.ECHO_OUT,
                Transition.FILTER,
            ),
        )
        Personality.LOUNGE -> Style(
            scratchRate = 0.08f,
            scratchTechniques = listOf(ScratchTechnique.BABY),
            transitionBeats = 32, fxIntensity = 0.2f, energyTarget = 0.4f,
            longBlends = true,
            transitions = listOf(
                Transition.SMOOTH_CROSSFADE, Transition.BASS_SWAP,
                Transition.FILTER,
            ),
        )
        Personality.ADAPTIVE -> when {
            energy < 0.4f -> style(Personality.LOUNGE, energy)
            energy > 0.8f -> style(Personality.FESTIVAL, energy)
            else -> style(Personality.CLUB, energy)
        }
    }

    enum class Transition(val label: String) {
        SMOOTH_CROSSFADE("Smooth crossfade"),
        BASS_SWAP("Bass swap"),
        ECHO_OUT("Echo out"),
        BACKSPIN("Backspin"),
        SCRATCH("Scratch transition"),
        FILTER("Filter transition"),
        DROP_SWAP("Drop swap"),
    }

    /**
     * A cancellable transition plan: what, when, how long, and the
     * automation amounts execution applies. [id] lets the executor
     * drop a stale plan when conditions change.
     */
    data class TransitionPlan(
        val id: Long,
        val transition: Transition,
        val beats: Int,
        val scratch: ScratchTechnique?,
        val echo: Float,
        val filter: Float,
        val reverb: Float,
        val flanger: Float,
        /** Crossfader destination: -1 A, 0 centre, 1 B. */
        val faderTarget: Float,
        val reason: String,
    )

    /**
     * Pick the next transition from measured compatibility.
     * Never repeats [last] when an alternative exists.
     */
    fun planTransition(
        id: Long,
        personality: Personality,
        a: DjAnalysis.Song?,
        b: DjAnalysis.Song?,
        last: Transition?,
        seed: Int,
    ): TransitionPlan {
        val energy = b?.let { if (it.energy.isEmpty()) 0.6f else it.energy.average().toFloat() }
            ?: 0.6f
        val style = style(personality, energy)
        val bpmGap = bpmDistance(a?.bpm ?: 0.0, b?.bpm ?: 0.0)
        val keyGap = keyDistance(a?.keyCamelot ?: -1, b?.keyCamelot ?: -1)
        val compatible = bpmGap <= 0.06 && keyGap <= 1
        val hasDrop = (b?.dropMs ?: -1) > 0
        val vocalish = (b?.vocalish ?: 0f) > 0.6f

        val scored = style.transitions.map { t ->
            var score = when (t) {
                Transition.SMOOTH_CROSSFADE -> if (compatible) 3 else 1
                Transition.BASS_SWAP -> if (compatible && style.longBlends) 3 else 1
                Transition.ECHO_OUT -> if (!compatible || vocalish) 3 else 1
                Transition.BACKSPIN -> if (energy > 0.7f && compatible) 2 else 0
                Transition.SCRATCH -> if (hasDrop && !vocalish) 3 else 0
                Transition.FILTER -> if (style.longBlends) 2 else 1
                Transition.DROP_SWAP -> if (hasDrop && energy > 0.65f && compatible) 3 else 0
            }
            if (t == last) score -= 10 // never the same trick twice
            t to score
        }
        // Deterministic: highest score wins, ties break by the
        // personality's own order. Seed-picking among ties was the
        // "random stupid move" — same songs, different trick.
        // Phase 4 confidence gate: weak analysis never drives a
        // risky trick — safe smooth/echo transition instead.
        val confident = (a?.confidence ?: 0.0) >= 0.35 &&
            (b?.confidence ?: 0.0) >= 0.35
        val chosen = if (!confident) {
            if (compatible) Transition.SMOOTH_CROSSFADE else Transition.ECHO_OUT
        } else scored.maxByOrNull { it.second }!!.first
        // Scratch only where it is the move itself or lands on a
        // measured drop with no vocal over it — never by dice roll.
        val scratch = when {
            vocalish -> null
            chosen == Transition.SCRATCH -> style.scratchTechniques.first()
            chosen == Transition.DROP_SWAP && hasDrop ->
                ScratchTechnique.BABY
            chosen == Transition.BACKSPIN && energy > 0.75f ->
                ScratchTechnique.BACKSPIN
            else -> null
        }
        return TransitionPlan(
            id = id,
            transition = chosen,
            beats = style.transitionBeats,
            scratch = scratch,
            echo = if (chosen == Transition.ECHO_OUT) 0.4f else 0.12f * style.fxIntensity,
            filter = if (chosen == Transition.BASS_SWAP || chosen == Transition.FILTER) 0.6f else 0f,
            reverb = 0.15f * style.fxIntensity,
            flanger = if (chosen == Transition.FILTER) 0.35f * style.fxIntensity else 0f,
            // A transition ends on deck B, fully: ending at centre
            // (or 0.55/0.85) left deck A audible over the new track
            // after its outro. AI Remix rides back to centre itself
            // between moves; the session stays on B.
            faderTarget = 1f,
            reason = "${personality.label}: ${chosen.label}" +
                (if (compatible) " · keys/tempo fit" else " · tempo/key apart") +
                (if (hasDrop) " · drop ${(b!!.dropMs) / 1000}s" else ""),
        )
    }

    /** Relative BPM distance with half/double-time folding; 1 = unknown. */
    fun bpmDistance(a: Double, b: Double): Double {
        if (a <= 0 || b <= 0) return 1.0
        var ratio = a / b
        while (ratio > 1.5) ratio /= 2
        while (ratio < 0.75) ratio *= 2
        return abs(1.0 - ratio)
    }

    /** Camelot distance 0..6; unknown key = neutral 1. */
    fun keyDistance(a: Int, b: Int): Int {
        if (a < 0 || b < 0) return 1
        val na = a % 12; val nb = b % 12
        val wheel = min(abs(na - nb), 12 - abs(na - nb))
        val modeFlip = if ((a / 12) != (b / 12)) 1 else 0
        return (wheel + modeFlip).coerceAtMost(6)
    }

    // ---- Scratch engine patterns (real PCM, automated hand) ----

    enum class ScratchTechnique(val label: String) {
        BABY("Baby"), FORWARD("Forward"), BACKWARD("Backward"),
        TRANSFORM("Transform"), CHIRP("Chirp"), FLARE("Flare"),
        BACKSPIN("Backspin"), VINYL_STOP("Vinyl stop"),
    }

    /**
     * One automation step: hand velocity (deg/s, 200 = normal play)
     * and crossfader gain 0..1 for [millis]. Patterns are beat-timed:
     * [pattern] scales step durations to the measured beat.
     */
    data class ScratchStep(val velocity: Float, val gain: Float, val millis: Long)

    fun pattern(technique: ScratchTechnique, beatMs: Long): List<ScratchStep> {
        val beat = beatMs.coerceIn(300, 1000)
        val eighth = beat / 2
        fun s(v: Float, g: Float, ms: Long) = ScratchStep(v, g, ms)
        return when (technique) {
            // Rock the record back/forth over the same sound.
            ScratchTechnique.BABY -> listOf(
                s(900f, 1f, eighth), s(-900f, 1f, eighth),
                s(900f, 1f, eighth), s(-900f, 1f, eighth),
            )
            // Push forward open, pull back with the fader closed.
            ScratchTechnique.FORWARD -> listOf(
                s(1000f, 1f, eighth), s(-1000f, 0f, eighth),
                s(1000f, 1f, eighth), s(-1000f, 0f, eighth),
            )
            ScratchTechnique.BACKWARD -> listOf(
                s(-1000f, 1f, eighth), s(1000f, 0f, eighth),
                s(-1000f, 1f, eighth), s(1000f, 0f, eighth),
            )
            // Fader chops a steady drag into rhythmic slices.
            ScratchTechnique.TRANSFORM -> (0 until 8).map { i ->
                s(if (i % 2 == 0) 700f else -700f, if (i % 4 < 2) 1f else 0f, beat / 4)
            }
            // Forward open, close mid-push, pull back closed, open.
            ScratchTechnique.CHIRP -> listOf(
                s(1100f, 1f, eighth / 2), s(1100f, 0f, eighth / 2),
                s(-1100f, 0f, eighth / 2), s(-1100f, 1f, eighth / 2),
                s(1100f, 1f, eighth / 2), s(1100f, 0f, eighth / 2),
                s(-1100f, 0f, eighth / 2), s(-1100f, 1f, eighth / 2),
            )
            // One forward stroke, fader clicks twice inside it.
            ScratchTechnique.FLARE -> listOf(
                s(900f, 1f, beat / 4), s(900f, 0f, beat / 4),
                s(900f, 1f, beat / 4), s(-900f, 0f, beat / 4),
                s(900f, 1f, beat / 4), s(900f, 0f, beat / 4),
                s(900f, 1f, beat / 4), s(-900f, 0f, beat / 4),
            )
            // Hard throw backwards, decaying.
            ScratchTechnique.BACKSPIN -> listOf(
                s(-2400f, 1f, beat / 2), s(-1600f, 1f, beat / 2),
                s(-900f, 1f, beat / 2), s(-400f, 1f, beat / 2),
            )
            // Power cut: rate ramps to a stop.
            ScratchTechnique.VINYL_STOP -> listOf(
                s(200f, 1f, beat / 2), s(120f, 1f, beat / 2),
                s(50f, 1f, beat / 2), s(0f, 1f, beat / 2),
            )
        }
    }

    // ---- Track selection + energy staging ----

    enum class EnergyStage(val label: String) {
        WARM_UP("Warm-up"), BUILD_UP("Build-up"), PEAK("Peak"),
        HIGH("High energy"), COOL_DOWN("Cooldown"),
    }

    /** Stage from session progress and current energy. */
    fun energyStage(trackIndex: Int, energy: Float, target: Float): EnergyStage = when {
        trackIndex < 2 && energy < target -> EnergyStage.WARM_UP
        energy >= 0.85f -> EnergyStage.PEAK
        energy >= target -> EnergyStage.HIGH
        energy < target - 0.25f -> EnergyStage.BUILD_UP
        else -> EnergyStage.COOL_DOWN
    }

    data class Candidate(
        val index: Int,
        val analysis: DjAnalysis.Song?,
        val played: Boolean,
    )

    /**
     * Score queue candidates for the next deck-B load: BPM/key fit,
     * energy toward the personality target, unplayed first. Unknown
     * analysis is neutral — selection never invents a measurement.
     */
    fun pickNext(
        personality: Personality,
        current: DjAnalysis.Song?,
        candidates: List<Candidate>,
    ): Int? {
        if (candidates.isEmpty()) return null
        val target = style(personality).energyTarget
        return candidates.maxByOrNull { c ->
            var score = if (c.played) -5.0 else 0.0
            val a = c.analysis
            if (a?.usable == true && current?.usable == true) {
                score += (1.0 - bpmDistance(current.bpm, a.bpm).coerceAtMost(1.0)) * 3
                score += (1.0 - keyDistance(current.keyCamelot, a.keyCamelot) / 6.0) * 2
                val e = if (a.energy.isEmpty()) target else a.energy.average().toFloat()
                score += (1.0 - abs(e - target)) * 2
            }
            score
        }?.index
    }
}
