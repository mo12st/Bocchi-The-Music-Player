package com.bocchi.player.playback

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlin.math.max
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Real audio analysis for Smart DJ: it reads the actual song.
 *
 * Decodes up to ~2 minutes of mono PCM and measures:
 *  - BPM + beat interval, by autocorrelation of the onset envelope
 *  - energy envelope per half second, and from it the sections:
 *    intro (low opening), drop (biggest sustained energy rise),
 *    outro (last sustained low-energy stretch)
 *  - loudness (RMS) so the two decks can be level-matched
 *
 * This is measured DSP, not a guess. What it does NOT do: key
 * estimation or vocal/stem separation — the mix plan never claims
 * those. Automix's heavier analyzer (Beat This! ONNX) stays the
 * transition engine for the queue; this is the deck-level reader.
 */
object DjAnalysis {

    data class Song(
        val bpm: Double = 0.0,
        val beatMs: Double = 0.0,
        val confidence: Double = 0.0,
        /** RMS loudness 0..1 over the analysed span. */
        val loudness: Float = 0f,
        /** Energy per 0.5s, normalised 0..1. */
        val energy: List<Float> = emptyList(),
        val analysedMs: Long = 0,
        /** Where the energy jumps and stays up — the drop, ms. */
        val dropMs: Long = -1,
        /** Where the last low-energy stretch begins — outro, ms. */
        val outroMs: Long = -1,
        /** First high-energy moment after a quiet intro, ms. */
        val introEndMs: Long = -1,
        /** Camelot wheel code 0..23 (number + 12 if major), -1 unknown. */
        val keyCamelot: Int = -1,
        val keyName: String = "",
        /** Phase of the first beat inside one beat interval, ms. */
        val beatOffsetMs: Long = 0,
        /** Vocal-ish heuristic 0..1 (mid-band sustained energy). */
        val vocalish: Float = 0f,
    ) {
        val usable: Boolean get() = bpm > 0 && energy.isNotEmpty()
        fun energyAt(ms: Long): Float {
            if (energy.isEmpty()) return 0f
            val i = (ms / 500).toInt().coerceIn(0, energy.lastIndex)
            return energy[i]
        }
    }

    private const val RATE = 22_050
    private const val MAX_SECONDS = 120

    /** Blocking decode+measure. Call from IO. Null when unreadable. */
    fun analyze(uri: String?, headers: Map<String, String>): Song? {
        if (uri.isNullOrBlank()) return null
        val pcm = runCatching { decode(uri, headers) }.getOrNull() ?: return null
        if (pcm.size < RATE * 8) return null
        return measure(pcm)
    }

