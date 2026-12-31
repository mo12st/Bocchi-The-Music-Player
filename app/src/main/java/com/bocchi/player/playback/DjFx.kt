package com.bocchi.player.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin as ksin
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.math.roundToInt

/**
 * Deck B's effects: a one-pole low-pass (filter), a feedback delay (echo)
 * and a small Schroeder-style comb reverb. Amounts are 0..1, set live from
 * the deck; at 0 the samples pass through untouched. 16-bit PCM only —
 * anything else is left alone rather than mangled.
 */
@UnstableApi
class DjFxProcessor : BaseAudioProcessor() {

    @Volatile var filterAmount = 0f
    @Volatile var echoAmount = 0f
    @Volatile var reverbAmount = 0f
    /** High-pass sweep 0..1 (bass removal for bass swaps). */
    @Volatile var highPassAmount = 0f
    /** Flanger 0..1: modulated short delay. */
    @Volatile var flangerAmount = 0f
    /** Beat repeat 0..1: freezes a short loop slice (roll). */
    @Volatile var beatRepeatAmount = 0f
    /** Centre (vocals) gain 0..1; 1 = untouched. */
    @Volatile var vocalsGain = 1f
    /** Side (music) gain 0..1; 1 = untouched. */
    @Volatile var musicGain = 1f
    /** 3-band EQ (pro mixer): 0.5 = flat, 0 = kill (-60 dB), 1 = +6 dB. */
    @Volatile var eqLow = 0.5f
    @Volatile var eqMid = 0.5f
    @Volatile var eqHigh = 0.5f
    /** Split-cue channel routing: per-ear gains, ramped click-free. */
    @Volatile var leftGain = 1f
    @Volatile var rightGain = 1f
    private var smoothLeft = 1f
    private var smoothRight = 1f

    private var channels = 0
    private var sampleRate = 0
    private var lpState = FloatArray(0)
    private var echoBuffers = arrayOf<FloatArray>()
    private var echoIndex = 0
    private var combBuffers = arrayOf<Array<FloatArray>>()
    private var combIndex = IntArray(0)
    private var hpState = FloatArray(0)
    private var hpPrevIn = FloatArray(0)
    private var flangerBuffers = arrayOf<FloatArray>()
    private var flangerIndex = 0
    private var flangerPhase = 0.0
    // RBJ biquads: low shelf 200 Hz, peaking 1 kHz, high shelf 4 kHz.
    private class Biquad {
        var b0=1f; var b1=0f; var b2=0f; var a1=0f; var a2=0f
        var x1=FloatArray(0); var x2=FloatArray(0); var y1=FloatArray(0); var y2=FloatArray(0)
        fun run(ch:Int, x:Float):Float {
            val y = b0*x + b1*x1[ch] + b2*x2[ch] - a1*y1[ch] - a2*y2[ch]
            x2[ch]=x1[ch]; x1[ch]=x; y2[ch]=y1[ch]; y1[ch]=y; return y
        }
        fun clear(){ x1.fill(0f);x2.fill(0f);y1.fill(0f);y2.fill(0f) }
    }
    private val eqBands = arrayOf(Biquad(), Biquad(), Biquad())
    private var eqCached = floatArrayOf(-1f,-1f,-1f)
    private fun eqCoeffs() {
        val amounts = floatArrayOf(eqLow, eqMid, eqHigh)
        if (amounts.contentEquals(eqCached) || sampleRate<=0) return
        eqCached = amounts.copyOf()
        val freqs = doubleArrayOf(200.0, 1000.0, 4000.0)
        for (i in 0..2) {
            // 0 -> -60 dB (kill), 0.5 -> 0 dB, 1 -> +6 dB.
            val db = if (amounts[i] < 0.5f) (amounts[i]/0.5f - 1f) * 60f
                     else (amounts[i]-0.5f)/0.5f * 6f
            val a = 10.0.pow(db/40.0)
            val w = 2*Math.PI*freqs[i]/sampleRate
            val alpha = ksin(w)/(2*0.9)
            val cw = cos(w); val sq = 2*Math.sqrt(a)*alpha
            val bq = eqBands[i]; var b0=0.0;var b1=0.0;var b2=0.0;var a0=1.0;var a1=0.0;var a2=0.0
            when(i){
                0 -> { b0=a*((a+1)-(a-1)*cw+sq); b1=2*a*((a-1)-(a+1)*cw); b2=a*((a+1)-(a-1)*cw-sq)
                       a0=(a+1)+(a-1)*cw+sq; a1=-2*((a-1)+(a+1)*cw); a2=(a+1)+(a-1)*cw-sq }
                2 -> { b0=a*((a+1)+(a-1)*cw+sq); b1=-2*a*((a-1)+(a+1)*cw); b2=a*((a+1)+(a-1)*cw-sq)
                       a0=(a+1)-(a-1)*cw+sq; a1=2*((a-1)-(a+1)*cw); a2=(a+1)-(a-1)*cw-sq }
                else -> { b0=1+alpha*a; b1=-2*cw; b2=1-alpha*a; a0=1+alpha/a; a1=-2*cw; a2=1-alpha/a }
            }
            bq.b0=(b0/a0).toFloat(); bq.b1=(b1/a0).toFloat(); bq.b2=(b2/a0).toFloat()
            bq.a1=(a1/a0).toFloat(); bq.a2=(a2/a0).toFloat()
        }
    }
    private var repeatBuffers = arrayOf<FloatArray>()
    private var repeatIndex = 0
    private var repeatFrozen = false

