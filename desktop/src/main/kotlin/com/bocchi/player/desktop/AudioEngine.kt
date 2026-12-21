package com.bocchi.player.desktop

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.FloatControl
import javax.sound.sampled.SourceDataLine

/**
 * The desktop transport: decode a file to PCM once, then feed a line from an
 * offset, so pause and seek are the same operation as play.
 *
 * Decoding the whole track into memory is deliberate for the first build. It
 * makes seek exact and gapless and it costs about 10 MB per stereo minute at
 * 44.1 kHz, which is nothing next to the library itself. A streaming decoder
 * is the follow-up if a single file ever has to exceed what memory allows.
 */
class AudioEngine {
    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs

    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    /**
     * How many tracks have played to their own end. The player advances when
     * this changes, so a pause or a seek never looks like a finished track.
     */
    private val _completed = MutableStateFlow(0L)
    val completed: StateFlow<Long> = _completed

    /**
     * What the file that is playing actually is: "16-bit PCM · 44.1 kHz".
     * The player shows it, so it is the decoded format rather than the
     * file's name or a guess from its extension.
     */
    private val _formatSummary = MutableStateFlow("")
    val formatSummary: StateFlow<String> = _formatSummary

    @Volatile private var pcm: ByteArray? = null
    @Volatile private var format: AudioFormat? = null
    @Volatile private var frameBytes: Int = 4
    @Volatile private var frameRate: Float = 44_100f
    @Volatile private var startFrame: Long = 0
    @Volatile private var gain: Float = 1f

    /** The mixer to play through, or null for whatever the system calls the default. */
    @Volatile private var output: javax.sound.sampled.Mixer? = null

    /** The file that is loaded, so a change of output can pick it up where it was. */
    @Volatile private var loaded: File? = null

    fun outputMixer(): javax.sound.sampled.Mixer? = output

    /**
     * Plays through [mixer] from now on, keeping the track and the place in it.
     * A machine with several outputs expects the choice to hold while the music
     * is playing, not only for the next track.
     */
    fun setOutput(mixer: javax.sound.sampled.Mixer?) {
        if (mixer === output) return
        val file = loaded
        val wasPlaying = _playing.value
        val at = _positionMs.value
        output = mixer
        if (file == null) return
        load(file, autoplay = wasPlaying)
        seekTo(at)
    }

    /** The equalizer and 8D, built for whatever format the last load decoded. */
    @Volatile var chain: DspChain? = null
        private set

    private var line: SourceDataLine? = null
    private var worker: Thread? = null
    private val lock = Any()

    /** Loads [file] and starts playing from the top. */
    fun load(file: File, autoplay: Boolean = true) {
        synchronized(lock) {
            stopLocked()
            _error.value = null
            try {
                val decoded = decode(file)
                loaded = file
                pcm = decoded.first
                format = decoded.second
                frameBytes = decoded.second.frameSize.coerceAtLeast(1)
                frameRate = decoded.second.frameRate.coerceAtLeast(1f)
                _formatSummary.value = describe(decoded.second)
                val frames = decoded.first.size / frameBytes
                _durationMs.value = (frames * 1000.0 / frameRate).toLong()
                val c = chain
                if (c == null || c.centres.size == 0) chain = DspChain(frameRate)
                chain?.let { it.enabled = eqEnabled; it.eightD = eightD; it.gainsDb = eqGains }
                startFrame = 0
                _positionMs.value = 0
            } catch (t: Throwable) {
                pcm = null
                _durationMs.value = 0
                _positionMs.value = 0
                _error.value = t.message ?: t::class.simpleName
                _playing.value = false
                return
            }
        }
        if (autoplay) play()
    }

    private fun describe(format: AudioFormat): String {
        val bits = format.sampleSizeInBits
        val encoding = when {
            format.encoding == AudioFormat.Encoding.PCM_SIGNED ||
                format.encoding == AudioFormat.Encoding.PCM_UNSIGNED -> "PCM"
            format.encoding == AudioFormat.Encoding.PCM_FLOAT -> "PCM float"
            else -> format.encoding.toString()
        }
        val khz = format.sampleRate / 1000.0
        val rate = if (khz % 1.0 == 0.0) "${khz.toInt()} kHz" else String.format(java.util.Locale.ROOT, "%.1f kHz", khz)
        return "$bits-bit $encoding · $rate"
    }

