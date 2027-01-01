package com.bocchi.player.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlin.math.abs
import kotlin.math.exp

/**
 * Real scratch audio, locked to the disc.
 *
 * The old design fed the renderer a smoothed hand *velocity* and let
 * it free-run at that rate: the disc moved instantly under the
 * finger, the sound caught up later, and if the hand stopped without
 * another touch event the sound kept travelling on its own. Movement
 * and sound were two different motions — that is what sounded wrong.
 *
 * Now the disc owns the position. Every drag event calls
 * [rotateBy] with the exact angle the disc just turned, and the
 * audio playhead target moves by exactly that angle
 * (200°/s = 33⅓ rpm = 1×, so 1° = 5 ms of song). The renderer
 * springs to the target with a ~3 ms time constant — inaudible as
 * lag, enough to keep touch-event steps click-free. Hand stops,
 * target stops, sound stops, at the same song position the disc
 * stopped at. Reverse is reverse. There is no separate velocity to
 * drift out of sync.
 *
 * Stereo PCM window around the playhead, cubic interpolation,
 * varispeed with no pitch correction, exactly like vinyl. A whisper
 * of surface noise follows the actual playhead rate.
 */
object DjScratchBuffer {

    private const val RATE = 44_100
    private const val WINDOW_MS = 10_000L
    /** Degrees of disc rotation per second of song at 33⅓ rpm. */
    private const val DEG_PER_SECOND = 200.0

    private const val MODE_HELD = 0
    private const val MODE_VELOCITY = 1
    private const val MODE_INERTIA = 2

    /** Interleaved stereo frames. */
    @Volatile private var pcm: FloatArray? = null
    @Volatile private var windowStartMs = 0L
    @Volatile private var targetFrame = 0.0
    @Volatile private var mode = MODE_HELD
    @Volatile private var velocityRate = 0.0 // song-seconds per second
    @Volatile private var inertiaDegPerSec = 200.0
    @Volatile private var targetGain = 1.0
    @Volatile private var running = false
    @Volatile private var generation = 0
    @Volatile private var cachedUri: String? = null
    @Volatile private var cachedStartMs = 0L
    @Volatile private var cachedPcm: FloatArray? = null

    val ready: Boolean get() = pcm != null

    /** Exact angle-to-song mapping: 200° of disc = 1 s of song. */
    internal fun degreesToFrames(degrees: Float): Double =
        degrees / DEG_PER_SECOND * RATE

    /** Song position the disc is currently pointing at, for tests/UI. */
    internal fun targetPositionMs(): Long =
        windowStartMs + (targetFrame * 1000.0 / RATE).toLong()

    /** Decode the window ahead of time (deck load), no sound. */
    fun preload(uri: String?, headers: Map<String, String>, centerMs: Long) {
        if (uri.isNullOrBlank() || uri == cachedUri) return
        Thread {
            val decoded = runCatching { decode(uri, headers, centerMs) }.getOrNull()
            if (decoded != null) {
                cachedUri = uri
                cachedStartMs = decoded.first
                cachedPcm = decoded.second
            }
        }.apply { isDaemon = true; start() }
    }

    fun grab(uri: String?, headers: Map<String, String>, centerMs: Long) {
        stop()
        val gen = ++generation
        pcm = null
        mode = MODE_HELD
        velocityRate = 0.0
        targetGain = 1.0
        if (uri.isNullOrBlank()) return
        val cached = cachedPcm
        if (uri == cachedUri && cached != null &&
            centerMs in cachedStartMs..(cachedStartMs + cached.size / 2 * 1000L / RATE)
        ) {
            windowStartMs = cachedStartMs
            pcm = cached
            targetFrame = (centerMs - windowStartMs).coerceAtLeast(0L) * RATE / 1000.0
            running = true
            Thread { renderLoop(gen) }.apply { isDaemon = true; start() }
            cachedUri = null
            preload(uri, headers, centerMs)
            return
        }
        Thread {
            val decoded = runCatching { decode(uri, headers, centerMs) }.getOrNull()
            if (decoded != null && gen == generation) {
                windowStartMs = decoded.first
                pcm = decoded.second
                targetFrame = (centerMs - windowStartMs).coerceAtLeast(0L) * RATE / 1000.0
                running = true
                Thread { renderLoop(gen) }.apply { isDaemon = true; start() }
            }
        }.apply { isDaemon = true; start() }
    }

    /**
     * The disc just turned [degrees] (signed). The song target moves
     * by exactly that much — this is the sync. Safe before decode
     * finishes: the offset is remembered and applied on arrival via
     * [pendingDegrees].
     */
    @Volatile private var pendingDegrees = 0.0

    fun rotateBy(degrees: Float) {
        if (pcm == null) {
            pendingDegrees += degrees
            return
        }
        mode = MODE_HELD
        targetFrame += degreesToFrames(degrees)
    }

