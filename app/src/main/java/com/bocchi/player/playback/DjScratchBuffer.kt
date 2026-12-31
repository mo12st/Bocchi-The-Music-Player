package com.bocchi.player.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlin.math.abs

/**
 * Real scratch audio: the actual song, decoded into a PCM window
 * around the playhead and dragged by a fractional playhead through an
 * AudioTrack — varispeed, no pitch correction, exactly like vinyl.
 * Media3 seeking while dragging only gives choppy silence (that is
 * why the old drag felt dead); this is the sound a DJ app makes.
 *
 * On grab, ±8s around the position is decoded (async; the synth
 * scratch covers the gap). Drag velocity sets the playhead rate:
 * 200°/s (33⅓ rpm) is 1×, backwards is negative, a hard throw is
 * several ×. Rate is smoothed over ~5ms so it never clicks.
 */
object DjScratchBuffer {

    private const val RATE = 44_100
    private const val WINDOW_MS = 8_000L

    @Volatile private var pcm: FloatArray? = null
    @Volatile private var windowStartMs = 0L
    @Volatile private var playhead = 0.0 // samples in window
    @Volatile private var targetRate = 0.0
    @Volatile private var running = false
    @Volatile private var generation = 0

    val ready: Boolean get() = pcm != null

    /**
     * Decode the window and start the playhead at [centerMs].
     * [uri] may be a local content/file uri or an http stream url.
     */
    fun grab(uri: String?, headers: Map<String, String>, centerMs: Long) {
        stop()
        val gen = ++generation
        pcm = null
        targetRate = 0.0
        if (uri.isNullOrBlank()) return
        Thread {
            val decoded = runCatching { decode(uri, headers, centerMs) }.getOrNull()
            if (decoded != null && gen == generation) {
                windowStartMs = decoded.first
                pcm = decoded.second
                playhead = ((centerMs - windowStartMs).coerceAtLeast(0L) * RATE / 1000).toDouble()
                running = true
                Thread { renderLoop(gen) }.apply { isDaemon = true; start() }
            }
        }.apply { isDaemon = true; start() }
    }

    /** Hand speed on the disc, degrees/second signed; 200 = normal play. */
    fun updateVelocity(degreesPerSecond: Float) {
        targetRate = (degreesPerSecond / 200.0).coerceIn(-8.0, 8.0)
    }

    fun release() {
        generation++
        running = false
        targetRate = 0.0
        pcm = null
    }

    fun stop() = release()

    private fun renderLoop(gen: Int) {
        val chunk = ShortArray(512)
        var rate = 0.0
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
        }.getOrNull() ?: return
        runCatching {
            track.play()
            while (running && gen == generation) {
                val samples = pcm ?: break
                for (i in chunk.indices) {
                    // ~5ms smoothing at 44.1kHz.
                    rate += (targetRate - rate) * 0.0045
                    playhead += rate
                    val idx = playhead.toInt()
                    val frac = (playhead - idx).toFloat()
                    val a = samples.getOrNull(idx) ?: 0f
                    val b = samples.getOrNull(idx + 1) ?: 0f
                    val v = (a + (b - a) * frac) * 0.9f
                    chunk[i] = (v.coerceIn(-1f, 1f) * 32767).toInt().toShort()
                    if (idx < 0 || idx >= samples.size - 1) {
                        // Ran off the decoded window: hold at the edge.
                        playhead = idx.coerceIn(0, samples.size - 2).toDouble()
                        targetRate = 0.0
                    }
                }
                track.write(chunk, 0, chunk.size)
            }
        }
        runCatching { track.stop() }
        runCatching { track.release() }
    }

    /** Returns window start ms to mono 44.1kHz float PCM. */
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
            val out = ArrayList<Float>(RATE * 18)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var firstPtsMs = -1L
            val endMs = centerMs + WINDOW_MS
            while (!outputDone && out.size < RATE * 18) {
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
                        // Nearest-neighbour resample to 44.1kHz mono.
                        val step = srcRate.toDouble() / RATE
                        var pos = 0.0
                        while (pos < frames) {
                            val frame = pos.toInt()
                            var sum = 0f
                            for (c in 0 until channels) {
                                sum += shorts.get(frame * channels + c) / 32768f
                            }
                            out.add(sum / channels)
                            pos += step
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                }
            }
            runCatching { codec.stop() }
            codec.release()
            if (out.size < RATE / 2) return null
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