    private fun measure(pcm: FloatArray): Song {
        val seconds = pcm.size.toDouble() / RATE
        // Energy per 0.5s + loudness.
        val hop = RATE / 2
        val energy = ArrayList<Float>()
        var totalSq = 0.0
        var i = 0
        while (i + hop <= pcm.size) {
            var sq = 0.0
            for (j in i until i + hop) sq += pcm[j] * pcm[j]
            energy.add(sqrt(sq / hop).toFloat())
            totalSq += sq
            i += hop
        }
        val loudness = sqrt(totalSq / pcm.size).toFloat()
        val peak = energy.maxOrNull()?.takeIf { it > 0f } ?: return Song()
        val norm = energy.map { (it / peak).coerceIn(0f, 1f) }

        // Onset envelope: energy rise per 10ms frame, half-wave rectified.
        val frame = RATE / 100
        val frames = pcm.size / frame
        val onset = FloatArray(frames)
        var prev = 0f
        for (f in 0 until frames) {
            var sq = 0f
            val base = f * frame
            for (j in base until base + frame) sq += pcm[j] * pcm[j]
            val e = sqrt(sq / frame)
            onset[f] = max(0f, e - prev)
            prev = e
        }
        // Autocorrelation over lags for 60..180 BPM (100..33 frames).
        var bestLag = 0
        var bestScore = 0.0
        var totalScore = 0.0
        for (lag in 33..100) {
            var score = 0.0
            var f = 0
            while (f + lag < frames) {
                score += onset[f] * onset[f + lag]
                f += 2
            }
            // Prefer the fundamental over its double: slight lag penalty.
            score *= 1.0 - (lag - 33) * 0.0015
            totalScore += score
            if (score > bestScore) { bestScore = score; bestLag = lag }
        }
        val beatMs = if (bestLag > 0) bestLag * 10.0 else 0.0
        val bpm = if (beatMs > 0) 60_000.0 / beatMs else 0.0
        val confidence = if (totalScore > 0) {
            (bestScore / (totalScore / 68.0) / 4.0).coerceIn(0.0, 1.0)
        } else 0.0

        // Sections from the energy curve (0.5s buckets).
        fun avg(from: Int, until: Int): Float {
            if (from >= norm.size) return 0f
            val slice = norm.subList(from.coerceAtLeast(0), until.coerceAtMost(norm.size))
            return if (slice.isEmpty()) 0f else slice.average().toFloat()
        }
        var dropMs = -1L
        var bestRise = 0.25f
        for (b in 4 until norm.size - 8) {
            val rise = avg(b, b + 8) - avg(b - 4, b)
            if (rise > bestRise) { bestRise = rise; dropMs = b * 500L }
        }
        var introEndMs = -1L
        for (b in norm.indices) {
            if (avg(b, b + 4) > 0.55f) { introEndMs = b * 500L; break }
        }
        var outroMs = -1L
        if (norm.size > 24) {
            for (b in norm.size - 8 downTo 16) {
                if (avg(b, norm.size) < 0.35f && avg(b - 8, b) > 0.5f) {
                    outroMs = b * 500L; break
                }
            }
        }
        val (camelot, keyName) = estimateKey(pcm)
        return Song(
            keyCamelot = camelot,
            keyName = keyName,
            beatOffsetMs = beatPhase(onset, bestLag),
            vocalish = vocalishScore(pcm),
            bpm = bpm,
            beatMs = beatMs,
            confidence = confidence,
            loudness = loudness,
            energy = norm,
            analysedMs = (seconds * 1000).toLong(),
            dropMs = dropMs,
            outroMs = outroMs,
            introEndMs = introEndMs,
        )
    }

    /** First-beat phase: onset peak position modulo the beat lag. */
    private fun beatPhase(onset: FloatArray, lagFrames: Int): Long {
        if (lagFrames <= 0) return 0
        var bestPhase = 0; var best = -1.0
        for (phase in 0 until lagFrames) {
            var score = 0.0; var f = phase
            while (f < onset.size) { score += onset[f]; f += lagFrames }
            if (score > best) { best = score; bestPhase = phase }
        }
        return bestPhase * 10L
    }

