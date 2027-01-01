package com.bocchi.player.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

/**
 * DJ sound pads in the glossy synth-pop / R&B style of the reference
 * track Mostafa pointed at (ENHYPEN "XO"): ~100 BPM feel, warm and
 * musical, every pad tuned to one key (F major pentatonic), short
 * tight transients, soft vinyl texture underneath, nothing harsh or
 * stadium-loud. A pad should sit inside a pop mix like a producer
 * tag / vocal chop, not shout over it.
 *
 * Phase is always integrated sample by sample (phase += f/RATE).
 * Writing sin(2π·f(t)·t) with a time-varying f — the old siren — is
 * not a sweep at all, it is a chirp whose pitch is wrong everywhere.
 */
object DjSounds {
    private const val RATE = 44_100
    val pads = listOf("Air horn", "Siren", "Scratch", "Laser", "Drop", "Clap", "Riser", "Brake")

    fun play(name: String) {
        Thread {
            val samples = render(name)
            runCatching {
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder().setSampleRate(RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build(),
                    )
                    .setBufferSizeInBytes(samples.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC).build()
                track.write(samples, 0, samples.size)
                track.play()
                Thread.sleep(samples.size / 2 * 1000L / RATE + 150)
                track.release()
            }
        }.apply { isDaemon = true; start() }
    }

