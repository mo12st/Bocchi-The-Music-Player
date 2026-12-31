package com.bocchi.player.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * DJ sample pads, synthesized on the spot — no audio assets to ship.
 * Air horn, siren, scratch, laser, drop, clap, riser and a vinyl brake,
 * each rendered to PCM and fired through its own short-lived AudioTrack
 * so pads can overlap the music and each other.
 */
object DjPads {

    val PADS = listOf("Air horn", "Siren", "Scratch", "Laser", "Drop", "Clap", "Riser", "Brake")

    private const val RATE = 44_100

    fun play(pad: String) {
        val samples = render(pad) ?: return
        Thread {
            runCatching {
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setBufferSizeInBytes(samples.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(samples, 0, samples.size)
                track.play()
                Thread.sleep(samples.size * 1000L / RATE + 120)
                track.release()
            }
        }.apply { isDaemon = true }.start()
    }

    private fun render(pad: String): ShortArray? {
        val random = Random(42)
        fun buffer(seconds: Double) = ShortArray((RATE * seconds).toInt())
        fun ShortArray.put(index: Int, value: Double) {
            this[index] = (value.coerceIn(-1.0, 1.0) * 32767).toInt().toShort()
        }
        return when (pad) {
            "Air horn" -> buffer(0.8).also { out ->
                // Two detuned saws a fourth apart, the stadium horn.
                for (i in out.indices) {
                    val t = i.toDouble() / RATE
                    val env = minOf(1.0, i / 800.0) * exp(-1.6 * t)
                    var v = 0.0
                    for (f in doubleArrayOf(370.0, 466.0, 740.0)) {
                        v += 2.0 * ((t * f) % 1.0) - 1.0
                    }
                    out.put(i, v / 3.0 * env * 0.8)
                }
            }
            "Siren" -> buffer(1.2).also { out ->
                var phase = 0.0
                for (i in out.indices) {
                    val t = i.toDouble() / RATE
                    val f = 900.0 + 500.0 * sin(2 * PI * 1.6 * t)
                    phase += 2 * PI * f / RATE
                    out.put(i, sin(phase) * 0.55 * minOf(1.0, i / 600.0))
                }
            }
            "Scratch" -> buffer(0.55).also { out ->
                // Noise chirps dragged back and forth, like a hand on vinyl.
                var phase = 0.0
                for (i in out.indices) {
                    val t = i.toDouble() / RATE
                    val sweep = sin(2 * PI * 5.0 * t)
                    val f = 1400.0 + 1100.0 * sweep
                    phase += 2 * PI * f / RATE
                    val noise = random.nextDouble(-1.0, 1.0) * 0.35
                    out.put(i, (sin(phase) * 0.6 + noise) * exp(-2.2 * t))
                }
            }
            "Laser" -> buffer(0.45).also { out ->
                var phase = 0.0
                for (i in out.indices) {
                    val t = i.toDouble() / RATE
                    val f = 2400.0 * exp(-7.0 * t) + 180.0
                    phase += 2 * PI * f / RATE
                    out.put(i, sin(phase) * 0.6 * exp(-4.0 * t))
                }
            }
            "Drop" -> buffer(0.7).also { out ->
                var phase = 0.0
                for (i in out.indices) {
                    val t = i.toDouble() / RATE
                    val f = 160.0 * exp(-6.0 * t) + 42.0
                    phase += 2 * PI * f / RATE
                    out.put(i, sin(phase) * 0.95 * exp(-3.2 * t))
                }
            }
            "Clap" -> buffer(0.5).also { out ->
                for (i in out.indices) {
                    val t = i.toDouble() / RATE
                    // Three quick bursts then a tail, the hand-clap shape.
                    val burst = when {
                        t < 0.03 -> exp(-90 * t)
                        t < 0.06 -> exp(-90 * (t - 0.03))
                        t < 0.09 -> exp(-90 * (t - 0.06))
                        else -> exp(-14 * (t - 0.09)) * 0.7
                    }
                    out.put(i, random.nextDouble(-1.0, 1.0) * burst * 0.8)
                }
            }
            "Riser" -> buffer(1.4).also { out ->
                var phase = 0.0
                for (i in out.indices) {
                    val t = i.toDouble() / RATE
                    val f = 220.0 * exp(1.7 * t)
                    phase += 2 * PI * f / RATE
                    val noise = random.nextDouble(-1.0, 1.0) * (t / 1.4) * 0.25
                    out.put(i, (sin(phase) * 0.45 + noise) * (0.25 + 0.75 * t / 1.4))
                }
            }
            "Brake" -> buffer(0.9).also { out ->
                // A tone winding down like a record stopping.
                var phase = 0.0
                for (i in out.indices) {
                    val t = i.toDouble() / RATE
                    val f = 880.0 * exp(-3.4 * t)
                    phase += 2 * PI * f / RATE
                    out.put(i, sin(phase) * 0.55 * exp(-1.8 * t))
                }
            }
            else -> null
        }
    }
}