    /** Velocity drive, for Smart DJ patterns only (no finger on disc). */
    fun updateVelocity(degreesPerSecond: Float) {
        mode = MODE_VELOCITY
        velocityRate = (degreesPerSecond / DEG_PER_SECOND).coerceIn(-8.0, 8.0)
    }

    /**
     * Finger lifted with [degreesPerSecond] of throw: the platter
     * keeps turning with the same inertia the disc animation uses
     * (speed easing to 200°/s, 450 ms time constant), sound locked
     * to it, fading out as the deck's own playback takes over.
     */
    fun releaseWithVelocity(degreesPerSecond: Float) {
        if (pcm == null) { release(); return }
        inertiaDegPerSec = degreesPerSecond.toDouble().coerceIn(-2880.0, 2880.0)
        mode = MODE_INERTIA
    }

    suspend fun playBurst(
        uri: String?,
        headers: Map<String, String>,
        centerMs: Long,
        millis: Long = 900,
    ): Boolean {
        grab(uri, headers, centerMs)
        var waited = 0L
        while (!ready && waited < 2_500) {
            kotlinx.coroutines.delay(50); waited += 50
        }
        if (!ready) { release(); return false }
        // Angle-driven, like a hand: cumulative sine displacement.
        val steps = (millis / 16).toInt().coerceAtLeast(1)
        var lastAngle = 0.0
        for (i in 1..steps) {
            val t = i.toDouble() / steps
            val angle = kotlin.math.sin(t * Math.PI * 6) * 140.0 * (1.0 - t * 0.4)
            rotateBy((angle - lastAngle).toFloat())
            lastAngle = angle
            kotlinx.coroutines.delay(16)
        }
        releaseWithVelocity(200f)
        return true
    }

    suspend fun playPattern(
        uri: String?, headers: Map<String, String>, centerMs: Long,
        technique: DjBrain.ScratchTechnique, beatMs: Long,
    ): Boolean {
        grab(uri, headers, centerMs)
        var waited = 0L
        while (!ready && waited < 2_500) { kotlinx.coroutines.delay(50); waited += 50 }
        if (!ready) { release(); return false }
        for (step in DjBrain.pattern(technique, beatMs)) {
            updateVelocity(step.velocity)
            targetGain = step.gain.toDouble()
            kotlinx.coroutines.delay(step.millis)
        }
        targetGain = 1.0
        releaseWithVelocity(200f)
        return true
    }

    fun release() {
        generation++
        running = false
        mode = MODE_HELD
        velocityRate = 0.0
        targetGain = 1.0
        pendingDegrees = 0.0
        pcm = null
    }

    fun stop() = release()

