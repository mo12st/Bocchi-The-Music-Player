package com.bocchi.player.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/**
 * LAST-RESORT scratch only, when the song itself cannot be decoded:
 * a hand dragging vinyl, synthesized live from the
 * drag itself. Feed it the disc's angular velocity (degrees/second,
 * signed) and it renders filtered noise plus a chirping tone whose
 * pitch and loudness follow how fast — and which way — the record is
 * moving, the way a real scratch squeals faster the harder you push.
 * Silence when the hand holds still; it decays on its own when updates
 * stop, so a dropped gesture never leaves a stuck hiss.
 */
object DjScratchSound {

    private const val RATE = 44_100

    @Volatile private var velocity = 0f
    @Volatile private var running = false
    private var thread: Thread? = null

    /** Begin a scratch gesture. Safe to call when already running. */
    @Synchronized
    fun start() {
        if (running) return
        running = true
        velocity = 0f
        thread = Thread { renderLoop() }.apply { isDaemon = true; start() }
    }

    /** Current hand speed on the disc, degrees/second, signed. */
    fun update(degreesPerSecond: Float) {
        // Smooth a little so one jittery touch sample does not chirp.
        velocity = velocity * 0.55f + degreesPerSecond * 0.45f
    }

    /** End the gesture; the sound winds down instead of cutting dead. */
    @Synchronized
    fun stop() {
        running = false
        thread = null
    }

    private fun renderLoop() {
        val random = Random(7)
        val chunk = ShortArray(512)
        var phase = 0.0
        var lowPass = 0.0
        var level = 0.0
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
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(chunk.size * 2 * 4)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull() ?: run {
            running = false
            return
        }
        runCatching {
            track.play()
            // Keep rendering briefly after stop() so the tail decays.
            var tailChunks = 0
            while (running || tailChunks < 10) {
                if (!running) tailChunks++
                val v = velocity
                velocity *= 0.90f // hand lifted: speed bleeds off
                val speed = abs(v)
                // 33⅓ rpm is 200°/s; a hard scratch throw is ~4 turns/s.
                val target = (speed / 900f).coerceIn(0f, 1f).toDouble()
                level += (target - level) * 0.35
                // Pitch climbs with speed; direction bends it, like vinyl.
                val freq = 500.0 + speed.coerceAtMost(1600f) * 1.1 +
                    if (v < 0) -180.0 else 120.0
                // Filter opens with speed: slow drag is a dull rub,
                // fast throw is a bright squeal.
                val cutoff = 0.08 + (speed / 1600f).coerceIn(0f, 1f) * 0.55
                for (i in chunk.indices) {
                    phase += 2 * PI * freq / RATE
                    val noise = random.nextDouble(-1.0, 1.0)
                    lowPass += (noise - lowPass) * cutoff
                    val rub = lowPass * 0.9
                    val squeal = sin(phase) * 0.35 + sin(phase * 2.7) * 0.12
                    val sample = (rub + squeal) * level * 0.16
                    chunk[i] = (sample.coerceIn(-1.0, 1.0) * 32767).toInt().toShort()
                }
                track.write(chunk, 0, chunk.size)
            }
        }
        runCatching { track.stop() }
        runCatching { track.release() }
    }
}
