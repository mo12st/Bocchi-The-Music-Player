package com.bocchi.player.playback

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import com.bocchi.player.playback.smart.AutomixModels
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Real stem separation for deck B with the bundled open-unmix vocals
 * model (vocals_umxhq_int8.onnx, MIT weights) — NOT centre/side.
 *
 * Pipeline, all on-device: decode deck B to stereo PCM, STFT
 * (4096 Hann, hop 1024 @44.1k — the front end UMX was trained on),
 * model inference in its fixed 960-frame windows stepped by 768
 * frames (192 frames of raised-cosine crossfade between windows, so
 * no window edge is ever audible), soft Wiener power mask from the
 * predicted vocal magnitude, smoothed over time/frequency against
 * musical noise, mask applied to the complex spectrogram (mix
 * phase), ISTFT overlap-add = vocals stem.
 * Music stem = mix − vocals, sample-exact. Stems are cached as WAV
 * in cacheDir; moving Vocals/Music re-renders the audible mix from
 * the two stems and deck B swaps to it in place.
 */
object DjStems {
    private const val TAG = "DjStems"
    private const val RATE = 44100
    private const val FFT = 4096
    private const val HOP = 1024
    private const val BINS = FFT / 2 + 1
    private const val FRAMES = 960 // model fixed width
    private const val OVERLAP_FRAMES = 192 // crossfaded between windows

    sealed interface Status {
        data object Idle : Status
        data class Separating(val percent: Int) : Status
        data object Ready : Status
        data class Failed(val reason: String) : Status
    }

    private val _status = MutableStateFlow<Status>(Status.Idle)
    val status: StateFlow<Status> = _status.asStateFlow()

    @Volatile var vocalFile: File? = null; private set
    @Volatile var musicFile: File? = null; private set
    @Volatile private var key: String? = null
    val ready: Boolean get() = _status.value == Status.Ready &&
        vocalFile?.exists() == true && musicFile?.exists() == true

    fun reset() {
        _status.value = Status.Idle
        vocalFile = null; musicFile = null; key = null
    }