    /** Interleaved stereo PCM16. Internal so unit tests can measure it. */
    internal fun render(name: String): ShortArray {
        val seconds = when (name) {
            "Air horn" -> 0.8; "Siren" -> 1.2; "Scratch" -> 1.2; "Laser" -> 0.55
            "Drop" -> 1.1; "Clap" -> 0.8; "Riser" -> 1.2; "Brake" -> 1.0
            else -> 0.5
        }
        val n = (RATE * seconds).toInt()
        val left = DoubleArray(n)
        val right = DoubleArray(n)
        when (name) {
            "Air horn" -> airHorn(left, right)
            "Siren" -> siren(left, right)
            "Scratch" -> scratchPad(left, right)
            "Laser" -> laser(left, right)
            "Drop" -> drop(left, right)
            "Clap" -> clap(left, right)
            "Riser" -> riser(left, right)
            "Brake" -> brake(left, right)
        }
        // Reverb send, stereo decorrelated, then master.
        val wetL = reverb(left, seed = 101)
        val wetR = reverb(right, seed = 202)
        val wetGain = when (name) { "Clap", "Air horn" -> 0.20; "Laser", "Scratch", "Drop" -> 0.08; else -> 0.14 }
        // Warmth: gentle top roll-off so nothing fizzes over a pop mix.
        val warmL = Biquad.lowPass(9500.0, 0.6); val warmR = Biquad.lowPass(9500.0, 0.6)
        for (i in 0 until n) { left[i] = warmL.process(left[i]); right[i] = warmR.process(right[i]) }
        var peak = 0.0
        for (i in 0 until n) {
            left[i] = tanh(left[i] + wetL[i] * wetGain)
            right[i] = tanh(right[i] + wetR[i] * wetGain)
            peak = max(peak, max(abs(left[i]), abs(right[i])))
        }
        val gain = if (peak > 0.01) 0.82 / peak else 1.0
        val out = ShortArray(n * 2)
        val fade = (RATE * 0.005).toInt()
        for (i in 0 until n) {
            val env = min(1.0, min(i, n - 1 - i).toDouble() / fade)
            out[i * 2] = (left[i] * gain * env * 32767).toInt().coerceIn(-32768, 32767).toShort()
            out[i * 2 + 1] = (right[i] * gain * env * 32767).toInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    // ---- pads -------------------------------------------------------

    /** Warm synth-brass stab, F major chord, producer-tag short. */
    private fun airHorn(l: DoubleArray, r: DoubleArray) {
        val notes = doubleArrayOf(174.61, 220.0, 261.63, 349.23) // F3 A3 C4 F4
        val phases = DoubleArray(notes.size * 2)
        val lp = Biquad.lowPass(2600.0, 0.8); val lpR = Biquad.lowPass(2750.0, 0.8)
        for (i in l.indices) {
            val t = i.toDouble() / RATE; val dur = l.size.toDouble() / RATE
            val env = min(1.0, t / 0.018) * exp(-2.6 * t) *
                if (t > dur - 0.08) max(0.0, (dur - t) / 0.08) else 1.0
            var mono = 0.0
            for (k in notes.indices) for (d in 0..1) {
                phases[k * 2 + d] += notes[k] * (if (d == 0) 0.999 else 1.001) / RATE
                mono += (saw(phases[k * 2 + d]) * 0.55 + triangle(phases[k * 2 + d]) * 0.45) / (notes.size * 2)
            }
            l[i] = lp.process(mono * 1.7) * env; r[i] = lpR.process(mono * 1.7) * env
        }
    }

    /** Melodic two-note synth glide (vocal-chop siren), F5 to C5. */
    private fun siren(l: DoubleArray, r: DoubleArray) {
        var phase = 0.0
        val lp = Biquad.lowPass(5200.0, 0.7); val lpR = Biquad.lowPass(5200.0, 0.7)
        for (i in l.indices) {
            val t = i.toDouble() / RATE; val dur = l.size.toDouble() / RATE
            val x = (t / dur).coerceIn(0.0, 1.0)
            // Two glossy glides per pad, like a pop vocal run.
            val glide = 0.5 + 0.5 * sin(2 * PI * 1.7 * t - PI / 2)
            val f = 523.25 * (698.46 / 523.25).pow(glide) *
                (1.0 + 0.006 * sin(2 * PI * 5.2 * t))
            phase += f / RATE
            val env = min(1.0, t / 0.04) * (1.0 - 0.35 * x) *
                if (t > dur - 0.18) max(0.0, (dur - t) / 0.18) else 1.0
            val src = (sin(2 * PI * phase) * 0.72 + triangle(phase) * 0.28) * env
            l[i] = lp.process(src) * 0.95; r[i] = lpR.process(src) * 0.88
        }
    }

    /**
     * Baby scratch at the reference tempo (100 BPM): a tonal "wikka"
     * body (formant-filtered saw whose pitch follows hand speed) over
     * soft vinyl surface, chopped like a crossfader on the beat.
     */
    private fun scratchPad(l: DoubleArray, r: DoubleArray) {
        val rnd = Random(9)
        val bp = Biquad.bandPass(900.0, 1.1); val bpR = Biquad.bandPass(980.0, 1.1)
        var phase = 0.0; var lp = 0.0
        val beat = 60.0 / 100.0
        for (i in l.indices) {
            val t = i.toDouble() / RATE; val dur = l.size.toDouble() / RATE
            // Hand rocks twice per beat, easing in and out.
            val vel = sin(2 * PI * (2.0 / beat) * t) * min(1.0, t / 0.08) * exp(-0.55 * t)
            val speed = abs(vel)
            // Tonal body: pitch bends with the hand, F4 centre.
            phase += 349.23 * (0.55 + 1.15 * speed) / RATE
            bp.setBandPass(650.0 + 1500.0 * speed, 1.1)
            bpR.setBandPass(710.0 + 1600.0 * speed, 1.1)
            val noise = rnd.nextDouble() * 2 - 1
            lp += (noise - lp) * 0.35
            // Crossfader chop on 16ths at 100 BPM.
            val chop = if ((t / (beat / 4)) % 1.0 < 0.72) 1.0 else 0.18
            val body = (saw(phase) * 0.8 + lp * 0.35) * speed.pow(1.25) * chop *
                if (t > dur - 0.08) max(0.0, (dur - t) / 0.08) else 1.0
            l[i] = bp.process(body) * 2.1; r[i] = bpR.process(body) * 2.1
        }
    }

    /** Glossy synth zap diving through the pentatonic, soft tail. */
    private fun laser(l: DoubleArray, r: DoubleArray) {
        var phase = 0.0
        val lp = Biquad.lowPass(6000.0, 0.7)
        for (i in l.indices) {
            val t = i.toDouble() / RATE
            val f = 1396.91 * exp(-4.6 * t) + 174.61 // F6 -> F3
            phase += f / RATE
            val src = (sin(2 * PI * phase) * 0.8 + triangle(phase) * 0.2) * exp(-4.4 * t)
            val v = lp.process(src) * 0.95
            l[i] = v; r[i] = v * 0.92
        }
    }

    /** Sub drop: pitch-diving sine with click transient and weight. */
    private fun drop(l: DoubleArray, r: DoubleArray) {
        var phase = 0.0
        val rnd = Random(3)
        var noiseLp = 0.0
        for (i in l.indices) {
            val t = i.toDouble() / RATE
            val f = 174.61 * exp(-3.4 * t) + 43.65 // F3 -> F1
            phase += f / RATE
            noiseLp += ((rnd.nextDouble() * 2 - 1) - noiseLp) * 0.35
            val click = noiseLp * exp(-90.0 * t) * 0.8
            val body = sin(2 * PI * phase) * min(1.0, t / 0.008) * exp(-2.1 * t)
            val v = body + click
            l[i] = v; r[i] = v
        }
    }

    /** Hand clap: four band-passed noise bursts then a diffuse tail. */
    private fun clap(l: DoubleArray, r: DoubleArray) {
        val rnd = Random(13)
        val bp = Biquad.bandPass(1250.0, 1.15)
        val bpR = Biquad.bandPass(1350.0, 1.15)
        val bursts = doubleArrayOf(0.0, 0.011, 0.023, 0.036)
        for (i in l.indices) {
            val t = i.toDouble() / RATE
            var env = exp(-9.0 * max(0.0, t - 0.036)) * 0.55 // room tail
            for (b in bursts) if (t >= b) env += exp(-260.0 * (t - b))
            val noise = rnd.nextDouble() * 2 - 1
            val noiseR = rnd.nextDouble() * 2 - 1
            l[i] = bp.process(noise) * env * 1.35
            r[i] = bpR.process(noiseR) * env * 1.35
        }
    }

    /** Synth arp riser climbing F pentatonic into the drop point. */
    private fun riser(l: DoubleArray, r: DoubleArray) {
        val rnd = Random(17)
        val scale = doubleArrayOf(174.61, 196.0, 220.0, 261.63, 293.66, 349.23, 392.0, 440.0, 523.25, 587.33, 698.46)
        var phase = 0.0
        val lp = Biquad.lowPass(3200.0, 0.7); val lpR = Biquad.lowPass(3400.0, 0.7)
        for (i in l.indices) {
            val t = i.toDouble() / RATE; val dur = l.size.toDouble() / RATE
            val x = (t / dur).coerceIn(0.0, 1.0)
            // 16th notes at 100 BPM, stepping up the scale.
            val step = ((t / 0.15).toInt()).coerceAtMost(scale.size - 1)
            val f = scale[step] * 2
            phase += f / RATE
            val inStep = (t / 0.15) % 1.0
            val pluck = exp(-7.0 * inStep)
            val src = (triangle(phase) * 0.75 + sin(2 * PI * phase) * 0.25) * pluck *
                (0.25 + 0.75 * x) + (rnd.nextDouble() * 2 - 1) * 0.05 * x
            val cut = if (t > dur - 0.03) max(0.0, (dur - t) / 0.03) else 1.0
            l[i] = lp.process(src) * cut; r[i] = lpR.process(src) * cut * 0.94
        }
    }

    /** Vinyl brake: warm F chord + soft surface winding down. */
    private fun brake(l: DoubleArray, r: DoubleArray) {
        val rnd = Random(19)
        var phase = 0.0; var phase2 = 0.0
        val lp = Biquad.lowPass(3800.0, 0.7); val lpR = Biquad.lowPass(3800.0, 0.7)
        for (i in l.indices) {
            val t = i.toDouble() / RATE; val dur = l.size.toDouble() / RATE
            val speed = exp(-2.9 * t)
            phase += 174.61 * speed / RATE
            phase2 += 261.63 * speed / RATE
            lp.setLowPass(420.0 + 3400.0 * speed, 0.7)
            lpR.setLowPass(440.0 + 3400.0 * speed, 0.7)
            val src = (triangle(phase) * 0.55 + triangle(phase2) * 0.4 +
                (rnd.nextDouble() * 2 - 1) * 0.07 * speed) *
                min(1.0, t / 0.01) * if (t > dur - 0.12) max(0.0, (dur - t) / 0.12) else 1.0
            l[i] = lp.process(src) * 1.35; r[i] = lpR.process(src) * 1.35
        }
    }

    // ---- DSP helpers ------------------------------------------------

    private fun saw(phase: Double): Double {
        val p = phase - kotlin.math.floor(phase)
        // PolyBLEP-ish softening: one harmonic roll-off step.
        return (2.0 * p - 1.0) * 0.82 + sin(2 * PI * p) * 0.18
    }

    private fun square(phase: Double): Double {
        val p = phase - kotlin.math.floor(phase)
        return tanh(3.0 * sin(2 * PI * p))
    }

    private fun triangle(phase: Double): Double {
        val p = phase - kotlin.math.floor(phase)
        return if (p < 0.5) 4.0 * p - 1.0 else 3.0 - 4.0 * p
    }

    /** Schroeder reverb: 4 feedback combs into 2 series allpasses. */
    private fun reverb(input: DoubleArray, seed: Int): DoubleArray {
        val combMs = doubleArrayOf(29.7, 31.1, 34.5, 37.9)
        val combs = combMs.map { ms ->
            val size = (RATE * ms / 1000).toInt()
            DoubleArray(size) to 0
        }.toMutableList()
        val allpassMs = doubleArrayOf(5.0, 1.7)
        val allpasses = allpassMs.map { ms ->
            DoubleArray((RATE * ms / 1000).toInt()) to 0
        }.toMutableList()
        val out = DoubleArray(input.size)
        val rnd = Random(seed)
        val jitter = rnd.nextDouble() * 0.02
        for (i in input.indices) {
            var sum = 0.0
            for (c in combs.indices) {
                val (buf, idx) = combs[c]
                val y = buf[idx]
                buf[idx] = input[i] + y * (0.78 - jitter)
                combs[c] = buf to (idx + 1) % buf.size
                sum += y
            }
            var v = sum * 0.25
            for (a in allpasses.indices) {
                val (buf, idx) = allpasses[a]
                val y = buf[idx] - 0.5 * v
                buf[idx] = v + 0.5 * y
                allpasses[a] = buf to (idx + 1) % buf.size
                v = y
            }
            out[i] = v
        }
        return out
    }

    /** RBJ biquad, coefficients recomputed only when retuned. */
    private class Biquad private constructor(
        private var b0: Double, private var b1: Double, private var b2: Double,
        private var a1: Double, private var a2: Double,
    ) {
        private var x1 = 0.0; private var x2 = 0.0
        private var y1 = 0.0; private var y2 = 0.0

        fun process(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            return y
        }

        fun setBandPass(freq: Double, q: Double) = setCoeffs(bandPassCoeffs(freq, q))
        fun setLowPass(freq: Double, q: Double) = setCoeffs(lowPassCoeffs(freq, q))
        fun setHighPass(freq: Double, q: Double) = setCoeffs(highPassCoeffs(freq, q))

        private fun setCoeffs(c: DoubleArray) {
            b0 = c[0]; b1 = c[1]; b2 = c[2]; a1 = c[3]; a2 = c[4]
        }

        companion object {
            fun bandPass(freq: Double, q: Double) = Biquad(0.0, 0.0, 0.0, 0.0, 0.0)
                .apply { setBandPass(freq, q) }
            fun lowPass(freq: Double, q: Double) = Biquad(0.0, 0.0, 0.0, 0.0, 0.0)
                .apply { setLowPass(freq, q) }
            fun highPass(freq: Double, q: Double) = Biquad(0.0, 0.0, 0.0, 0.0, 0.0)
                .apply { setHighPass(freq, q) }

            private fun alpha(freq: Double, q: Double): Pair<Double, Double> {
                val w = 2 * PI * freq.coerceIn(30.0, RATE * 0.45) / RATE
                return w to sin(w) / (2 * q)
            }

            private fun bandPassCoeffs(freq: Double, q: Double): DoubleArray {
                val (w, a) = alpha(freq, q)
                val norm = 1.0 / (1.0 + a)
                return doubleArrayOf(a * norm, 0.0, -a * norm, -2 * cos(w) * norm, (1 - a) * norm)
            }

            private fun lowPassCoeffs(freq: Double, q: Double): DoubleArray {
                val (w, a) = alpha(freq, q)
                val cw = cos(w)
                val norm = 1.0 / (1.0 + a)
                return doubleArrayOf((1 - cw) / 2 * norm, (1 - cw) * norm, (1 - cw) / 2 * norm,
                    -2 * cw * norm, (1 - a) * norm)
            }

            private fun highPassCoeffs(freq: Double, q: Double): DoubleArray {
                val (w, a) = alpha(freq, q)
                val cw = cos(w)
                val norm = 1.0 / (1.0 + a)
                return doubleArrayOf((1 + cw) / 2 * norm, -(1 + cw) * norm, (1 + cw) / 2 * norm,
                    -2 * cw * norm, (1 - a) * norm)
            }
        }
    }
}