    override fun onConfigure(input: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (input.encoding != C.ENCODING_PCM_16BIT || input.channelCount < 1) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        channels = input.channelCount
        sampleRate = input.sampleRate
        lpState = FloatArray(channels)
        // 375 ms echo, the classic dotted feel at club tempos.
        echoBuffers = Array(channels) { FloatArray((sampleRate * 0.375f).roundToInt().coerceAtLeast(1)) }
        echoIndex = 0
        val combMs = floatArrayOf(29.7f, 31.1f, 34.3f, 36.9f)
        combBuffers = Array(channels) {
            Array(combMs.size) { FloatArray((sampleRate * combMs[it] / 1000f).roundToInt().coerceAtLeast(1)) }
        }
        combIndex = IntArray(combMs.size)
        hpState = FloatArray(channels); hpPrevIn = FloatArray(channels)
        flangerBuffers = Array(channels) { FloatArray((sampleRate * 0.02f).roundToInt().coerceAtLeast(1)) }
        flangerIndex = 0; flangerPhase = 0.0
        // ~1/8 note at club tempo slice for beat repeat/roll.
        repeatBuffers = Array(channels) { FloatArray((sampleRate * 0.125f).roundToInt().coerceAtLeast(1)) }
        repeatIndex = 0; repeatFrozen = false
        eqBands.forEach { it.x1=FloatArray(channels);it.x2=FloatArray(channels);it.y1=FloatArray(channels);it.y2=FloatArray(channels) }
        eqCached = floatArrayOf(-1f,-1f,-1f)
        return input
    }

    override fun onFlush() {
        lpState.fill(0f)
        echoBuffers.forEach { it.fill(0f) }
        combBuffers.forEach { channel -> channel.forEach { it.fill(0f) } }
        hpState.fill(0f); hpPrevIn.fill(0f)
        flangerBuffers.forEach { it.fill(0f) }
        repeatBuffers.forEach { it.fill(0f) }
        repeatFrozen = false
        eqBands.forEach { it.clear() }
    }

