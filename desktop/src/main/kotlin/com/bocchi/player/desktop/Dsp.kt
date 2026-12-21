package com.bocchi.player.desktop

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The desktop's equalizer and 8D, on the PCM the engine feeds its line.
 *
 * Ten peaking bands at the ISO octave centres, each a biquad built from its own
 * gain, so a band moves the frequencies around it and leaves the rest alone.
 * 8D is the effect the phone's mode is named after: a slow rotation of the
 * stereo image around the head, with the opposite channel's tail folded in so
 * the rotation is audible in both ears rather than a pan knob.
 *
 * Everything here is plain arithmetic on 16-bit little-endian frames, which is
 * the one format the engine decodes to, so the chain never has to guess.
 */
class DspChain(private val sampleRate: Float) {

    /** The ten centres, in Hz. ISO octaves from 31 Hz to 16 kHz. */
    val centres = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1_000f, 2_000f, 4_000f, 8_000f, 16_000f)

    /** Per-band gains in dB, the same order as [centres]. */
    @Volatile
    var gainsDb: FloatArray = FloatArray(centres.size)

    @Volatile
    var enabled: Boolean = false

    @Volatile
    var eightD: Boolean = false

    private val filters = Array(centres.size) { Biquad() }
    private var lastGains = FloatArray(centres.size) { Float.NaN }

    // 8D state: a short cross delay and the rotation phase.
    private val delayFrames = (0.012f * sampleRate).toInt().coerceAtLeast(1)
    private val delayL = FloatArray(delayFrames)
    private val delayR = FloatArray(delayFrames)
    private var delayAt = 0
    private var phase = 0.0

    /** Rebuilds the biquads when a gain changed; cheap enough to call per chunk. */
    private fun syncFilters() {
        val g = gainsDb
        for (i in g.indices) {
            if (g[i] != lastGains[i]) {
                filters[i].peaking(centres[i], sampleRate, q = 1.41f, gainDb = g[i])
                lastGains[i] = g[i]
            }
        }
    }

    /**
     * Processes [frames] frames in place. [pcm] is 16-bit little-endian, and
     * [frames] counts stereo frames, not bytes.
     */
    fun process(pcm: ByteArray, offset: Int, length: Int) {
        if (!enabled && !eightD) return
        syncFilters()
        var i = offset
        val end = offset + length - 3
        while (i <= end) {
            var l = readSample(pcm, i)
            var r = readSample(pcm, i + 2)

            if (enabled) {
                for (f in filters) {
                    l = f.left(l)
                    r = f.right(r)
                }
            }

            if (eightD) {
                // A 12 ms tail of the opposite channel, and a slow rotation
                // around the head: at 0.09 Hz a full turn takes about eleven
                // seconds, which is the speed the mode is known for.
                val tailL = delayL[delayAt]
                val tailR = delayR[delayAt]
                delayL[delayAt] = l
                delayR[delayAt] = r
                delayAt = (delayAt + 1) % delayFrames

                val angle = phase
                val pan = sin(angle).toFloat()   // -1 left .. +1 right
                val wide = 0.55f + 0.45f * cos(angle).toFloat()
                val leftOut = (l * (1f - 0.35f * pan) + tailR * 0.28f * wide)
                val rightOut = (r * (1f + 0.35f * pan) + tailL * 0.28f * wide)
                l = leftOut
                r = rightOut
                phase += 2.0 * PI * 0.09 / sampleRate
                if (phase > 2.0 * PI) phase -= 2.0 * PI
            }

            writeSample(pcm, i, l)
            writeSample(pcm, i + 2, r)
            i += 4
        }
    }

    private fun readSample(pcm: ByteArray, at: Int): Float {
        val lo = pcm[at].toInt() and 0xFF
        val hi = pcm[at + 1].toInt()
        return ((hi shl 8) or lo).toShort() / 32768f
    }

    private fun writeSample(pcm: ByteArray, at: Int, value: Float) {
        val v = (value.coerceIn(-1f, 1f) * 32767f).toInt()
        pcm[at] = (v and 0xFF).toByte()
        pcm[at + 1] = ((v shr 8) and 0xFF).toByte()
    }
}

/**
 * One peaking band, as a pair of biquads so the channels keep separate state.
 * The coefficients are RBJ's audio-EQ cookbook: a peak at [frequency] of [q]
 * with [gainDb] of lift or cut, and unity everywhere else.
 */
class Biquad {
    private var b0 = 1f
    private var b1 = 0f
    private var b2 = 0f
    private var a1 = 0f
    private var a2 = 0f

