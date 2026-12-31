package com.bocchi.player.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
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
        if (filter == 0f && echo == 0f && reverb == 0f &&
            highPass == 0f && flanger == 0f && beatRepeat == 0f && !stemActive) {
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