    private fun renderLoop(gen: Int) {
        val frames = 256
        val chunk = ShortArray(frames * 2)
        // Apply any drag that happened while decoding.
        targetFrame += degreesToFrames(pendingDegrees.toFloat())
        pendingDegrees = 0.0
        var playhead = targetFrame
        var gain = 0.0
        var inertiaMs = 0.0
        var noiseLp = 0.0
        var noiseHp = 0.0
        val rnd = kotlin.random.Random(23)
        // ~3 ms spring: position-locked, click-free.
        val springK = 1.0 - exp(-1.0 / (0.003 * RATE))
        val minBuffer = AudioTrack.getMinBufferSize(
            RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(chunk.size * 2)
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
                .setBufferSizeInBytes(minBuffer)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull() ?: return
        runCatching {
            track.play()
            while (running && gen == generation) {
                val samples = pcm ?: break
                val totalFrames = samples.size / 2
                for (i in 0 until frames) {
                    when (mode) {
                        MODE_VELOCITY -> targetFrame += velocityRate
                        MODE_INERTIA -> {
                            inertiaMs += 1000.0 / RATE
                            // Same decay the disc animation uses.
                            inertiaDegPerSec += (DEG_PER_SECOND - inertiaDegPerSec) *
                                (1.0 - exp(-1.0 / (0.45 * RATE)))
                            targetFrame += inertiaDegPerSec / DEG_PER_SECOND
                        }
                    }
                    val before = playhead
                    playhead += (targetFrame - playhead) * springK
                    val rate = playhead - before // song frames per output frame
                    // Clamp inside the decoded window, target too, so
                    // pushing past the edge does not wind up a spring
                    // that slingshots back on release.
                    if (playhead < 2.0) { playhead = 2.0; if (targetFrame < 2.0) targetFrame = 2.0 }
                    if (playhead > totalFrames - 3.0) {
                        playhead = totalFrames - 3.0
                        if (targetFrame > totalFrames - 3.0) targetFrame = totalFrames - 3.0
                    }
                    val fade = if (mode == MODE_INERTIA) {
                        when {
                            inertiaMs < 450 -> 1.0
                            inertiaMs > 800 -> 0.0
                            else -> 1.0 - (inertiaMs - 450) / 350.0
                        }
                    } else 1.0
                    gain += (targetGain * fade - gain) * 0.002
                    val idx = playhead.toInt()
                    val frac = playhead - idx
                    // Soft vinyl surface, tied to the real rate: warm
                    // lowpassed body, only a breath of top, no hiss.
                    val white = rnd.nextDouble() * 2 - 1
                    noiseLp += (white - noiseLp) * 0.10
                    noiseHp = white - noiseLp
                    val surface = (noiseLp * 0.75 + noiseHp * 0.18) *
                        minOf(abs(rate), 2.5) * 0.008
                    for (ch in 0..1) {
                        val v = cubic(samples, idx, ch, frac) * 0.92 + surface
                        chunk[i * 2 + ch] =
                            (v * gain).coerceIn(-1.0, 1.0).times(32767).toInt().toShort()
                    }
                }
                track.write(chunk, 0, chunk.size)
                if (mode == MODE_INERTIA && inertiaMs > 820) break
            }
        }
        runCatching { track.stop() }
        runCatching { track.release() }
        if (gen == generation && mode == MODE_INERTIA) release()
    }

    /** Catmull-Rom cubic over interleaved stereo. */
    private fun cubic(samples: FloatArray, frame: Int, channel: Int, frac: Double): Double {
        fun s(f: Int): Double =
            samples[(f.coerceIn(0, samples.size / 2 - 1)) * 2 + channel].toDouble()
        val p0 = s(frame - 1); val p1 = s(frame); val p2 = s(frame + 1); val p3 = s(frame + 2)
        val f2 = frac * frac
        val f3 = f2 * frac
        return 0.5 * ((2 * p1) + (-p0 + p2) * frac +
            (2 * p0 - 5 * p1 + 4 * p2 - p3) * f2 +
            (-p0 + 3 * p1 - 3 * p2 + p3) * f3)
    }

    /** Returns window start ms to interleaved stereo 44.1 kHz float PCM. */
    private fun decode(uri: String, headers: Map<String, String>, centerMs: Long): Pair<Long, FloatArray>? {
        val extractor = MediaExtractor()
        try {
            if (uri.startsWith("http")) extractor.setDataSource(uri, headers)
            else extractor.setDataSource(uri)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    trackIndex = i; format = f; break
                }
            }
            val fmt = format ?: return null
            extractor.selectTrack(trackIndex)
            val startMs = (centerMs - WINDOW_MS).coerceAtLeast(0L)
            extractor.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return null
            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(fmt, null, null, 0)
            codec.start()
            val srcRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val channels = runCatching { fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(1)
                .coerceIn(1, 2)
            val out = ArrayList<Float>(RATE * 22 * 2)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var firstPtsMs = -1L
            val endMs = centerMs + WINDOW_MS
            // Fractional resample position carried across codec buffers,
            // with linear interpolation — nearest-neighbour stepping
            // (the old decode) aliases audibly on every scratch.
            var srcPos = 0.0
            var prevL = 0f
            var prevR = 0f
            var havePrev = false
            val step = srcRate.toDouble() / RATE
            while (!outputDone && out.size < RATE * 22 * 2) {
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val buffer = codec.getInputBuffer(inIndex)
                        val size = if (buffer != null) extractor.readSampleData(buffer, 0) else -1
                        if (size < 0) {
                            codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIndex = codec.dequeueOutputBuffer(info, 10_000)
                if (outIndex >= 0) {
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    val buffer = codec.getOutputBuffer(outIndex)
                    if (buffer != null && info.size > 0) {
                        val ptsMs = info.presentationTimeUs / 1000
                        if (firstPtsMs < 0) firstPtsMs = ptsMs
                        if (ptsMs > endMs) outputDone = true
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val shorts = buffer.asShortBuffer()
                        val frames = shorts.remaining() / channels
                        fun frameL(f: Int): Float =
                            if (f < 0) prevL else shorts.get(f * channels) / 32768f
                        fun frameR(f: Int): Float = when {
                            f < 0 -> prevR
                            channels == 2 -> shorts.get(f * channels + 1) / 32768f
                            else -> shorts.get(f * channels) / 32768f
                        }
                        if (!havePrev && frames > 0) {
                            prevL = frameL(0); prevR = frameR(0); havePrev = true
                        }
                        while (srcPos < frames) {
                            val f = srcPos.toInt()
                            val frac = (srcPos - f).toFloat()
                            val l0 = frameL(f - 1); val l1 = frameL(f)
                            val r0 = frameR(f - 1); val r1 = frameR(f)
                            out.add(l0 + (l1 - l0) * frac)
                            out.add(r0 + (r1 - r0) * frac)
                            srcPos += step
                        }
                        srcPos -= frames
                        if (frames > 0) {
                            prevL = frameL(frames - 1); prevR = frameR(frames - 1)
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                }
            }
            runCatching { codec.stop() }
            codec.release()
            if (out.size < RATE) return null
            val windowStart = if (firstPtsMs >= 0) firstPtsMs else startMs
            return windowStart to out.toFloatArray()
        } finally {
            extractor.release()
        }
    }

    private fun ArrayList<Float>.toFloatArray(): FloatArray {
        val result = FloatArray(size)
        for (i in indices) result[i] = this[i]
        return result
    }
}