    private var x1L = 0f
    private var x2L = 0f
    private var y1L = 0f
    private var y2L = 0f
    private var x1R = 0f
    private var x2R = 0f
    private var y1R = 0f
    private var y2R = 0f

    fun peaking(frequency: Float, sampleRate: Float, q: Float, gainDb: Float) {
        val a = Math.pow(10.0, gainDb / 40.0)
        val w0 = 2.0 * PI * frequency / sampleRate
        val alpha = sin(w0) / (2.0 * q)
        val cosw = cos(w0)

        val b0n = 1 + alpha * a
        val b1n = -2 * cosw
        val b2n = 1 - alpha * a
        val a0n = 1 + alpha / a
        val a1n = -2 * cosw
        val a2n = 1 - alpha / a

        b0 = (b0n / a0n).toFloat()
        b1 = (b1n / a0n).toFloat()
        b2 = (b2n / a0n).toFloat()
        a1 = (a1n / a0n).toFloat()
        a2 = (a2n / a0n).toFloat()
    }

    fun left(x: Float): Float {
        val y = b0 * x + b1 * x1L + b2 * x2L - a1 * y1L - a2 * y2L
        x2L = x1L; x1L = x
        y2L = y1L; y1L = y
        return y
    }

    fun right(x: Float): Float {
        val y = b0 * x + b1 * x1R + b2 * x2R - a1 * y1R - a2 * y2R
        x2R = x1R; x1R = x
        y2R = y1R; y1R = y
        return y
    }
}

/** The presets, in dB per band, in [DspChain.centres] order. */
enum class EqPreset(val labelKey: String, val gains: FloatArray) {
    FLAT("eq_preset_flat", floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
    BASS("eq_preset_bass_boost", floatArrayOf(9f, 7f, 5f, 2f, 0f, 0f, 0f, 0f, 0f, 0f)),
    VOCAL("eq_preset_vocal", floatArrayOf(-2f, -1f, 0f, 2f, 4f, 5f, 4f, 2f, 0f, -1f)),
    ROCK("eq_preset_rock", floatArrayOf(5f, 4f, 2f, -1f, -2f, 0f, 2f, 4f, 5f, 5f)),
    JAZZ("eq_preset_jazz", floatArrayOf(4f, 3f, 1f, 2f, -1f, -1f, 0f, 1f, 3f, 4f)),
    CLASSICAL("eq_preset_classical", floatArrayOf(3f, 2f, 0f, 0f, 0f, 0f, -1f, 0f, 2f, 3f)),
    LOUD("eq_preset_treble_boost", floatArrayOf(6f, 5f, 3f, 1f, 0f, -1f, 0f, 2f, 4f, 6f)),
    ;

    companion object {
        fun byName(name: String?): EqPreset =
            entries.firstOrNull { it.name == name } ?: FLAT

        /** A preset's gains, padded or trimmed to ten bands. */
        fun eqPresetFor(preset: EqPreset): FloatArray =
            FloatArray(10) { preset.gains.getOrElse(it) { 0f } }
    }
}

/** A sine's level through the chain, in dB, for the probe that proves a band works. */
fun measureBandGainDb(chain: DspChain, frequency: Float, sampleRate: Float): Double {
    val frames = (sampleRate * 0.5f).toInt()
    val pcm = ByteArray(frames * 4)
    var i = 0
    var n = 0
    while (i < pcm.size) {
        val v = (sin(2.0 * PI * frequency * n / sampleRate) * 0.25 * 32767).toInt()
        pcm[i] = (v and 0xFF).toByte()
        pcm[i + 1] = ((v shr 8) and 0xFF).toByte()
        pcm[i + 2] = pcm[i]
        pcm[i + 3] = pcm[i + 1]
        i += 4
        n++
    }
    // Let the filters settle, then measure the tail.
    chain.process(pcm, 0, pcm.size)
    val start = pcm.size / 2
    var sum = 0.0
    var count = 0
    var at = start - (start % 4)
    while (at < pcm.size) {
        val lo = pcm[at].toInt() and 0xFF
        val hi = pcm[at + 1].toInt()
        val s = ((hi shl 8) or lo).toShort() / 32768.0
        sum += s * s
        count++
        at += 4
    }
    val rms = sqrt(sum / count.coerceAtLeast(1))
    val reference = 0.25 / sqrt(2.0)
    return 20.0 * kotlin.math.log10(abs(rms) / reference)
}