    /**
     * Key by chroma: Goertzel energy per pitch class over three
     * octaves on sampled windows, matched against Krumhansl major/
     * minor profiles. An estimate, labelled as such in the UI.
     */
    private fun estimateKey(pcm: FloatArray): Pair<Int, String> {
        val chroma = DoubleArray(12)
        val window = RATE * 2
        var start = RATE * 5
        var windows = 0
        while (start + window <= pcm.size && windows < 6) {
            for (pc in 0 until 12) {
                for (octave in 0 until 3) {
                    // A2=110Hz base; pitch class 9 = A.
                    val freq = 110.0 * Math.pow(2.0, (pc - 9) / 12.0 + octave)
                    chroma[pc] += goertzel(pcm, start, window, freq)
                }
            }
            start += RATE * 10; windows++
        }
        if (windows == 0 || chroma.sum() <= 0) return -1 to ""
        val major = doubleArrayOf(6.35,2.23,3.48,2.33,4.38,4.09,2.52,5.19,2.39,3.66,2.29,2.88)
        val minor = doubleArrayOf(6.33,2.68,3.52,5.38,2.60,3.53,2.54,4.75,3.98,2.69,3.34,3.17)
        var bestScore = -1e18; var bestRoot = 0; var bestMajor = true
        for (root in 0 until 12) {
            for ((profile, isMajor) in listOf(major to true, minor to false)) {
                var score = 0.0
                for (pc in 0 until 12) score += chroma[pc] * profile[(pc - root + 12) % 12]
                if (score > bestScore) { bestScore = score; bestRoot = root; bestMajor = isMajor }
            }
        }
        // Camelot: minor 8A = A minor (pc 9); major 8B = C major (pc 0).
        val number = if (bestMajor) ((bestRoot * 7) % 12) + 8 else (((bestRoot - 9) * 7) % 12 + 12) % 12 + 8
        val camelotNumber = ((number - 1) % 12) + 1
        val names = arrayOf("C","C#","D","D#","E","F","F#","G","G#","A","A#","B")
        val code = (camelotNumber - 1) + if (bestMajor) 12 else 0
        return code to "${camelotNumber}${if (bestMajor) "B" else "A"} ${names[bestRoot]}${if (bestMajor) "" else "m"}"
    }

    private fun goertzel(pcm: FloatArray, start: Int, length: Int, freq: Double): Double {
        val w = 2 * Math.PI * freq / RATE
        val coeff = 2 * cos(w)
        var s0 = 0.0; var s1 = 0.0; var s2 = 0.0
        var i = start
        while (i < start + length) {
            s0 = pcm[i] + coeff * s1 - s2; s2 = s1; s1 = s0; i += 2
        }
        return (s1 * s1 + s2 * s2 - coeff * s1 * s2).coerceAtLeast(0.0)
    }

    /**
     * Vocal-ish heuristic: sustained mid-band (300Hz-3kHz) energy
     * share. NOT stem separation — used only to avoid scratching
     * over likely-vocal moments.
     */
    private fun vocalishScore(pcm: FloatArray): Float {
        val window = RATE
        var start = RATE * 5; var windows = 0; var ratioSum = 0.0
        while (start + window <= pcm.size && windows < 4) {
            var mid = 0.0; var total = 0.0
            for (freq in listOf(300.0, 600.0, 1000.0, 1800.0, 3000.0)) {
                mid += goertzel(pcm, start, window, freq)
            }
            for (freq in listOf(60.0, 120.0, 5000.0, 8000.0)) {
                total += goertzel(pcm, start, window, freq)
            }
            if (mid + total > 0) ratioSum += mid / (mid + total)
            start += RATE * 12; windows++
        }
        return if (windows == 0) 0f else (ratioSum / windows).toFloat().coerceIn(0f, 1f)
    }

    private fun decode(uri: String, headers: Map<String, String>): FloatArray? {
        val extractor = MediaExtractor()
        try {
            if (uri.startsWith("http")) extractor.setDataSource(uri, headers)
            else extractor.setDataSource(uri)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (t in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(t)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    trackIndex = t; format = f; break
                }
            }
            val fmt = format ?: return null
            extractor.selectTrack(trackIndex)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return null
            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(fmt, null, null, 0)
            codec.start()
            val srcRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val channels = runCatching { fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }
                .getOrDefault(1).coerceIn(1, 2)
            val out = ArrayList<Float>(RATE * 60)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone && out.size < RATE * MAX_SECONDS) {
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
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val shorts = buffer.asShortBuffer()
                        val frames = shorts.remaining() / channels
                        val step = srcRate.toDouble() / RATE
                        var pos = 0.0
                        while (pos < frames) {
                            val frameIdx = pos.toInt()
                            var sum = 0f
                            for (c in 0 until channels) {
                                sum += shorts.get(frameIdx * channels + c) / 32768f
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
            if (out.isEmpty()) return null
            val result = FloatArray(out.size)
            for (k in out.indices) result[k] = out[k]
            return result
        } finally {
            extractor.release()
        }
    }
}