    override fun onReset() {
        channels = 0
        sampleRate = 0
        lpState = FloatArray(0)
        echoBuffers = arrayOf()
        combBuffers = arrayOf()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val frameBytes = 2 * channels
        if (frameBytes == 0) return
        val frames = inputBuffer.remaining() / frameBytes
        if (frames == 0) return
        val out = replaceOutputBuffer(frames * frameBytes)
        val filter = filterAmount.coerceIn(0f, 1f)
        val echo = echoAmount.coerceIn(0f, 1f)
        val reverb = reverbAmount.coerceIn(0f, 1f)
        val highPass = highPassAmount.coerceIn(0f, 1f)
        val flanger = flangerAmount.coerceIn(0f, 1f)
        val beatRepeat = beatRepeatAmount.coerceIn(0f, 1f)
        val vocals = vocalsGain.coerceIn(0f, 1f)
        val music = musicGain.coerceIn(0f, 1f)
        val stemActive = channels == 2 && (vocals != 1f || music != 1f)
        val eqActive = eqLow != 0.5f || eqMid != 0.5f || eqHigh != 0.5f
        if (eqActive) eqCoeffs()
        if (filter == 0f && echo == 0f && reverb == 0f &&
            highPass == 0f && flanger == 0f && beatRepeat == 0f && !stemActive && !eqActive &&
            leftGain == 1f && rightGain == 1f && smoothLeft == 1f && smoothRight == 1f) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        inputBuffer.order(ByteOrder.nativeOrder())
        out.order(ByteOrder.nativeOrder())
        // Filter amount sweeps the cutoff from open down to a muffled ~300 Hz.
        val cutoffHz = 18_000f * exp(-4.1f * filter)
        val alpha = (1f - exp(-2f * Math.PI.toFloat() * cutoffHz / sampleRate)).coerceIn(0f, 1f)
        repeat(frames) {
            // Click-free channel routing ramp (~11 ms time constant).
            smoothLeft += (leftGain - smoothLeft) * 0.002f
            smoothRight += (rightGain - smoothRight) * 0.002f
            if (kotlin.math.abs(smoothLeft - leftGain) < 0.001f) smoothLeft = leftGain
            if (kotlin.math.abs(smoothRight - rightGain) < 0.001f) smoothRight = rightGain
            // Mid/side stem split first: centre carries the singer,
            // sides carry the stereo music. Honest centre-channel
            // separation — the bundled unmix model only yields a
            // vocal mask (no phase/ISTFT), so it cannot render
            // real-time stems; this can, on every device.
            var stemL = 0f; var stemR = 0f
            if (stemActive) {
                val l = inputBuffer.short / 32768f
                val r = inputBuffer.short / 32768f
                val mid = (l + r) / 2f; val side = (l - r) / 2f
                stemL = mid * vocals + side * music
                stemR = mid * vocals - side * music
                // Rewind: the per-channel loop below re-reads via stem vars.
            }
            for (ch in 0 until channels) {
                var sample = if (stemActive) (if (ch == 0) stemL else stemR)
                    else inputBuffer.short / 32768f
                if (eqActive) for (band in eqBands) sample = band.run(ch, sample)
                if (filter > 0f) {
                    lpState[ch] += alpha * (sample - lpState[ch])
                    sample = lpState[ch]
                }
                if (highPass > 0f) {
                    // One-pole high-pass; amount sweeps cutoff up.
                    val hpAlpha = (1f - highPass * 0.92f).coerceIn(0.02f, 1f)
                    val outHp = hpAlpha * (hpState[ch] + sample - hpPrevIn[ch])
                    hpPrevIn[ch] = sample; hpState[ch] = outHp
                    sample = outHp
                }
                if (flanger > 0f && flangerBuffers.isNotEmpty()) {
                    val buffer = flangerBuffers[ch]
                    val delaySamples = ((0.003 + 0.0025 * sin(flangerPhase)) * sampleRate)
                        .toInt().coerceIn(1, buffer.size - 1)
                    val read = (flangerIndex - delaySamples + buffer.size) % buffer.size
                    val delayed = buffer[read]
                    buffer[flangerIndex] = sample + delayed * 0.35f
                    sample += delayed * flanger * 0.6f
                }
                if (beatRepeat > 0f && repeatBuffers.isNotEmpty()) {
                    val buffer = repeatBuffers[ch]
                    if (!repeatFrozen) buffer[repeatIndex] = sample
                    // Crossfade live<->frozen slice by amount.
                    sample = sample * (1f - beatRepeat) + buffer[repeatIndex] * beatRepeat
                }
                if (echo > 0f) {
                    val buffer = echoBuffers[ch]
                    val delayed = buffer[echoIndex]
                    buffer[echoIndex] = sample + delayed * 0.38f
                    sample += delayed * echo * 0.55f
                }
                if (reverb > 0f) {
                    var wet = 0f
                    val combs = combBuffers[ch]
                    for (i in combs.indices) {
                        val buffer = combs[i]
                        val delayed = buffer[combIndex[i]]
                        buffer[combIndex[i]] = sample + delayed * 0.72f
                        wet += delayed
                    }
                    sample += wet / combs.size * reverb * 0.5f
                }
                // Soft limiter: no clipping spikes when effects stack.
                sample *= if (ch == 0) smoothLeft else smoothRight
                val limited = tanh(sample.toDouble()).toFloat()
                out.putShort((limited.coerceIn(-1f, 1f) * 32767f).roundToInt().toShort())
            }
            if (echoBuffers.isNotEmpty()) {
                echoIndex = (echoIndex + 1) % echoBuffers[0].size
            }
            for (i in combIndex.indices) {
                combIndex[i] = (combIndex[i] + 1) % combBuffers[0][i].size
            }
            if (flangerBuffers.isNotEmpty()) {
                flangerIndex = (flangerIndex + 1) % flangerBuffers[0].size
                flangerPhase += 2 * Math.PI * 0.25 / sampleRate
            }
            if (repeatBuffers.isNotEmpty()) {
                repeatIndex = (repeatIndex + 1) % repeatBuffers[0].size
                if (repeatIndex == 0) repeatFrozen = beatRepeat > 0.05f
            }
        }
        out.flip()
    }
}

/** Phase 3: Deck A (main player) gets its own FX/EQ processor,
 *  inserted in PlaybackService's audio chain. All amounts default
 *  to neutral, so normal playback is untouched until DJ moves it. */
object DjDeckAFx {
    val processor = DjFxProcessor()
    fun reset() {
        processor.filterAmount = 0f; processor.echoAmount = 0f
        processor.reverbAmount = 0f; processor.highPassAmount = 0f
        processor.flangerAmount = 0f; processor.beatRepeatAmount = 0f
        processor.vocalsGain = 1f; processor.musicGain = 1f
        processor.eqLow = 0.5f; processor.eqMid = 0.5f; processor.eqHigh = 0.5f
        processor.leftGain = 1f; processor.rightGain = 1f
    }
}
