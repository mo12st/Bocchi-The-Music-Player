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
 * DJ sound pads, synthesized like a sampler would play them: every pad
 * is a small physical model (saw stacks through formant filters for
 * the horn, band-passed burst trains for the clap, pitch-integrated
 * sweeps for siren/laser/brake), rendered stereo at 44.1 kHz with a
 * Schroeder reverb send, soft-clip mastering and peak normalisation.
 * No bare sine beeps: a pad has to sit in a mix next to a real song.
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
            "Air horn" -> 1.1; "Siren" -> 1.6; "Scratch" -> 1.2; "Laser" -> 0.7
            "Drop" -> 1.4; "Clap" -> 1.0; "Riser" -> 1.8; "Brake" -> 1.3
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
        val wetGain = when (name) { "Clap", "Drop", "Air horn" -> 0.32; "Laser", "Scratch" -> 0.14; else -> 0.22 }
        var peak = 0.0
        for (i in 0 until n) {
            left[i] = tanh(left[i] + wetL[i] * wetGain)
            right[i] = tanh(right[i] + wetR[i] * wetGain)
            peak = max(peak, max(abs(left[i]), abs(right[i])))
        }
        val gain = if (peak > 0.01) 0.89 / peak else 1.0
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

    /** Stadium air horn: detuned saw chord through horn formants + breath. */
    private fun airHorn(l: DoubleArray, r: DoubleArray) {
        // Bb3 / D4 / F4 — the classic three-trumpet stadium chord.
        val notes = doubleArrayOf(233.08, 293.66, 349.23)
        val phases = DoubleArray(notes.size * 2)
        val formants = arrayOf(Biquad.bandPass(760.0, 1.1), Biquad.bandPass(1520.0, 1.6), Biquad.bandPass(2600.0, 2.2))
        val formantsR = arrayOf(Biquad.bandPass(790.0, 1.1), Biquad.bandPass(1580.0, 1.6), Biquad.bandPass(2700.0, 2.2))
        val rnd = Random(5)
        var breathLp = 0.0
        for (i in l.indices) {
            val t = i.toDouble() / RATE
            val dur = l.size.toDouble() / RATE
            // Valve opens fast, pressure sags, release is a choke.
            val env = min(1.0, t / 0.035) * exp(-0.55 * t) *
                if (t > dur - 0.12) max(0.0, (dur - t) / 0.12) else 1.0
            val vibrato = 1.0 + 0.004 * sin(2 * PI * 5.5 * t) * min(1.0, t / 0.3)
            var mono = 0.0
            for (k in notes.indices) {
                for (d in 0..1) {
                    val detune = if (d == 0) 0.9985 else 1.0015
                    phases[k * 2 + d] += notes[k] * detune * vibrato / RATE
                    mono += saw(phases[k * 2 + d]) / (notes.size * 2)
                }
            }
            breathLp += ((rnd.nextDouble() * 2 - 1) - breathLp) * 0.25
            val src = mono * 1.6 + breathLp * 0.10
            l[i] = (formants[0].process(src) * 1.15 + formants[1].process(src) * 0.75 +
                formants[2].process(src) * 0.4) * env
            r[i] = (formantsR[0].process(src) * 1.15 + formantsR[1].process(src) * 0.75 +
                formantsR[2].process(src) * 0.4) * env
        }
    }

    /** Police wail: pitch-integrated triangle+saw, 650↔1450 Hz. */
    private fun siren(l: DoubleArray, r: DoubleArray) {
        var phase = 0.0
        val lp = Biquad.lowPass(3400.0, 0.7)
        val lpR = Biquad.lowPass(3400.0, 0.7)
        for (i in l.indices) {
            val t = i.toDouble() / RATE
            val dur = l.size.toDouble() / RATE
            val f = 1050.0 + 400.0 * sin(2 * PI * 0.42 * t - PI / 2)
            phase += f / RATE
            val env = min(1.0, t / 0.06) * if (t > dur - 0.25) max(0.0, (dur - t) / 0.25) else 1.0
            val src = (triangle(phase) * 0.75 + saw(phase) * 0.25) * env
            // Slight stereo offset so it does not sit dead centre.
            l[i] = lp.process(src)
            r[i] = lpR.process(src) * 0.92
        }
    }

    /**
     * Baby-scratch rhythm: a virtual hand rocks the record, so the
     * sound is band-passed surface noise whose centre frequency and
     * loudness follow hand velocity, chopped by the back-and-forth.
     */
    private fun scratchPad(l: DoubleArray, r: DoubleArray) {
        val rnd = Random(9)
        val bp = Biquad.bandPass(1800.0, 0.9)
        val bpR = Biquad.bandPass(1950.0, 0.9)
        var lp = 0.0
        for (i in l.indices) {
            val t = i.toDouble() / RATE
            val dur = l.size.toDouble() / RATE
            // Hand velocity profile: pushes and pulls, easing at ends.
            val vel = sin(2 * PI * 2.6 * t) * exp(-0.7 * t)
            val speed = abs(vel)
            bp.setBandPass(700.0 + 2600.0 * speed, 0.9)
            bpR.setBandPass(760.0 + 2800.0 * speed, 0.9)
            val noise = rnd.nextDouble() * 2 - 1
            lp += (noise - lp) * 0.5
            val src = (noise * 0.65 + lp * 0.7) * speed.pow(1.4) *
                if (t > dur - 0.1) max(0.0, (dur - t) / 0.1) else 1.0
            l[i] = bp.process(src) * 2.4
            r[i] = bpR.process(src) * 2.4
        }
    }

    /** Retro laser: square+saw pitch dive with a resonant tail. */
    private fun laser(l: DoubleArray, r: DoubleArray) {
        var phase = 0.0
        val bp = Biquad.bandPass(1600.0, 1.4)
        for (i in l.indices) {
            val t = i.toDouble() / RATE
            val f = 2400.0 * exp(-5.5 * t) + 160.0
            phase += f / RATE
            bp.setBandPass(f * 1.6, 1.4)
            val src = (square(phase) * 0.5 + saw(phase) * 0.5) * exp(-3.2 * t)
            val v = bp.process(src) * 1.8
            l[i] = v; r[i] = v * 0.94
        }
    }

    /** Sub drop: pitch-diving sine with click transient and weight. */
    private fun drop(l: DoubleArray, r: DoubleArray) {
        var phase = 0.0
        val rnd = Random(3)
        var noiseLp = 0.0
        for (i in l.indices) {
            val t = i.toDouble() / RATE
            val f = 150.0 * exp(-3.4 * t) + 36.0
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
            l[i] = bp.process(noise) * env * 1.7
            r[i] = bpR.process(noiseR) * env * 1.7
        }
    }

    /** Riser: noise + saw stack climbing, filter opening, pulse speeding. */
    private fun riser(l: DoubleArray, r: DoubleArray) {
        val rnd = Random(17)
        var phase = 0.0
        var phase2 = 0.0
        val hp = Biquad.highPass(300.0, 0.7)
        val hpR = Biquad.highPass(320.0, 0.7)
        for (i in l.indices) {
            val t = i.toDouble() / RATE
            val dur = l.size.toDouble() / RATE
            val x = t / dur
            val f = 180.0 * (1400.0 / 180.0).pow(x)
            phase += f / RATE
            phase2 += f * 1.007 / RATE
            hp.setHighPass(300.0 + 5200.0 * x * x, 0.7)
            hpR.setHighPass(320.0 + 5400.0 * x * x, 0.7)
            // Gate pulses accelerate into the drop point.
            val pulseRate = 4.0 + 26.0 * x * x
            val gate = if ((t * pulseRate) % 1.0 < 0.62) 1.0 else 0.25
            val src = (saw(phase) * 0.4 + saw(phase2) * 0.4 +
                (rnd.nextDouble() * 2 - 1) * 0.55) * x.pow(1.6) * gate
            val cut = if (t > dur - 0.03) max(0.0, (dur - t) / 0.03) else 1.0
            l[i] = hp.process(src) * cut * 1.5
            r[i] = hpR.process(src) * cut * 1.5
        }
    }

    /** Vinyl brake: chord + surface noise winding down to a stop. */
    private fun brake(l: DoubleArray, r: DoubleArray) {
        val rnd = Random(19)
        var phase = 0.0
        var phase2 = 0.0
        val lp = Biquad.lowPass(4200.0, 0.7)
        val lpR = Biquad.lowPass(4200.0, 0.7)
        for (i in l.indices) {
            val t = i.toDouble() / RATE
            val dur = l.size.toDouble() / RATE
            // Platter speed decays exponentially, pitch follows it.
            val speed = exp(-2.6 * t)
            phase += 220.0 * speed / RATE
            phase2 += 330.0 * speed / RATE
            lp.setLowPass(500.0 + 3700.0 * speed, 0.7)
            lpR.setLowPass(520.0 + 3800.0 * speed, 0.7)
            val src = (saw(phase) * 0.45 + triangle(phase2) * 0.4 +
                (rnd.nextDouble() * 2 - 1) * 0.16 * speed) *
                min(1.0, t / 0.01) * if (t > dur - 0.15) max(0.0, (dur - t) / 0.15) else 1.0
            l[i] = lp.process(src) * 1.6
            r[i] = lpR.process(src) * 1.6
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
