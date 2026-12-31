package com.bocchi.player.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** DJ sound pads, synthesized live — audible over the mix. */
object DjSounds {
    private const val RATE = 44_100
    val pads = listOf("Air horn", "Siren", "Scratch", "Laser", "Drop", "Clap", "Riser", "Brake")

    fun play(name: String) {
        Thread {
            val samples = render(name)
            runCatching {
                val track = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(samples.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC).build()
                track.write(samples, 0, samples.size)
                track.play()
                Thread.sleep(samples.size * 1000L / RATE + 100)
                track.release()
            }
        }.apply { isDaemon = true; start() }
    }

    private fun render(name: String): ShortArray {
        val seconds = when (name) { "Riser", "Brake" -> 1.4; "Drop" -> 1.0; else -> 0.8 }
        val n = (RATE * seconds).toInt()
        val out = ShortArray(n)
        val rnd = Random(11)
        var phase = 0.0; var lp = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / RATE
            val env = exp(-3.0 * t / seconds)
            val v = when (name) {
                "Air horn" -> (sin(2*PI*370*t) + 0.7*sin(2*PI*466*t) + 0.5*sin(2*PI*554*t)) / 2.2 * minOf(1.0, t*30) * env
                "Siren" -> sin(2*PI*(700 + 500*sin(2*PI*1.4*t))*t) * 0.7 * env
                "Scratch" -> { val f = 900 + 700*sin(2*PI*7*t); phase += 2*PI*f/RATE; (sin(phase)*0.6 + (rnd.nextDouble()*2-1)*0.25) * env }
                "Laser" -> { val f = 1800*exp(-4*t)+200; phase += 2*PI*f/RATE; sin(phase)*0.8*env }
                "Drop" -> { val f = 160*exp(-2.5*t)+40; phase += 2*PI*f/RATE; sin(phase)*minOf(1.0,t*20)*env }
                "Clap" -> { val burst = if ((t*18)%1.0 < 0.35) 1.0 else 0.15; lp += ((rnd.nextDouble()*2-1)-lp)*0.35; lp*burst*env*1.6 }
                "Riser" -> { val f = 200 + 1400*(t/seconds); phase += 2*PI*f/RATE; sin(phase)*0.55*(t/seconds) }
                "Brake" -> { val f = 440*exp(-2.2*t); phase += 2*PI*f/RATE; sin(phase)*0.7*env }
                else -> 0.0
            }
            out[i] = (v.coerceIn(-1.0, 1.0) * 30000).toInt().toShort()
        }
        return out
    }
}