    /** Blocking; call on IO. Returns true when stems are ready. */
    fun separate(context: Context, url: String, headers: Map<String, String>): Boolean {
        val k = Integer.toHexString(url.hashCode())
        if (key == k && ready) return true
        reset(); key = k
        val dir = File(context.cacheDir, "djstems").apply { mkdirs() }
        val voc = File(dir, "${k}_voc2.wav")
        val mus = File(dir, "${k}_mus2.wav")
        if (voc.length() > 44 && voc.length() == mus.length()) {
            vocalFile = voc; musicFile = mus; _status.value = Status.Ready
            return true
        }
        _status.value = Status.Separating(0)
        return try {
            val modelPath = AutomixModels.path(AutomixModels.VOCALS)
            val pcm = decode(context, url, headers)
                ?: error("Could not decode deck B for separation")
            val (left, right) = pcm
            val total = left.size
            val vocOut = RandomAccessFile(voc, "rw").apply { setLength(0); write(ByteArray(44)) }
            val musOut = RandomAccessFile(mus, "rw").apply { setLength(0); write(ByteArray(44)) }
            val session = OrtEnvironment.getEnvironment().createSession(
                modelPath,
                OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(2)
                    setCPUArenaAllocator(false)
                    setMemoryPatternOptimization(false)
                },
            )
            try {
                val segSamples = FRAMES * HOP
                val overlap = OVERLAP_FRAMES * HOP
                val stride = segSamples - overlap
                var start = 0
                // Tail of the previous window, crossfaded into the
                // head of the next: a window's first/last frames have
                // no model context on one side and their mask is the
                // least reliable, so they are faded out entirely
                // instead of meeting the next window at a hard seam
                // every ~22 s (the old audible glitch/artifact).
                var pending: Array<FloatArray>? = null
                while (start < total) {
                    val len = minOf(segSamples, total - start)
                    val vocSeg = separateSegment(session, left, right, start, len, total)
                    val prev = pending
                    if (prev != null) {
                        val n = minOf(overlap, len)
                        for (i in 0 until n) {
                            val w = (0.5 - 0.5 * cos(PI * (i + 0.5) / overlap)).toFloat()
                            vocSeg[0][i] = prev[0][i] * (1f - w) + vocSeg[0][i] * w
                            vocSeg[1][i] = prev[1][i] * (1f - w) + vocSeg[1][i] * w
                        }
                    }
                    val last = start + len >= total
                    val writeLen = if (last) len else stride
                    writePcm(vocOut, vocSeg[0], vocSeg[1], writeLen)
                    val musL = FloatArray(writeLen) { left[start + it] - vocSeg[0][it] }
                    val musR = FloatArray(writeLen) { right[start + it] - vocSeg[1][it] }
                    writePcm(musOut, musL, musR, writeLen)
                    _status.value = Status.Separating(
                        (minOf(start + len, total) * 100L / total).toInt(),
                    )
                    if (last) break
                    pending = arrayOf(
                        vocSeg[0].copyOfRange(stride, len),
                        vocSeg[1].copyOfRange(stride, len),
                    )
                    start += stride
                }
            } finally {
                runCatching { session.close() }
                writeHeader(vocOut, total); writeHeader(musOut, total)
                vocOut.close(); musOut.close()
            }
            vocalFile = voc; musicFile = mus
            _status.value = Status.Ready
            Log.i(TAG, "stems ready: $total samples")
            true
        } catch (e: Throwable) {
            Log.w(TAG, "separation failed", e)
            _status.value = Status.Failed(e.message ?: "Separation failed")
            false
        }
    }

    /** Render voc*g + mus*g to a WAV deck B can play. Blocking, IO. */
    fun renderMix(context: Context, vocalsGain: Float, musicGain: Float): File? {
        val voc = vocalFile ?: return null
        val mus = musicFile ?: return null
        if (!voc.exists() || !mus.exists()) return null
        val out = File(voc.parentFile, "${key}_mix2.wav")
        return try {
            val vIn = RandomAccessFile(voc, "r").apply { seek(44) }
            val mIn = RandomAccessFile(mus, "r").apply { seek(44) }
            val o = RandomAccessFile(out, "rw").apply { setLength(0); write(ByteArray(44)) }
            val bufV = ByteArray(65536); val bufM = ByteArray(65536)
            var samples = 0L
            while (true) {
                val n = vIn.read(bufV); if (n <= 0) break
                val m = mIn.read(bufM, 0, n); if (m <= 0) break
                val count = minOf(n, m) / 2
                val bb = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until count) {
                    val v = (bufV[i * 2].toInt() and 0xFF) or (bufV[i * 2 + 1].toInt() shl 8)
                    val u = (bufM[i * 2].toInt() and 0xFF) or (bufM[i * 2 + 1].toInt() shl 8)
                    val mixed = (v * vocalsGain + u * musicGain)
                        .coerceIn(-32768f, 32767f).toInt()
                    bb.putShort(mixed.toShort())
                }
                o.write(bb.array(), 0, count * 2)
                samples += count / 2
            }
            writeHeader(o, samples.toInt())
            vIn.close(); mIn.close(); o.close()
            out
        } catch (e: Throwable) {
            Log.w(TAG, "renderMix failed", e); null
        }
    }

    // ---- one 960-frame window through STFT -> UMX -> mask -> ISTFT ----
    private fun separateSegment(
        session: OrtSession, left: FloatArray, right: FloatArray,
        start: Int, len: Int, total: Int,
    ): Array<FloatArray> {
        val window = FloatArray(FFT) { (0.5 - 0.5 * cos(2 * PI * it / FFT)).toFloat() }
        // Complex spectrograms per channel: [ch][frame][bin] re/im.
        val re = Array(2) { Array(FRAMES) { FloatArray(BINS) } }
        val im = Array(2) { Array(FRAMES) { FloatArray(BINS) } }
        val mag = FloatArray(2 * BINS * FRAMES)
        val src = arrayOf(left, right)
        val frameRe = FloatArray(FFT); val frameIm = FloatArray(FFT)
        for (ch in 0..1) {
            for (f in 0 until FRAMES) {
                val base = start + f * HOP - FFT / 2
                for (i in 0 until FFT) {
                    // Real neighbouring samples outside this window
                    // (the crossfade hides the window edges anyway),
                    // reflect padding at the track ends — the
                    // centre/reflect convention UMX was trained on.
                    // Zero-padding here fed the model an abrupt
                    // silence it never saw and smeared the mask.
                    frameRe[i] = sampleAt(src[ch], base + i, total) * window[i]
                    frameIm[i] = 0f
                }
                fft(frameRe, frameIm, inverse = false)
                for (b in 0 until BINS) {
                    re[ch][f][b] = frameRe[b]; im[ch][f][b] = frameIm[b]
                    mag[(ch * BINS + b) * FRAMES + f] =
                        sqrt(frameRe[b] * frameRe[b] + frameIm[b] * frameIm[b])
                }
            }
        }
        val env = OrtEnvironment.getEnvironment()
        val backing = ByteBuffer.allocateDirect(mag.size * 4).order(ByteOrder.nativeOrder())
        backing.asFloatBuffer().put(mag)
        val shape = longArrayOf(1, 2, BINS.toLong(), FRAMES.toLong())
        val target = OnnxTensor.createTensor(env, backing.asFloatBuffer(), shape).use { tensor ->
            session.run(mapOf(session.inputNames.first() to tensor)).use { outputs ->
                val buf = (outputs.get(0) as OnnxTensor).floatBuffer
                FloatArray(mag.size).also { buf.get(it) }
            }
        }
        // Soft Wiener power mask, applied to complex mix (mix
        // phase). The old mask was sharpened toward binary
        // (m^1.5 renormalised), which is exactly what produces
        // musical-noise chirps and watery vocals; the plain power
        // ratio plus a [1,2,1] smoothing pass over time and
        // frequency keeps the split clear without the artifacts.
        // Mask is built in place over mag; target is the scratch.
        for (i in mag.indices) {
            mag[i] = wienerMask(mag[i], target[i])
        }
        smoothMask(mag, target)
        for (ch in 0..1) for (f in 0 until FRAMES) for (b in 0 until BINS) {
            val m = mag[(ch * BINS + b) * FRAMES + f]
            re[ch][f][b] *= m; im[ch][f][b] *= m
        }
        // ISTFT overlap-add.
        val out = Array(2) { FloatArray(len) }
        val norm = FloatArray(len)
        for (ch in 0..1) {
            for (f in 0 until FRAMES) {
                frameRe.fill(0f); frameIm.fill(0f)
                for (b in 0 until BINS) {
                    frameRe[b] = re[ch][f][b]; frameIm[b] = im[ch][f][b]
                    if (b in 1 until FFT / 2) {
                        frameRe[FFT - b] = re[ch][f][b]
                        frameIm[FFT - b] = -im[ch][f][b]
                    }
                }
                fft(frameRe, frameIm, inverse = true)
                val base = f * HOP - FFT / 2
                for (i in 0 until FFT) {
                    val idx = base + i
                    if (idx in 0 until len) {
                        out[ch][idx] += frameRe[i] * window[i]
                        if (ch == 0) norm[idx] += window[i] * window[i]
                    }
                }
            }
        }
        for (ch in 0..1) for (i in 0 until len) {
            // Interior norm is 1.5 (Hann, hop FFT/4); dividing by a
            // near-zero norm at the edges would amplify mask error
            // into a click, so taper instead.
            out[ch][i] = if (norm[i] > 0.25f) out[ch][i] / norm[i]
            else out[ch][i] * (norm[i] / 0.25f) / 0.25f
        }
        return out
    }

    /** Reflect-padded sample read, torch.stft centre convention. */
    private fun sampleAt(src: FloatArray, idx: Int, total: Int): Float {
        if (idx in 0 until total) return src[idx]
        if (total <= 1) return 0f
        val period = 2 * (total - 1)
        var m = idx % period
        if (m < 0) m += period
        if (m >= total) m = period - m
        return src[m]
    }

    /** Separable [1,2,1]/4 smoothing of a [2][BINS][FRAMES] mask. */
    internal fun smoothMask(mask: FloatArray, scratch: FloatArray) {
        // Over time (frames are the fast axis).
        for (ch in 0..1) for (b in 0 until BINS) {
            val base = (ch * BINS + b) * FRAMES
            for (f in 0 until FRAMES) {
                val prev = mask[base + maxOf(0, f - 1)]
                val next = mask[base + minOf(FRAMES - 1, f + 1)]
                scratch[base + f] = (prev + 2f * mask[base + f] + next) * 0.25f
            }
        }
        // Over frequency (bins stride FRAMES apart).
        for (ch in 0..1) for (f in 0 until FRAMES) {
            for (b in 0 until BINS) {
                val i = (ch * BINS + b) * FRAMES + f
                val prev = scratch[(ch * BINS + maxOf(0, b - 1)) * FRAMES + f]
                val next = scratch[(ch * BINS + minOf(BINS - 1, b + 1)) * FRAMES + f]
                mask[i] = (prev + 2f * scratch[i] + next) * 0.25f
            }
        }
    }

    /** Soft Wiener power mask for one bin; voc clamped to the mix. */
    internal fun wienerMask(mix: Float, voc: Float): Float {
        val v = voc.coerceIn(0f, mix)
        val mus = mix - v
        return (v * v) / (v * v + mus * mus + 1e-12f)
    }

    private fun fft(re: FloatArray, im: FloatArray, inverse: Boolean) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val ang = 2 * PI / len * if (inverse) 1 else -1
            val wr = cos(ang).toFloat(); val wi = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var cwr = 1f; var cwi = 0f
                for (k in 0 until len / 2) {
                    val ur = re[i + k]; val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cwr - im[i + k + len / 2] * cwi
                    val vi = re[i + k + len / 2] * cwi + im[i + k + len / 2] * cwr
                    re[i + k] = ur + vr; im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi
                    val nwr = cwr * wr - cwi * wi; cwi = cwr * wi + cwi * wr; cwr = nwr
                }
                i += len
            }
            len = len shl 1
        }
        if (inverse) for (i in 0 until n) { re[i] /= n; im[i] /= n }
    }

    // ---- decode whole track to stereo float @44.1k ----
    private fun decode(
        context: Context, url: String, headers: Map<String, String>,
    ): Pair<FloatArray, FloatArray>? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            if (url.startsWith("http")) extractor.setDataSource(url, headers)
            else extractor.setDataSource(context, Uri.parse(url), null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)
                    ?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
            var rate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE))
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else RATE
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0); codec.start()
            val leftChunks = ArrayList<FloatArray>(); val rightChunks = ArrayList<FloatArray>()
            val info = MediaCodec.BufferInfo()
            var inputDone = false; var outputDone = false
            val maxSamples = RATE * 600
            var total = 0
            while (!outputDone && total < maxSamples) {
                if (!inputDone) {
                    val idx = codec.dequeueInputBuffer(10_000)
                    if (idx >= 0) {
                        val buf = codec.getInputBuffer(idx)!!
                        val size = extractor.readSampleData(buf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(idx, 0, 0, 0,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(idx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = codec.outputFormat
                        if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                            channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE))
                            rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (f.containsKey(MediaFormat.KEY_PCM_ENCODING))
                            pcmEncoding = f.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    }
                    outIdx >= 0 -> {
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0)
                            outputDone = true
                        if (info.size > 0) {
                            val buf = codec.getOutputBuffer(outIdx)!!
                            buf.order(ByteOrder.LITTLE_ENDIAN)
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            // Honour the decoder's PCM encoding:
                            // reading float output as shorts is
                            // pure noise, and taking only FL/FR of
                            // a 5.1 track drops the centre vocal.
                            val bytesPerSample =
                                if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
                            val frames = buf.remaining() / (bytesPerSample * maxOf(1, channels))
                            val floats = if (bytesPerSample == 4) buf.asFloatBuffer() else null
                            val shorts = if (bytesPerSample == 2) buf.asShortBuffer() else null
                            fun sample(frame: Int, ch: Int): Float {
                                val idx = frame * channels + ch
                                return floats?.get(idx) ?: (shorts!!.get(idx) / 32768f)
                            }
                            val l = FloatArray(frames); val r = FloatArray(frames)
                            for (i in 0 until frames) {
                                if (channels >= 6) {
                                    // FL FR C LFE SL SR: centre and
                                    // surrounds folded in, LFE out.
                                    val c = sample(i, 2) * 0.707f
                                    l[i] = (sample(i, 0) + c + sample(i, 4) * 0.5f) * 0.7f
                                    r[i] = (sample(i, 1) + c + sample(i, 5) * 0.5f) * 0.7f
                                } else {
                                    l[i] = sample(i, 0)
                                    r[i] = sample(i, if (channels > 1) 1 else 0)
                                }
                            }
                            leftChunks += l; rightChunks += r; total += frames
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                    }
                }
            }
            if (total == 0) return null
            var left = flatten(leftChunks); var right = flatten(rightChunks)
            if (rate != RATE) {
                left = resample(left, rate); right = resample(right, rate)
            }
            return left to right
        } catch (e: Throwable) {
            Log.w(TAG, "decode failed", e); return null
        } finally {
            runCatching { codec?.stop() }; runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun flatten(chunks: List<FloatArray>): FloatArray {
        val out = FloatArray(chunks.sumOf { it.size }); var o = 0
        for (c in chunks) { c.copyInto(out, o); o += c.size }
        return out
    }

    /**
     * Catmull-Rom cubic resample to 44.1k. Linear interpolation
     * (the old code) aliases audibly on 48k sources and the model
     * then separates the aliasing as if it were content.
     */
    private fun resample(input: FloatArray, fromRate: Int): FloatArray {
        if (input.isEmpty()) return input
        val outLen = (input.size.toLong() * RATE / fromRate).toInt()
        val out = FloatArray(outLen)
        fun at(i: Int) = input[i.coerceIn(0, input.size - 1)]
        for (i in 0 until outLen) {
            val pos = i.toDouble() * fromRate / RATE
            val i0 = pos.toInt()
            val t = (pos - i0).toFloat()
            val p0 = at(i0 - 1); val p1 = at(i0); val p2 = at(i0 + 1); val p3 = at(i0 + 2)
            out[i] = 0.5f * ((2f * p1) + (-p0 + p2) * t +
                (2f * p0 - 5f * p1 + 4f * p2 - p3) * t * t +
                (-p0 + 3f * p1 - 3f * p2 + p3) * t * t * t)
        }
        return out
    }

    private fun writePcm(out: RandomAccessFile, l: FloatArray, r: FloatArray, len: Int) {
        val bb = ByteBuffer.allocate(len * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until len) {
            bb.putShort((l[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
            bb.putShort((r[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        }
        out.write(bb.array())
    }

    private fun writeHeader(out: RandomAccessFile, samples: Int) {
        val dataBytes = samples * 4
        val bb = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray()); bb.putInt(36 + dataBytes)
        bb.put("WAVE".toByteArray()); bb.put("fmt ".toByteArray())
        bb.putInt(16); bb.putShort(1); bb.putShort(2)
        bb.putInt(RATE); bb.putInt(RATE * 4); bb.putShort(4); bb.putShort(16)
        bb.put("data".toByteArray()); bb.putInt(dataBytes)
        out.seek(0); out.write(bb.array())
    }
}