    fun play() {
        synchronized(lock) {
            val data = pcm ?: return
            val fmt = format ?: return
            if (worker != null) return
            val info = DataLine.Info(SourceDataLine::class.java, fmt)
            // getLine throws rather than answering null on a machine with no
            // sound card at all, which is every headless build box. That is a
            // missing output, not a crash: say so and let the player draw.
            val out = try {
                // The chosen mixer if there is one, otherwise the system default.
                output?.getLine(info) as? SourceDataLine ?: AudioSystem.getLine(info) as? SourceDataLine
            } catch (t: Throwable) {
                null
            }
            if (out == null) {
                _error.value = "no audio output for ${fmt.sampleRate.toInt()} Hz"
                return
            }
            out.open(fmt)
            applyGain(out)
            out.start()
            line = out
            _playing.value = true
            val startAt = (startFrame * frameBytes).toInt()
            worker = Thread({
                // A track that reaches the end of its own samples is finished;
                // one that is stopped early is not, and must not advance the queue.
                var reachedEnd = false
                try {
                    var at = startAt
                    while (at < data.size) {
                        val n = minOf(16_384, data.size - at)
                        val chunk = ByteArray(n)
                        System.arraycopy(data, at, chunk, 0, n)
                        // The chain works on a copy: the decoded track stays
                        // untouched, so turning the equalizer off is instant
                        // and a seek replays exactly the same samples.
                        chain?.process(chunk, 0, n)
                        var written = 0
                        while (written < n) {
                            val w = out.write(chunk, written, n - written)
                            if (w <= 0) break
                            written += w
                        }
                        if (written <= 0) break
                        at += n
                        startFrame = (at / frameBytes).toLong()
                        _positionMs.value = (startFrame * 1000.0 / frameRate).toLong()
                    }
                    reachedEnd = true
                } catch (_: Throwable) {
                    // A closed line on stop lands here; it is not an error worth showing.
                } finally {
                    runCatching { out.drain(); out.stop(); out.close() }
                    synchronized(lock) {
                        if (line === out) {
                            line = null
                            worker = null
                            _playing.value = false
                            if (reachedEnd) _completed.value = _completed.value + 1
                        }
                    }
                }
            }, "bocchi-audio").apply { isDaemon = true; start() }
        }
    }

    fun pause() {
        synchronized(lock) {
            stopLocked()
            _playing.value = false
        }
    }

    fun toggle() = if (_playing.value) pause() else play()

    fun seekTo(ms: Long) {
        val data = pcm
        val frames = if (data != null && frameBytes > 0) data.size / frameBytes else 0
        val target = (ms.coerceIn(0, _durationMs.value) * frameRate / 1000.0).toLong()
            .coerceIn(0, frames.toLong())
        val wasPlaying = _playing.value
        synchronized(lock) {
            stopLocked()
            startFrame = target
            _positionMs.value = (target * 1000.0 / frameRate).toLong()
        }
        if (wasPlaying) play()
    }

    fun setVolume(level: Float) {
        gain = level.coerceIn(0f, 1f)
        line?.let { applyGain(it) }
    }

    // What the chain should be doing, kept here so a chain built later (on the
    // next load, at that file's sample rate) starts in the right state.
    @Volatile private var eqEnabled = false
    @Volatile private var eightD = false
    @Volatile private var eqGains = FloatArray(10)

    fun setEqualizer(enabled: Boolean, gains: FloatArray) {
        eqEnabled = enabled
        eqGains = gains.copyOf()
        chain?.let { it.enabled = enabled; it.gainsDb = eqGains }
    }

    fun setEightD(on: Boolean) {
        eightD = on
        chain?.let { it.eightD = on }
    }

    fun release() {
        synchronized(lock) { stopLocked() }
    }

    private fun applyGain(out: SourceDataLine) {
        runCatching {
            if (out.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                val c = out.getControl(FloatControl.Type.MASTER_GAIN) as FloatControl
                // Square the slider so the middle of the bar sounds like half, not 0.7.
                val db = if (gain <= 0.0001f) c.minimum else (20.0 * kotlin.math.log10(gain.toDouble())).toFloat()
                c.value = db.coerceIn(c.minimum, c.maximum)
            }
        }
    }

    private fun stopLocked() {
        val out = line
        line = null
        val w = worker
        worker = null
        runCatching { out?.stop(); out?.close() }
        w?.interrupt()
    }

    private fun decode(file: File): Pair<ByteArray, AudioFormat> {
        AudioSystem.getAudioInputStream(file).use { raw ->
            val base = raw.format
            val pcmFormat = AudioFormat(
                AudioFormat.Encoding.PCM_SIGNED,
                base.sampleRate,
                16,
                base.channels,
                base.channels * 2,
                base.sampleRate,
                false,
            )
            val converted = if (base.encoding == AudioFormat.Encoding.PCM_SIGNED && base.sampleSizeInBits == 16) {
                raw
            } else {
                AudioSystem.getAudioInputStream(pcmFormat, raw)
            }
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = converted.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
            return out.toByteArray() to pcmFormat
        }
    }
}
