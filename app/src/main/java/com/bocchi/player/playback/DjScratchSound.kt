package com.bocchi.player.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Fallback scratch surface, only while the song itself cannot be
 * decoded yet. No synth squeal — a real record under a hand is
 * filtered surface noise and crackle whose brightness and loudness
 * follow hand speed, silent when the hand holds still. The moment
 * [DjScratchBuffer] has the real song, this layer is not used.
 */
object DjScratchSound {

    private const val RATE = 44_100

    @Volatile private var velocity = 0f
    @Volatile private var running = false
    private var thread: Thread? = null

    @Synchronized
    fun start() {
        if (running) return
        running = true
        velocity = 0f
        thread = Thread { renderLoop() }.apply { isDaemon = true; start() }
    }

    /** Hand speed, degrees/second signed. No smoothing: sync first. */
    fun update(degreesPerSecond: Float) {
        velocity = degreesPerSecond
    }

    @Synchronized
    fun stop() {
        running = false
        thread = null
    }

    private fun renderLoop() {
        val random = Random(7)
        val frames = 256
        val chunk = ShortArray(frames * 2)
        var level = 0.0
        // Two bandpasses (L/R slightly apart) retuned by speed.
        var bpState = DoubleArray(4)
        var bpStateR = DoubleArray(4)
        var lp = 0.0
        val track = runCatching {
            AudioTrack.Builder()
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
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build(),
                )
                .setBufferSizeInBytes(
                    AudioTrack.getMinBufferSize(
                        RATE, AudioFormat.CHANNEL_OUT_STEREO,
                        AudioFormat.ENCODING_PCM_16BIT,
                    ).coerceAtLeast(chunk.size * 2),
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull() ?: run {
            running = false
            return
        }
        runCatching {
            track.play()
            var tailChunks = 0
            while (running || tailChunks < 8) {
                if (!running) tailChunks++
                val v = velocity
                // No new touch event = hand easing to a stop.
                velocity *= 0.86f
                val speed = abs(v)
                // 200°/s is normal play; a hard throw is ~8× that.
                val target = (speed / 900f).coerceIn(0f, 1f).toDouble()
                level += (target - level) * 0.5
                val centre = 600.0 + (speed / 1600f).coerceIn(0f, 1f) * 3400.0
                val coeffs = bandPass(centre, 0.85)
                val coeffsR = bandPass(centre * 1.07, 0.85)
                for (i in 0 until frames) {
                    val noise = random.nextDouble(-1.0, 1.0)
                    lp += (noise - lp) * 0.22
                    // Crackle: rare short pops, denser when moving fast.
                    val pop = if (random.nextDouble() < 0.0006 + level * 0.002)
                        random.nextDouble(-1.0, 1.0) * 0.7 else 0.0
                    val src = (noise * 0.55 + lp * 0.8 + pop) * level
                    val l = biquad(coeffs, bpState, src) * 1.5
                    val r = biquad(coeffsR, bpStateR, src) * 1.5
                    chunk[i * 2] = (l.coerceIn(-1.0, 1.0) * 30000).toInt().toShort()
                    chunk[i * 2 + 1] = (r.coerceIn(-1.0, 1.0) * 30000).toInt().toShort()
                }
                track.write(chunk, 0, chunk.size)
            }
        }
        runCatching { track.stop() }
        runCatching { track.release() }
    }

    private fun bandPass(freq: Double, q: Double): DoubleArray {
        val w = 2 * PI * freq.coerceIn(60.0, RATE * 0.45) / RATE
        val a = sin(w) / (2 * q)
        val norm = 1.0 / (1.0 + a)
        return doubleArrayOf(a * norm, 0.0, -a * norm, -2 * cos(w) * norm, (1 - a) * norm)
    }

    /** state = [x1, x2, y1, y2] */
    private fun biquad(c: DoubleArray, s: DoubleArray, x: Double): Double {
        val y = c[0] * x + c[1] * s[0] + c[2] * s[1] - c[3] * s[2] - c[4] * s[3]
        s[1] = s[0]; s[0] = x; s[3] = s[2]; s[2] = y
        return y
    }
}
