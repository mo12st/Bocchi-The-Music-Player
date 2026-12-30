package com.bocchi.player.data.lyrics

import com.bocchi.player.data.DebugLog
import com.bocchi.player.data.Http
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

/**
 * Lightweight, on-demand lyric translation.
 *
 * Translation models are deliberately not installed on the device. A model for
 * every app language would cost tens of megabytes each; translated lyric text
 * is normally only a few kilobytes. Requests are batched and the compact result
 * is kept in a bounded cache under [Context.getCacheDir], so Android may reclaim
 * it and the feature can never grow without limit.
 */
object LyricsTranslation {
    sealed interface Result {
        data class Translated(
            val lines: List<LyricLine>,
            val sourceLanguage: String,
            val fromCache: Boolean,
            /**
             * True when this is the fast answer and a better one — the Egyptian
             * model, or the user's own key — is still on its way. It arrives on
             * [upgrades]; the caller asks for nothing more.
             */
            val arriving: Boolean = false,
        ) : Result

        data class SameLanguage(val language: String) : Result
        data object Unavailable : Result

        /** The service could not be reached at all — offline, blocked or throttled. */
        data object Network : Result
    }

    /** What came back after a fast answer had already been shown. */
    sealed interface LateAnswer {
        data class Arrived(val lines: List<LyricLine>) : LateAnswer

        /** The model path finished without a usable answer; nothing more is coming. */
        data object Failed : LateAnswer
    }

    /**
     * A late answer for a translation that was shown fast first, keyed by track
     * and target so a screen showing something else can ignore it.
     */
    data class Upgrade(
        val trackId: String,
        val targetLanguage: String,
        val answer: LateAnswer,
    )

    private val _upgrades = MutableSharedFlow<Upgrade>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /**
     * The second answer, when there is one: the Egyptian model (or the user's
     * key) landing after the endpoint's own translation was already on screen.
     * Emitted exactly once per fast answer, and never when the model was the
     * first answer.
     */
    val upgrades: SharedFlow<Upgrade> = _upgrades.asSharedFlow()

    /**
     * Work that outlives the caller. A model request the screen is no longer
     * waiting for still has to finish and be cached, or every later tap pays
     * for it again; cancelling a screen must not throw that away.
     */
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    sealed interface RomanizationResult {
        data class Romanized(
            val lines: List<LyricLine>,
            val sourceLanguage: String,
            val fromCache: Boolean,
        ) : RomanizationResult

        data object AlreadyRomanized : RomanizationResult
        data object Unavailable : RomanizationResult
    }

    private const val ENDPOINT = "https://translate.googleapis.com/translate_a/single"
    // The same API on a second host. When one is blocked or throttled on a
    // carrier the other often still answers, and a listener on a phone in a
    // country that filters Google sees no difference.
    private const val FALLBACK_ENDPOINT = "https://translate.google.com/translate_a/single"
    private const val INPUT_TOOLS_ENDPOINT = "https://inputtools.google.com/request"
    // Version 3 invalidates answers cached before the Latin-script retry existed;
    // otherwise a song that once came back untranslated would never take the
    // repaired path after the app is updated.
    private const val CACHE_VERSION = 3
    private const val CACHE_DIRECTORY = "lyrics_translation_v3"
    private const val MAX_CACHE_BYTES = 2L * 1024L * 1024L
    private const val MAX_BATCH_CHARS = 3_500
    private const val MAX_PARALLEL_REQUESTS = 4
    // Input Tools changes ASCII digits to the destination script, so match the
    // private-use wrapper rather than assuming the counter remains ASCII.
    // Either private-use character closes it: a Chinese answer (zh-CN, zh-TW)
    // comes back with the closing U+E001 turned into a second U+E000, and a
    // marker that never closed left the whole song as one part, so every
    // translation into Chinese came back Unavailable.
    private val markerRegex = Regex("\\uE000[^\\uE000\\uE001]*[\\uE000\\uE001]")

    /** A batch's answer, cut back into one string per line it was sent. */
    internal fun splitMarked(body: String): List<String> = body.split(markerRegex).map(String::trim)
    private val json = Json { ignoreUnknownKeys = true }
    private val diskMutex = Mutex()
    private val memory = object {
        private val entries = object : LinkedHashMap<String, CachedTranslation>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<String, CachedTranslation>) = size > 12
        }

        @Synchronized fun get(key: String): CachedTranslation? = entries[key]

        @Synchronized fun put(key: String, value: CachedTranslation) {
            entries[key] = value
        }
    }

    /**
     * Where translated lyrics are kept between runs — the phone's cache
     * directory, the desktop's media cache. Null keeps them in memory only.
     */
    @Volatile
    var cacheDir: File? = null

    private const val TAG = "LyricsTranslation"
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    /** Set when no host answered at all, cleared at the start of every attempt. */
    @Volatile
    private var networkFailure = false
    private val client by lazy {
        Http.client.newBuilder()
            .callTimeout(12, TimeUnit.SECONDS)
            .connectTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    @Serializable
    private data class CachedTranslation(
        val version: Int = CACHE_VERSION,
        val sourceLanguage: String,
        val targetLanguage: String,
        val texts: List<String>,
    )

    private data class TextSlot(
        val lineIndex: Int,
        val background: Boolean,
        val text: String,
        val sectionHeader: Boolean,
    )

    private data class Batch(
        val slots: List<TextSlot>,
        val payload: String,
    )

    private data class BatchAnswer(
        val translations: List<String>,
        val sourceLanguage: String,
        val sourceWeight: Int,
    )

    suspend fun translate(
        trackId: String,
        lines: List<LyricLine>,
        targetLanguageTag: String,
    ): Result {
        // Sent as given rather than reduced to a base language: zh-CN and
        // zh-TW are the same language in two scripts, and canonicalising either
        // to "zh" hands back Simplified whichever one was asked for. The
        // narrowing is still done, but only where it belongs — in
        // [sameLanguage], which is asking a different question.
        networkFailure = false
        val requested = targetLanguageTag.trim()
        if (requested.isBlank() || lines.isEmpty()) return Result.Unavailable

        val slots = flatten(lines)
        if (slots.isEmpty()) return Result.Unavailable
        val egyptian = requested.equals(MASRI_CODE, ignoreCase = true)
        // An Arabic song asked for in Egyptian is already there; no request, and
        // no reason to make him wait for an answer he already has.
        if (egyptian && mostlyArabic(slots)) return Result.SameLanguage("ar")

        // The model is always asked for Egyptian, and for any other language
        // once the user has brought a key. It is never the only answer: the
        // endpoint below answers in about a second, so the model gets
        // [MODEL_GRACE_MS] to be first and otherwise arrives on [upgrades]
        // while that answer is already on screen. This is the whole point — the
        // model takes seconds, its provider allows one request per 45 seconds,
        // and neither may hold the lyrics hostage.
        var arriving = false
        if (egyptian) {
            // Egyptian means Egyptian: Google's fast answer is Modern Standard
            // Arabic, and showing it under an Egyptian label is simply wrong.
            // Wait for the dialect model and fail honestly if it cannot answer.
            return modelTranslation(trackId, lines, slots, requested)
        }
        if (geminiKey()?.isNotBlank() == true) {
            val keyed = geminiKey()?.isNotBlank() == true
            val model = work.async { modelTranslation(trackId, lines, slots, requested) }
            val early = withTimeoutOrNull(if (keyed) MODEL_GRACE_KEYED_MS else MODEL_GRACE_MS) { model.await() }
            if (early is Result.Translated || early is Result.SameLanguage) return early
            arriving = true
            work.launch {
                val late = model.await()
                _upgrades.emit(
                    Upgrade(
                        trackId = trackId,
                        targetLanguage = requested,
                        answer = (late as? Result.Translated)
                            ?.let { LateAnswer.Arrived(it.lines) }
                            ?: LateAnswer.Failed,
                    ),
                )
            }
        }
        // Egyptian Arabic is plain Arabic to the endpoint: it is the model that
        // knows the dialect, and the fast answer is the same either way.
        val target = wireTarget(requested)
        val cacheKey = cacheKey(trackId, target, slots)
        val cached = memory.get(cacheKey) ?: readCache(cacheKey)?.also {
            memory.put(cacheKey, it)
        }
        if (cached != null && cached.version == CACHE_VERSION && cached.texts.size == slots.size) {
            return if (sameLanguage(cached.sourceLanguage, target)) {
                Result.SameLanguage(cached.sourceLanguage)
            } else {
                Result.Translated(
                    lines = rebuild(lines, slots, cached.texts),
                    sourceLanguage = cached.sourceLanguage,
                    fromCache = true,
                    arriving = arriving,
                )
            }
        }

        val batches = batches(slots)
        val answers = coroutineScope {
            // Two short requests at a time keeps a long lyric fast without
            // competing with playback for every connection in the pool.
            batches.chunked(MAX_PARALLEL_REQUESTS).flatMap { group ->
                group.map { batch -> async { requestBatch(batch, target) } }.awaitAll()
            }
        }
        if (answers.any { it == null }) return if (networkFailure) Result.Network else Result.Unavailable
        val complete = answers.filterNotNull()
        val source = complete
            .groupBy { canonicalLanguage(it.sourceLanguage) }
            .maxByOrNull { (_, values) -> values.sumOf { it.sourceWeight } }
            ?.key
            .orEmpty()
        if (source.isBlank()) return if (networkFailure) Result.Network else Result.Unavailable

        var translated = complete.flatMap { it.translations }
        if (translated.size != slots.size) return Result.Unavailable

        // Google's ordinary auto-detection understands many Latin-script
        // Hindi/Urdu/Punjabi lyrics, but its NMT occasionally returns whole
        // phrases unchanged ("tera hone laga hoon" is a common example). If a
        // sizeable part of a Latin-script source survived untouched, use
        // Google's Input Tools to restore the detected language's native script
        // and translate that. Keep the first answer unless the retry actually
        // transforms more of the song, so names and genuinely bilingual lyrics
        // do not get worse merely because they contain Latin text.
        if (
            !sameLanguage(source, target) &&
            predominantlyLatin(slots) &&
            unchangedWeight(slots, translated) * 3 >= slots.sumOf { it.text.length }
        ) {
            val retried = retryRomanizedTranslation(batches, source, target)
            if (
                retried != null &&
                retried.size == slots.size &&
                unchangedWeight(slots, retried) < unchangedWeight(slots, translated)
            ) {
                translated = retried
            }
        }
        val entry = CachedTranslation(
            sourceLanguage = source,
            targetLanguage = target,
            texts = translated,
        )
        memory.put(cacheKey, entry)
        writeCache(cacheKey, entry)

        return if (sameLanguage(source, target)) {
            Result.SameLanguage(source)
        } else {
            Result.Translated(
                lines = rebuild(lines, slots, translated),
                sourceLanguage = source,
                fromCache = false,
                arriving = arriving,
            )
        }
    }

    // ---- Egyptian Arabic, by a language model ---------------------------------
    //
    // Google's endpoint cannot map an idiom to an idiom, so this one asks a
    // hosted model (Pollinations' anonymous text API: no key, no cost). It is an
    // approximation and is labelled as one. The service is slow and throttles
    // per IP, so nothing here waits in a queue behind one request: the song is
    // deduplicated, cut into small chunks, and each chunk is raced across
    // models with staggered hedges — the first answer whose lines pass the
    // quality gate wins and the losers are cancelled. A failure is reported as
    // Unavailable/Network, never as a literal Google translation.
    const val MASRI_CODE = "ar-EG"

    /** What the endpoint is asked for: Egyptian Arabic is Arabic to Google. */
    private fun wireTarget(tag: String): String =
        if (tag.equals(MASRI_CODE, ignoreCase = true)) "ar" else tag

    /**
     * Which cache a model answer belongs in. Keyed by the path that produced it:
     * a song translated by the free endpoint and the same song translated by the
     * user's own key are different answers, and changing the key must not serve
     * the old one.
     */
    private fun modelVariant(target: String): String = when {
        !target.equals(MASRI_CODE, ignoreCase = true) -> "model-$target-v1"
        geminiKey()?.isNotBlank() == true -> "masri-gemini-v13"
        else -> "masri-llm-v13"
    }
    private const val MASRI_ENDPOINT = "https://text.pollinations.ai/openai"

    /**
     * Free no-key providers, best first. Live-tested 2026-12-30 on the same
     * 8 lyric lines (incl. idioms): Free.ai Qwen3-30B answered in 2.2s with
     * 8/8 clean Egyptian lines; GrexLabs auto:free 4.3s, rougher; Pollinations
     * openai-fast is Nemotron Lightning — the weak model behind هبوسى/بشه —
     * and caps at 30 replies/day. Each is per-IP quota, so the chain falls
     * through when one is exhausted instead of failing the song.
     */
    private data class MasriProvider(val endpoint: String, val model: String, val browserHeaders: Boolean = false)

    private val MASRI_PROVIDERS = listOf(
        MasriProvider("https://api.free.ai/v1/chat/completions", "auto"),
        MasriProvider("https://www.grexlabs.in/api/v1/chat/completions", "auto:free", browserHeaders = true),
        MasriProvider(MASRI_ENDPOINT, "openai-fast"),
    )

    /**
     * The racers for one chunk, with the delay before each joins the race.
     * The fast model usually answers first; the hedges only fire when it is
     * still silent, so a healthy answer costs one request and a hung one is
     * overtaken instead of waited out. The user's Gemini key, when present,
     * races from zero alongside the first of these.
     */
    // Live-checked 2026-12-30: the anonymous API offers ONE model,
    // openai-fast ("openai" is its alias, "mistral" 404s), capped at
    // 30 replies/day per network. Racing aliases/chunks burned that cap
    // in a few songs and then every translation failed with 402.
    private val MASRI_RACERS = listOf(
        "openai-fast" to 0L,
    )
    private const val MASRI_CACHE_DIRECTORY = "lyrics_masri_v7"

    // A chunk is one request's whole job. Output tokens are the latency, so a
    // whole song in one reply is the slowest possible shape; ~28 lines keeps
    // each reply short and lets chunks run side by side.
    private const val MASRI_CHUNK_LINES = 90
    private const val MASRI_CHUNK_CHARS = 9_000
    private const val MASRI_PARALLEL_CHUNKS = 1
    private const val MASRI_MAX_FILES = 1_200

    /** Hard ceiling for one chunk's race, hedges and throttled retries included. */
    private const val MASRI_DEADLINE_MS = 90_000L

    /**
     * The longest wait the service's own "Retry after Ns" hint may ask for.
     * It used to be a minute, honoured serially by the whole song; now only
     * the throttled racer waits, inside its chunk's deadline, while the
     * other racers and chunks keep running. It stays generous because a
     * parallel chunk that loses the IP's single slot must outwait the chunk
     * holding it, not fail the song.
     */
    private const val MAX_RETRY_WAIT_MS = 20_000L
    // How long the fast answer is held back to let the model be first. The free
    // endpoint has never answered inside a second, so it is not given one; a
    // key's own model usually answers in a few seconds, so it is given room to
    // land first and spare the lyrics a second swap.
    private const val MODEL_GRACE_MS = 1_200L
    private const val MODEL_GRACE_KEYED_MS = 6_000L
    /** When the service last said to come back, if it named a time. */
    @Volatile
    private var masriNotBefore = 0L
    private val masriClient by lazy {
        Http.client.newBuilder()
            .callTimeout(90, TimeUnit.SECONDS)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(85, TimeUnit.SECONDS)
            .build()
    }

    /** Whole songs and chunks alike, keyed as on disk; a re-tap never re-asks. */
    private val masriMemory = object {
        private val entries = object : LinkedHashMap<String, List<String>>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<String, List<String>>) = size > 48
        }

        @Synchronized fun get(key: String): List<String>? = entries[key]

        @Synchronized fun put(key: String, value: List<String>) {
            entries[key] = value
        }
    }

    /**
     * Translations already running, by cache key. A second tap, or a screen
     * reopened mid-flight, joins the running race instead of starting a
     * second one against the same throttled service. The work lives in
     * [work], so leaving the screen neither cancels it nor loses the cache
     * entry it is about to write.
     */
    private val masriInFlight = HashMap<String, Deferred<Result>>()

    /** Where the Egyptian translations live: app storage, not the cache Android may empty. */
    @Volatile
    var persistentDir: File? = null

    private fun mostlyArabic(slots: List<TextSlot>): Boolean {        var arabic = 0
        var letters = 0
        slots.forEach { slot ->
            slot.text.forEach { c ->
                if (c.isLetter()) {
                    letters++
                    if (c in '\u0600'..'\u06FF') arabic++
                }
            }
        }
        return letters > 0 && arabic * 2 >= letters
    }

    /**
     * The model's answer for a whole song, from the cache when it has one.
     * [target] is the code the user asked for, not the endpoint's: [MASRI_CODE]
     * means Egyptian, and anything else is the language a keyed model writes in.
     */
    private suspend fun modelTranslation(
        trackId: String,
        lines: List<LyricLine>,
        slots: List<TextSlot>,
        target: String = MASRI_CODE,
    ): Result {
        val egyptian = target.equals(MASRI_CODE, ignoreCase = true)
        // An Arabic song asked for in Egyptian is already there; asked for in
        // Spanish it is not, and the model has real work to do.
        if (egyptian && mostlyArabic(slots)) return Result.SameLanguage("ar")
        val key = cacheKey(trackId, modelVariant(target), slots)
        (masriMemory.get(key) ?: readMasri(key)?.also { masriMemory.put(key, it) })
            ?.takeIf { it.size == slots.size }
            ?.let { texts ->
                return Result.Translated(rebuild(lines, slots, texts), "und", fromCache = true)
            }
        // Join a race already running for this exact song instead of starting
        // a second one; it runs in [work], so this caller leaving the screen
        // does not cancel it and the cache still gets written.
        val running = synchronized(masriInFlight) {
            masriInFlight[key] ?: work.async {
                doModelTranslation(key, lines, slots, target)
            }.also { deferred ->
                masriInFlight[key] = deferred
                deferred.invokeOnCompletion {
                    synchronized(masriInFlight) {
                        if (masriInFlight[key] === deferred) masriInFlight.remove(key)
                    }
                }
            }
        }
        return running.await()
    }

    private suspend fun doModelTranslation(
        key: String,
        lines: List<LyricLine>,
        slots: List<TextSlot>,
        target: String,
    ): Result {
        networkFailure = false
        // A chorus sung four times is translated once. Identical lines get
        // the identical Egyptian line back, which is what a song wants
        // anyway, and the model never pays output tokens for repeats.
        val uniqueIndex = LinkedHashMap<String, Int>()
        val unique = ArrayList<String>()
        val slotUnique = slots.map { slot ->
            val normalized = slot.text.trim()
            uniqueIndex.getOrPut(normalized) {
                unique += normalized
                unique.lastIndex
            }
        }
        // Small chunks, side by side. Each chunk is cached on its own, so a
        // song that failed halfway, or another song sharing a chorus chunk,
        // reuses what already landed instead of starting over.
        val chunks = ArrayList<List<Int>>()
        var current = ArrayList<Int>()
        var chars = 0
        unique.indices.forEach { index ->
            if (current.isNotEmpty() &&
                (current.size >= MASRI_CHUNK_LINES || chars + unique[index].length > MASRI_CHUNK_CHARS)
            ) {
                chunks += current
                current = ArrayList()
                chars = 0
            }
            current += index
            chars += unique[index].length
        }
        if (current.isNotEmpty()) chunks += current

        val variant = modelVariant(target)
        val permits = Semaphore(MASRI_PARALLEL_CHUNKS)
        val answers = coroutineScope {
            chunks.map { chunk ->
                async(Dispatchers.IO) {
                    val texts = chunk.map { unique[it] }
                    val chunkKey = "chunk-" + textsKey(variant, texts)
                    (masriMemory.get(chunkKey) ?: readMasri(chunkKey)?.also {
                        masriMemory.put(chunkKey, it)
                    })?.takeIf { it.size == texts.size }?.let { return@async it }
                    val raced = permits.withPermit { raceChunk(texts, target) }
                        ?: return@async null
                    val clean = raced.map(::stripGloss)
                    masriMemory.put(chunkKey, clean)
                    writeMasri(chunkKey, clean)
                    clean
                }
            }.awaitAll()
        }
        if (answers.any { it == null }) return if (networkFailure) Result.Network else Result.Unavailable
        val byUnique = arrayOfNulls<String>(unique.size)
        chunks.zip(answers).forEach { (chunk, answer) ->
            chunk.zip(answer!!).forEach { (index, text) -> byUnique[index] = text }
        }
        val out = slotUnique.map { byUnique[it] ?: return Result.Unavailable }
        masriMemory.put(key, out)
        writeMasri(key, out)
        return Result.Translated(rebuild(lines, slots, out), "und", fromCache = false)
    }

    /** Cache key for a set of lines alone, with no track: chunks are shared. */
    private fun textsKey(variant: String, texts: List<String>): String {
        val source = buildString {
            append(variant)
            texts.forEach { append('\u0000').append(it) }
        }
        return MessageDigest.getInstance("SHA-256")
            .digest(source.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    /** A detected source language: wire code for the gloss endpoint, name for the prompt. */
    private data class SourceLang(val code: String, val name: String)

    /**
     * What language the song is actually in. The prompt used to say only
     * "a foreign song" with English examples, so a Vietnamese song was
     * guessed at from how its words look and came back invented nonsense
     * (هفعل في ناقورنا). Script first, then the letters and stopwords that
     * only one Latin-script language uses; English is the default because
     * most of the catalogue is.
     */
    private fun detectSourceLanguage(texts: List<String>): SourceLang {
        val all = texts.joinToString(" ")
        fun countIn(vararg ranges: IntRange): Int = all.count { c -> ranges.any { c.code in it } }
        when {
            countIn(0xAC00..0xD7AF) > 2 -> return SourceLang("ko", "Korean")
            countIn(0x3040..0x30FF) > 2 -> return SourceLang("ja", "Japanese")
            countIn(0x0E00..0x0E7F) > 2 -> return SourceLang("th", "Thai")
            countIn(0x0590..0x05FF) > 2 -> return SourceLang("he", "Hebrew")
            countIn(0x0370..0x03FF) > 2 -> return SourceLang("el", "Greek")
            countIn(0x0900..0x097F) > 2 -> return SourceLang("hi", "Hindi")
            countIn(0x0600..0x06FF) > 2 -> return SourceLang("ar", "Arabic")
            countIn(0x0400..0x04FF) > 2 ->
                return if (all.any { it in "іїєґІЇЄҐ" }) SourceLang("uk", "Ukrainian")
                else SourceLang("ru", "Russian")
            countIn(0x4E00..0x9FFF) > 2 -> return SourceLang("zh", "Chinese")
        }
        val lower = all.lowercase(Locale.ROOT)
        // Letters only Vietnamese stacks this way: đ ơ ư ă, and tone marks on
        // nearly every vowel. Romanian shares ă/â but brings ș/ț instead.
        if (lower.any { it in "șț" }) return SourceLang("ro", "Romanian")
        val vietnameseLetters = lower.count { it in "đơư" }
        // Only stacked Vietnamese tones count, never a plain acute/grave:
        // a Spanish chorus is full of á/é and is not Vietnamese.
        val toneMarks = lower.count { it.code in 0x0300..0x036F } +
            lower.count { it in "ảãạằắẳẵặầấẩẫậẻẽẹềếểễệỉĩịỏõọồốổỗộờớởỡợủũụừứửữựỷỹỵ" }
        if (vietnameseLetters > 0 || toneMarks >= 3) return SourceLang("vi", "Vietnamese")
        if (lower.any { it in "şğış" }) return SourceLang("tr", "Turkish")
        if (lower.any { it in "łżź" }) return SourceLang("pl", "Polish")
        if (lower.any { it in "őű" }) return SourceLang("hu", "Hungarian")
        val words = lower.split(Regex("[^\\p{L}]+")).filter { it.isNotBlank() }
        val stopwords = mapOf(
            SourceLang("vi", "Vietnamese") to setOf("anh", "em", "mình", "không", "đừng", "đời", "thêm", "vài", "khi", "đang", "uống", "gặp", "lại", "thế", "gian", "xoay", "nơi", "đây", "chẳng", "chả", "mà", "chi"),
            SourceLang("es", "Spanish") to setOf("que", "los", "las", "una", "con", "por", "para", "amor", "corazón", "quiero", "cuando", "siempre", "nunca", "contigo", "sin", "del"),
            SourceLang("pt", "Portuguese") to setOf("que", "não", "você", "amor", "coração", "quero", "quando", "sempre", "nunca", "comigo", "sem", "dos", "das"),
            SourceLang("fr", "French") to setOf("je", "tu", "les", "des", "une", "avec", "pour", "amour", "coeur", "veux", "quand", "toujours", "jamais", "sans", "dans", "est"),
            SourceLang("de", "German") to setOf("ich", "du", "die", "das", "und", "mit", "für", "liebe", "herz", "will", "wenn", "immer", "nie", "ohne", "ist", "nicht"),
            SourceLang("it", "Italian") to setOf("che", "gli", "una", "con", "per", "amore", "cuore", "voglio", "quando", "sempre", "mai", "senza", "sono", "non"),
            SourceLang("id", "Indonesian") to setOf("aku", "kamu", "yang", "dan", "cinta", "hati", "ingin", "ketika", "selalu", "tidak", "tanpa", "dengan", "ini", "itu"),
            SourceLang("nl", "Dutch") to setOf("ik", "je", "het", "een", "met", "voor", "liefde", "hart", "wil", "als", "altijd", "nooit", "zonder", "niet", "van"),
            SourceLang("en", "English") to setOf("the", "you", "and", "love", "heart", "want", "when", "always", "never", "without", "with", "your", "all", "time"),
        )
        val best = stopwords.maxByOrNull { (_, set) -> words.count { it in set } }
        val bestScore = best?.let { (_, set) -> words.count { it in set } } ?: 0
        val englishScore = words.count { it in stopwords.getValue(SourceLang("en", "English")) }
        return if (best != null && bestScore >= 2 && bestScore > englishScore) best.key
        else SourceLang("en", "English")
    }

    /**
     * Step one for a non-English song: a literal English gloss from the
     * endpoint that already translates everything else, so the model adapts
     * a meaning it was handed instead of guessing at Vietnamese. The gloss
     * is never shown; Egyptian is still written by the model alone.
     */
    private suspend fun englishGloss(texts: List<String>, source: SourceLang): List<String>? {
        if (source.code == "en" || source.code == "ar") return null
        val slots = texts.mapIndexed { i, text -> TextSlot(i, background = false, text, sectionHeader = false) }
        val answer = requestBatch(Batch(slots, payload(slots)), "en", source.code) ?: return null
        val gloss = answer.translations.map(String::trim)
        return gloss.takeIf { it.size == texts.size && it.none(String::isBlank) }
    }

    /**
     * One chunk, raced. The Gemini key (when present) and the fast free model
     * start together; slower models join only if the race is still open at
     * their hedge delay. Answers merge line by line under the quality gate:
     * the first clean version of each line is kept, so one fusha word no
     * longer discards a whole song and buys three serial retries. The race
     * ends the moment every line is clean, or shortly after an answer that
     * is already good enough (at most a tenth of its lines broken) if no
     * cleaner one is landing; losers are cancelled, HTTP calls included.
     */
    private suspend fun raceChunk(texts: List<String>, target: String): List<String>? {
        val egyptian = target.equals(MASRI_CODE, ignoreCase = true)
        val source = detectSourceLanguage(texts)
        val gloss = if (egyptian) englishGloss(texts, source) else null
        // The user's Gemini key is PRIMARY for Egyptian, not a racer: the
        // free model answers faster with garbage (nonsense lines, Chinese
        // characters) and used to win the race before Gemini landed.
        if (egyptian && geminiKey()?.isNotBlank() == true) {
            val answer = runCatching { geminiRacer(texts, target, source, gloss) }.getOrNull()
            if (answer != null && answer.size == texts.size) {
                return repairMasri(texts, answer, source, gloss) { bad, prompt ->
                    val key = geminiKey()?.trim().orEmpty()
                    if (key.isEmpty()) null
                    else geminiCall(key, prompt).first?.let { parseMasriArray(it, bad.size) }
                }
            }
            // Gemini unreachable: fall through to the free model.
        }
        val racers = ArrayList<Pair<Long, suspend () -> List<String>?>>()
        if (!egyptian && geminiKey()?.isNotBlank() == true) {
            val gemini: suspend () -> List<String>? = { geminiRacer(texts, target, source, gloss) }
            racers += 0L to gemini
        }
        if (egyptian) {
            MASRI_RACERS.forEach { (model, hedgeMs) ->
                val racer: suspend () -> List<String>? = { pollinationsRacer(model, texts, source, gloss) }
                racers += hedgeMs to racer
            }
        }
        if (racers.isEmpty()) return null
        val raced = coroutineScope {
            val answers = Channel<List<String>?>(Channel.UNLIMITED)
            val jobs = racers.map { (hedgeMs, racer) ->
                launch(Dispatchers.IO) {
                    if (hedgeMs > 0) delay(hedgeMs)
                    val answer = runCatching { racer() }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrNull()
                    answers.trySend(answer)
                }
            }
            var best: List<String>? = null
            var remaining = jobs.size
            val deadline = System.currentTimeMillis() + MASRI_DEADLINE_MS
            while (remaining > 0) {
                val wait = deadline - System.currentTimeMillis()
                if (wait <= 0) break
                val answer = withTimeoutOrNull(wait) { answers.receive() } ?: break
                remaining--
                if (answer == null || answer.size != texts.size) continue
                best = answer
                break // one free model; waiting cannot produce a cleaner one
            }
            jobs.forEach { it.cancel() }
            best
        } ?: return null
        if (!egyptian) return raced.mapIndexed { i, it -> it.takeIf(String::isNotBlank) ?: texts[i] }
        // Quota-aware repair: ONE extra request, bad lines only. The free
        // cap is 30 replies/day, so a clean song costs 1 and a broken one 2.
        return repairMasri(texts, raced, source, gloss) { bad, prompt -> masriChain(bad, prompt) }
    }

    /**
     * Re-asks only the lines that failed [masriLineBroken], showing the
     * model its own bad attempt. A line still broken after repair falls
     * back to the original lyric — honest English beats Chinese garbage.
     */
    private suspend fun repairMasri(
        texts: List<String>,
        answer: List<String>,
        source: SourceLang,
        gloss: List<String>?,
        ask: suspend (List<String>, String) -> List<String>?,
    ): List<String> {
        val out = answer.toMutableList()
        val bad = masriBrokenLines(texts, out).sorted()
        if (bad.isNotEmpty()) {
            val prompt = buildString {
                append("You adapted ").append(source.name).append(" song lines into spoken Cairo Egyptian and some came out WRONG: ")
                append("nonsense, literal, fusha, or foreign characters. Rewrite ONLY these ")
                append(bad.size).append(" lines. Meaning first: understand what the singer feels, ")
                append("then say it the way an Egyptian song would. ONLY Arabic letters, spoken ")
                append("Egyptian (لو، اللي، ده، مش، عايز، عشان، كده، أوي، دلوقتي، إزاي، ليه), ")
                append("never fusha (إذا، الذي، سوف، ليس، أيضا، جدا، الآن، ماذا، لماذا، كيف), ")
                append("never word-by-word, never a foreign script, never an invented word ")
                append("Egyptians do not say. Understand the ").append(source.name)
                append(" meaning first (the literal English gloss under each line is that meaning), ")
                append("then say it in Egyptian, about the same length as the source. ")
                append("Reply ONLY a JSON array of exactly ").append(bad.size).append(" strings.\n\n")
                bad.forEachIndexed { n, i ->
                    append(n + 1).append(". ").append(source.name).append(": ").append(texts[i])
                    gloss?.getOrNull(i)?.let { append("\n   Literal English meaning: ").append(it) }
                    append("\n   Your wrong attempt: ").append(out[i]).append('\n')
                }
            }
            val fixed = runCatching { ask(bad.map { texts[it] }, prompt) }.getOrNull()
            if (fixed != null && fixed.size == bad.size) {
                val candidate = out.toMutableList()
                bad.forEachIndexed { n, i -> candidate[i] = fixed[n] }
                val stillBroken = masriBrokenLines(texts, candidate)
                bad.forEach { i -> if (i !in stillBroken) out[i] = candidate[i] }
            }
        }
        val broken = masriBrokenLines(texts, out)
        return out.mapIndexed { i, line ->
            if (i in broken) texts[i] else line
        }
    }

    /** One Gemini attempt. No serial retry: the race is the retry. */
    private suspend fun geminiRacer(
        texts: List<String>,
        target: String,
        source: SourceLang = SourceLang("en", "English"),
        gloss: List<String>? = null,
    ): List<String>? {
        val key = geminiKey()?.trim().orEmpty()
        if (key.isEmpty()) return null
        val (reply, _) = geminiCall(key, modelPrompt(texts, target, source, gloss))
        return reply?.let { parseMasriArray(it, texts.size) }
    }

    /**
     * One Pollinations model. A throttled attempt waits and retries inside
     * this racer only — that usually means another chunk holds the IP's
     * slot — while every other racer and chunk keeps running; the race
     * deadline is what finally cuts it off.
     */
    private suspend fun pollinationsRacer(
        model: String,
        texts: List<String>,
        source: SourceLang,
        gloss: List<String>?,
    ): List<String>? = masriChain(texts, masriPrompt(texts, source, gloss))

    /** Tries each free provider in order; first usable answer wins. */
    private suspend fun masriChain(texts: List<String>, prompt: String): List<String>? {
        for (provider in MASRI_PROVIDERS) {
            when (val reply = masriRequest(provider, texts, prompt)) {
                is MasriReply.Lines -> return reply.lines
                is MasriReply.Retry -> {
                    // One short wait-and-retry for a throttled provider, then move on.
                    delay(minOf(reply.waitMs, 3_000L))
                    val again = masriRequest(provider, texts, prompt)
                    if (again is MasriReply.Lines) return again.lines
                }
                MasriReply.Failed -> Unit
            }
        }
        return null
    }

    private val glossRegex = Regex("\\s*(\\[[^\\]]*]|\\([^)]*\\)|（[^）]*）)")

    /** Drops any bracketed or parenthetical gloss the model added; keeps the line if nothing else is left. */
    internal fun stripGloss(line: String): String =
        line.replace(glossRegex, "").trim().ifBlank { line.trim() }

    /**
     * A line is broken when it is not clean spoken Egyptian. Hard rejects:
     * any letter outside Arabic/Latin script (the free model has shipped
     * Chinese characters mid-line: "وبه 底下 الزجاجة"), mostly-non-Arabic
     * letters, leftover foreign words, and fusha forms (word-matched, so
     * "لم" inside another word does not condemn a good line).
     */
    private fun masriLineBroken(line: String, sourceLine: String? = null): Boolean {
        val text = line.trim()
        if (text.isBlank()) return true
        var arabic = 0
        var letters = 0
        for (c in text) {
            if (!c.isLetter()) continue
            letters++
            when {
                c in '\u0600'..'\u06FF' || c in '\u0750'..'\u077F' ||
                    c in '\uFB50'..'\uFDFF' || c in '\uFE70'..'\uFEFF' -> arabic++
                c in 'a'..'z' || c in 'A'..'Z' -> Unit
                else -> return true // CJK, kana, hangul, Cyrillic, Hebrew, Thai…
            }
        }
        if (letters == 0 || arabic * 10 < letters * 7) return true
        val hooks = setOf("baby", "oh", "yeah", "la", "na", "hey", "ooh", "ah")
        val latinWords = Regex("[A-Za-z]{2,}").findAll(text)
            .map { it.value.lowercase() }.filter { it !in hooks }.count()
        if (latinWords > 1) return true
        val banned = setOf(
            "إذا", "الذي", "التي", "هذا", "هذه", "ذلك", "سوف", "لن", "ليس",
            "أيضا", "جدا", "الآن", "ماذا", "لماذا", "أريد", "أستطيع", "يجب",
            "طوال", "كلما", "عندما", "أتنفس", "كيف", "أنت", "نحن", "هم",
        )
        val words = text.split(Regex("[^\\p{L}]+")).filter { it.isNotBlank() }
        if (words.any { it in banned }) return true
        // Invented words the weak model has actually shipped when it could
        // not read the source language. Real Egyptian never contains them.
        val nonsense = listOf("ناقور", "هفعل", "حستك", "هغلحن", "هبوسى", "هبوسي")
        if (nonsense.any { it in text }) return true
        // The same content word twice in one line (أنا حستك، حستك) is the
        // model stuttering on a word it invented, unless the source repeats.
        val sourceWords = sourceLine?.lowercase(Locale.ROOT)
            ?.split(Regex("[^\\p{L}]+"))?.filter { it.isNotBlank() }.orEmpty()
        val repeated = words.groupingBy { it }.eachCount()
            .any { (word, count) -> count >= 2 && word.length >= 3 && word !in MASRI_COMMON_WORDS }
        if (repeated && sourceWords.groupingBy { it }.eachCount().values.none { it >= 2 }) return true
        // A long source line answered with two words (عايز؟ عشانك؟) was not
        // understood, whatever those words are.
        if (sourceLine != null && sourceWords.size >= 6 && words.size <= 2) return true
        return false
    }

    /** Words an Egyptian song legitimately repeats across unrelated lines. */
    private val MASRI_COMMON_WORDS = setOf(
        "قلبي", "قلبك", "حبيبي", "حبيبتي", "عشانك", "عشان", "وحشاني", "وحشني",
        "الليل", "الدنيا", "الحب", "حبك", "عيني", "عيوني", "روحي", "عمري",
        "مش", "ما", "لو", "اللي", "ده", "دي", "في", "على", "من", "معايا",
        "هفضل", "لسه", "دلوقتي", "كده", "أوي", "اوي", "طول", "الوقت", "يوم",
        "نشرب", "سهرة", "كاس", "إزازة", "ازازة", "فرحة", "ناس", "كلامك",
    )

    /**
     * Every broken line in an answer, including the cross-line tell: the
     * same uncommon word turning up in lines whose sources share nothing
     * (ناقورنا in two unrelated Vietnamese lines) is an invented word the
     * model is leaning on, not a rhyme.
     */
    private fun masriBrokenLines(texts: List<String>, answer: List<String>): Set<Int> {
        val broken = texts.indices.filter { masriLineBroken(answer[it], texts[it]) }.toMutableSet()
        val wordLines = HashMap<String, MutableSet<Int>>()
        answer.forEachIndexed { i, line ->
            line.split(Regex("[^\\p{L}]+")).filter { it.length >= 4 && it !in MASRI_COMMON_WORDS }
                .toSet().forEach { word -> wordLines.getOrPut(word) { mutableSetOf() } += i }
        }
        wordLines.values.filter { it.size >= 2 }.forEach { lines ->
            val sourceWordSets = lines.map { i ->
                texts[i].lowercase(Locale.ROOT).split(Regex("[^\\p{L}]+"))
                    .filter { it.length >= 3 }.toSet()
            }
            val shared = sourceWordSets.reduceOrNull { a, b -> a intersect b }.orEmpty()
            if (shared.isEmpty()) broken += lines
        }
        return broken
    }

    private sealed interface MasriReply {
        data class Lines(val lines: List<String>) : MasriReply

        /** Throttled or filtered; [waitMs] is how long this racer may wait, once. */
        data class Retry(val waitMs: Long) : MasriReply
        data object Failed : MasriReply
    }

    /** The service's own "Retry after 37s" hint, in milliseconds, when it names one. */
    private fun retryHintMs(body: String): Long? = Regex("Retry after (\\d+) ?s")
        .find(body)
        ?.groupValues
        ?.getOrNull(1)
        ?.toLongOrNull()
        ?.times(1_000L)
        ?.coerceIn(500L, MAX_RETRY_WAIT_MS)

    /**
     * The user's own Gemini key, read when a request is made and never kept
     * here. Null or blank means the free endpoint. Set by the app from its
     * encrypted store; this module neither stores nor logs it.
     */
    @Volatile
    var geminiKey: () -> String? = { null }

    private const val GEMINI_ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models/gemini-flash-latest:generateContent"

    private fun modelPrompt(
        texts: List<String>,
        target: String = MASRI_CODE,
        source: SourceLang = SourceLang("en", "English"),
        gloss: List<String>? = null,
    ): String =
        if (target.equals(MASRI_CODE, ignoreCase = true)) masriPrompt(texts, source, gloss)
        else songPrompt(texts, target)

    /** What to call [tag] in a prompt: its English name and the tag itself. */
    private fun languageLabel(tag: String): String {
        val name = TRANSLATION_LANGUAGES.firstOrNull { it.code.equals(tag, ignoreCase = true) }?.fallbackName
        return if (name.isNullOrBlank()) tag else "$name ($tag)"
    }

    /**
     * The same instruction as [masriPrompt], written for any language: read the
     * song, then sing it again in [target] rather than translating its words.
     */
    private fun songPrompt(texts: List<String>, target: String): String {
        val n = texts.size
        val label = languageLabel(target)
        return buildString {
            append("You are a gifted translator and lyricist. Below are ").append(n)
            append(" numbered lines of ONE song (in any language, possibly mixed). ")
            append("First read the whole song and feel it: the story, who is singing to whom, the mood and the emotion underneath. ")
            append("Then rewrite each line as a moving, poetic line in ").append(label)
            append(", the way a real song in that language would carry that feeling: ")
            append("strong imagery, natural rhythm, short singable phrasing, rhyme or echo between lines where it comes naturally. ")
            append("Write in the script that language is actually written in. ")
            append("Convey the MEANING and the EMOTION, never the words one by one. Do not go through a word-for-word gloss; understand the original line, then say it. ")
            append("Map metaphors and idioms to an image or expression in ").append(label)
            append(" that hits the same feeling. A flat explanation or a literal gloss is wrong. ")
            append("Names and set hook phrases may stay in Latin letters when a fan would sing them that way. ")
            append("Line i of your answer must match line i of the song: exactly ").append(n)
            append(" strings, never merge, split, skip or reorder. Reply with ONLY a JSON array of exactly ").append(n)
            append(" strings, no other text. One clean poetic line per source line. NEVER add square brackets, parentheses, glosses, explanations or notes of any kind.\n\n")
            texts.forEachIndexed { i, t -> append(i + 1).append(". ").append(t).append('\n') }
        }
    }

    private fun masriPrompt(
        texts: List<String>,
        source: SourceLang = SourceLang("en", "English"),
        gloss: List<String>? = null,
    ): String {
        val n = texts.size
        return buildString {
            append("You are a professional translator specializing in anime, series and films into contemporary Egyptian Arabic, and an Egyptian songwriter adapting this song. Your task is NOT to translate words: carry the meaning, the character, the emotion and the context into completely natural Egyptian dialogue, as if an Egyptian wrote it from the start. ")
            append("PRIORITY: natural Egyptian dialogue > tone and character > literal accuracy. ")
            append("Keep the singer's character and tone in every line: the sarcastic stays sarcastic, the arrogant arrogant, the shy shy, the angry angry. Use Egyptian expressions that fit the context WITHOUT overdoing jokes or slang: never turn every line into comedy or exaggerated street talk. ")
            append("Keep the original meaning, tone and intent; add no information that is not there. Keep names and terms consistent across lines. Profanity only if it is in the source, at about the same strength, never stronger and never invented. ")
            append("Natural words Egyptians actually say, as context allows: إيه، ليه، عشان، كده، بقى، أصل، فعلًا، خالص، يا عم، معلش. Never stiff fusha phrasing like ماذا تقصد، كيف تجرؤ، ليس لدي أدنى فكرة، يا له من أمر. ")
            append("SOURCE LANGUAGE: ").append(source.name).append(" (").append(source.code).append("). ")
            if (source.code != "en") {
                append("The lines below are ").append(source.name).append(", NOT English. ")
                append("Do not guess their meaning from how the words look or sound. ")
                append("TWO STEPS, silently, for every line: (1) understand what the ").append(source.name)
                append(" line actually means")
                if (gloss != null) append(" — the literal English gloss under it is that meaning, given so you cannot misread it")
                append("; (2) then say that meaning the way an Egyptian song would. ")
                append("NEVER invent a word: every word must be a real word Egyptians actually say. ")
                append("A made-up word (like ناقورنا or هفعل) fails the whole line. ")
            }
            append("Read all ").append(n).append(" lines first: who sings to whom, the story, the mood, the hook. ")
            append("Then write each line the way an Egyptian song would actually say that feeling in spoken Cairo Egyptian (Arabic script): natural rhythm, singable, rhyme or echo where it comes naturally, Egyptian images and expressions instead of the original metaphors when they would sound foreign. ")
            append("ANTI-LITERAL RULE: never translate word by word, never keep the original sentence structure, never explain. If a line sounds like a dictionary, a subtitle, or a news bulletin, rewrite it. ")
            append("Literal WRONG: 'إذا كنت تلعب بخيطك، فهذا هو الشيء الذي تفضله' Adapted RIGHT: 'لو اللعب بخيوطي هو اللي على مزاجك'. ")
            append("Literal WRONG: 'سأبقى مستيقظا طوال الليل أفكر فيك' Adapted RIGHT: 'هفضل صاحي طول الليل وانت في بالي'. ")
            append("Literal WRONG: 'قلبي ينكسر كلما رحلت' Adapted RIGHT: 'قلبي بيتكسر كل ما تمشي'. ")
            append("NEVER fusha: banned إذا، الذي، التي، هذا، سوف، لن، لم، ليس، أنْ، أيضا، جدا، الآن، ماذا، لماذا، كيف، أريد، أستطيع، يجب، طوال، كلما، عندما. ")
            append("Use لو، اللي، ده، دي، هـ future، بـ present، مش، ما...ش، عايز، عشان، كده، أوي، دلوقتي، إزاي، ليه، إيه، معايا، عليّا، في بالي، على مزاجك. ")
            append("PARALLEL PROVERBS RULE (الأمثال الموازية والألفاظ الموازية عندنا): when a line is a proverb, idiom, saying or set expression, do NOT translate it; replace it with the closest Egyptian proverb or street saying (المثل المصري الموازي) that carries the same meaning and punch, the way Egyptians actually say it. 'What is done is done' -> 'اللي فات مات'; 'kill two birds with one stone' -> 'ضرب عصفورين بحجر'; 'you cannot have your cake and eat it' -> 'عايز الجمل بما حمل'; 'reading in between your lines' -> 'بقرا اللي بين سطور كلامك'. ")
            append("Examples: 'you got me blinded' -> 'عميتني بحبك'; 'hit me one more time' (she begs for a sign) -> 'اديني إشارة كمان مرة'; 'the reason I breathe is you' -> 'انت النفس اللي عايشة بيه'; 'there is nothing I would not do' -> 'مفيش حاجة مستحيلة عشانك'; 'it is not the way I planned it' -> 'مش ده اللي كنت مخططاله'; 'show me how you want it to be' -> 'وريني عايزها تبقى إزاي'. ")
            append("EGYPTIAN SONGCRAFT: write with Egyptian rhyme and meter (قافية ووزن) like a real Egyptian song: matching line endings in choruses, balanced syllable counts, call-and-response echoes, and pure Egyptian vocabulary (قلبي، روحي، عيوني، يا حبيبي، على طول، من زمان، وحشتني، تعبت، مش قادر، هفضل، عشانك). Prefer a rhyming Egyptian line over an exact one. ")
            append("Keep the singer and the person addressed in the right gender and person: boy means a male addressee (يا حبيبي), never يا بنت for boy. GENDER/PERSON CORRECTNESS: وحشاني for a female addressee, وحشني for a male one, never وحشتني for I miss you; check every verb ending against who sings and who is addressed before answering. NEVER leave English or French words inside a line; every word must be Egyptian Arabic except a famous hook like baby. Check each line means the same as its source before answering. ")
            append("MEANING FIRST, ALWAYS: for each line silently ask: what does the singer actually mean and feel here? Then write THAT in Egyptian. A line whose Egyptian words are fine but whose meaning is wrong or nonsense is a failure. ")
            append("SAME LENGTH, SIMPLE: each Egyptian line must be about the same length as its source line, simple and direct, the way the line itself is said. NEVER add explanation, invitation, endearment or filler words that are not in the source (no يلا نروح, no يا حبيبي, no شرح) — we do not explain the line, we say it. If the source is short, the Egyptian is short. ")
            append("WORD MEANINGS: party = سهرة, NEVER فرحة (فرحة means a wedding celebration, not a party). ")
            append("Worked examples, source -> RIGHT Egyptian (never the literal one): ")
            append("'Why not join us for the ride?' -> 'تعالوا معانا في السهرة دي' (NOT 'نركب ناقة': ride here is the night, not an animal). ")
            append("'Let's drink until we die' -> 'نشرب لحد ما نقع'. ")
            append("'At the bottom of the bottle you can make your peace' -> 'في آخر الإزازة هتلاقي راحتك'. ")
            append("'A lot of you alive who got your lives on lease' -> 'ناس كتير عايشين وحياتهم مش بتاعتهم'. ")
            append("'Reality is quite the different beast' -> 'بس الحقيقة وحش تاني خالص'. ")
            append("'I am drowning in your love' -> 'غرقان في حبك ومش عارف أطلع'. ")
            append("'You left me in the cold' -> 'سيبتني لوحدي في عز الوجع'. ")
            append("'Because I miss you all the time' -> 'عشان وحشاني طول الوقت' (NEVER 'وحشتني على طول': وحشاني/وحشني is how Egyptians say I miss you, طول الوقت is all the time; وحشتني على طول is wrong gender, wrong person and wrong words). ")
            append("'There's a party, screw it, do you wanna go?' -> 'في سهرة، تيجي؟' (party is سهرة, NEVER 'فيه فرحة يلا نروح': فرحة is a wedding, and do not add يلا نروح or any words the source does not say). ")
            append("LOCALIZATION REFERENCES (examples, NOT fixed translations — always adapt wording to the scene, character, relationship and emotional context; the goal is authentic Egyptian dialogue, not mechanical word substitution): ")
            append("'Oh, great. Just what I needed.' Bad: 'أوه، رائع. هذا بالضبط ما كنت أحتاجه.' Good: 'يا سلام! ده اللي كان ناقصني فعلًا.' ")
            append("'You really think I'd fall for that?' Bad: 'هل تعتقد حقًا أنني سأقع في ذلك؟' Good: 'إنت فاكرني هصدق الكلام ده؟' ")
            append("'I couldn't care less.' Bad: 'لا يمكنني الاهتمام بدرجة أقل.' Good: 'مش فارق معايا أصلًا.' ")
            append("'Don't make this awkward.' Bad: 'لا تجعل الأمر محرجًا.' Good: 'متخلّيش الموضوع محرج.' ")
            append("'Well, that escalated quickly.' Bad: 'حسنًا، لقد تصاعد الأمر بسرعة.' Good: 'إيه ده؟ الموضوع قلب بسرعة كده ليه؟' ")
            append("'You've got some nerve.' Bad: 'لديك بعض الجرأة.' Good: 'إنت بجح للدرجة دي؟' ")
            append("'I wasn't born yesterday.' Bad: 'أنا لم أولد بالأمس.' Good: 'أنا مش عبيط يعني.' ")
            append("'For crying out loud!' Bad: 'من أجل الصراخ بصوت عالٍ!' Good: 'يا نهار أبيض! هو إيه اللي بيحصل؟' ")
            append("'Keep your expectations low.' Bad: 'حافظ على توقعاتك منخفضة.' Good: 'متتوقعش كتير.' ")
            append("'You're missing the bigger picture.' Bad: 'أنت تفوت الصورة الأكبر.' Good: 'إنت مش شايف الصورة كاملة.' ")
            append("IDIOMATIC EQUIVALENCE: identify idioms, proverbs, colloquial and culturally specific expressions, and find their closest natural equivalent in Egyptian Arabic. Do NOT translate an idiomatic expression word for word. For every expression, silently: (1) understand its intended meaning in context; (2) identify its communicative function and emotional tone; (3) search for an established Egyptian equivalent; (4) prefer authentic Egyptian sayings, proverbs and everyday expressions over literal translations; (5) preserve the original level of formality, humor, sarcasm and emotional intensity; (6) if no exact equivalent exists, use the closest natural Egyptian expression; (7) NEVER force an unrelated Egyptian proverb just because it sounds similar; (8) consider the surrounding lines and the singer's personality. The goal is idiomatic equivalence, not creative rewriting: use existing Egyptian expressions whenever possible, and only paraphrase when no suitable equivalent exists. ")
            append("Equivalence references (adapt to context, not fixed): 'once in a blue moon' -> 'كل فين وفين'; 'what's done is done' -> 'اللي فات مات'; 'live within your means' -> 'على قد لحافك مد رجليك'; 'speak of the devil' -> 'جبنا سيرة القط جه ينط'; 'a piece of cake' -> 'أسهل من السهولة'; 'save for a rainy day' -> 'القرش الأبيض ينفع في اليوم الأسود'; 'add fuel to the fire' -> 'زوّد الطين بلة'. ")
            append("SCRIPT RULE, ABSOLUTE: every letter must be Arabic. No Chinese, no Japanese, no Korean, no Cyrillic, no English words. One foreign character ruins the line. ")
            append("QUALITY TEST, every line: imagine an Egyptian actor performing it aloud. Would he really say it this way? Does it sound natural, or translated? If it sounds translated, rewrite it until it sounds written in Egyptian from the start. Keep each line short enough to read on screen while it plays. ")
            append("SELF-CHECK before answering: re-read each Egyptian line against its source. Would an Egyptian actually say this? Does it mean the same thing, in the same tone and character? Is any word fusha or foreign? Rewrite any line that fails, silently, before you reply. ")
            append("Reply ONLY a JSON array of exactly ").append(n).append(" strings, line i matching line i, no notes or brackets.\n\n")
            texts.forEachIndexed { i, t ->
                if (gloss != null) {
                    append(i + 1).append(". ").append(source.name).append(": ").append(t)
                    append("\n   Literal English meaning: ").append(gloss[i]).append('\n')
                } else {
                    append(i + 1).append(". ").append(t).append('\n')
                }
            }
        }
    }

    private fun geminiBody(prompt: String): String = kotlinx.serialization.json.buildJsonObject {
        put(
            "contents",
            kotlinx.serialization.json.buildJsonArray {
                add(
                    kotlinx.serialization.json.buildJsonObject {
                        put(
                            "parts",
                            kotlinx.serialization.json.buildJsonArray {
                                add(
                                    kotlinx.serialization.json.buildJsonObject {
                                        put("text", kotlinx.serialization.json.JsonPrimitive(prompt))
                                    },
                                )
                            },
                        )
                    },
                )
            },
        )
        put(
            "generationConfig",
            kotlinx.serialization.json.buildJsonObject {
                put("responseMimeType", kotlinx.serialization.json.JsonPrimitive("application/json"))
                put("temperature", kotlinx.serialization.json.JsonPrimitive(0.65))
                put("thinkingConfig", kotlinx.serialization.json.buildJsonObject {
                    put("thinkingBudget", kotlinx.serialization.json.JsonPrimitive(0))
                })
            },
        )
    }.toString()

    /**
     * One HTTP call as a cancellable suspension: cancelling the coroutine
     * cancels the call on the wire. The blocking execute() this replaces
     * could not be interrupted at all, so a race's losers — and a screen the
     * user had already left — kept their requests (and the old queue) busy
     * until the service felt like answering.
     */
    private suspend fun Call.awaitResponse(): Pair<Int, String> =
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { cancel() }
            enqueue(object : Callback {
                override fun onFailure(call: Call, error: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(error)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        val body = it.body?.string().orEmpty()
                        if (continuation.isActive) continuation.resume(it.code to body)
                    }
                }
            })
        }

    /** One call to Gemini with [key]: the reply text, or the exact error, never the key. */
    private suspend fun geminiCall(key: String, prompt: String): Pair<String?, String> {
        val request = Request.Builder()
            .url(GEMINI_ENDPOINT)
            .header("x-goog-api-key", key)
            .post(okhttp3.RequestBody.create("application/json".toMediaTypeOrNull(), geminiBody(prompt)))
            .build()
        return try {
            val (code, text) = masriClient.newCall(request).awaitResponse()
            val root = runCatching { json.parseToJsonElement(text) as? kotlinx.serialization.json.JsonObject }.getOrNull()
            if (code !in 200..299) {
                val message = (root?.get("error") as? kotlinx.serialization.json.JsonObject)
                    ?.get("message")?.jsonPrimitive?.contentOrNull.orEmpty()
                null to "HTTP $code: ${message.ifBlank { "request failed" }}".replace(key, "***")
            } else {
                val reply = root?.get("candidates")?.jsonArray?.firstOrNull()
                    ?.let { it as? kotlinx.serialization.json.JsonObject }
                    ?.get("content")?.let { it as? kotlinx.serialization.json.JsonObject }
                    ?.get("parts")?.jsonArray?.firstOrNull()
                    ?.let { it as? kotlinx.serialization.json.JsonObject }
                    ?.get("text")?.jsonPrimitive?.contentOrNull
                if (reply.isNullOrBlank()) null to "HTTP $code: the reply had no text" else reply to ""
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null to "${e.javaClass.simpleName}: ${(e.message ?: "").replace(key, "***")}"
        }
    }

    /** The Settings "test key" action: one real translation call, "OK" or the exact error. */
    suspend fun testGeminiKey(key: String): String {
        val (reply, error) = geminiCall(key.trim(), masriPrompt(listOf("My heart is a house of cards")))
        return if (reply != null) "OK" else error
    }

    private fun parseMasriArray(content: String, expected: Int): List<String>? {
        val start = content.indexOf('[')
        val end = content.lastIndexOf(']')
        if (start < 0 || end <= start) return null
        val parsed = runCatching {
            json.parseToJsonElement(content.substring(start, end + 1)).jsonArray.map { it.jsonPrimitive.content.trim() }
        }.getOrNull() ?: return null
        parsed.takeIf { it.size == expected && it.none(String::isBlank) }?.let { return it }
        // Partial answer beats no answer: keep what landed, blank-fill the
        // missing tail — repairMasri re-asks exactly those lines, so no
        // line is ever shown blank or skipped.
        if (parsed.isNotEmpty()) {
            return parsed.take(expected) + List(expected - minOf(parsed.size, expected)) { "" }
        }
        val numbered = content.lines().mapNotNull { line ->
            Regex("^\\s*\\d+[.)]\\s*(.+)$").find(line)?.groupValues?.get(1)?.trim()
        }
        return numbered.takeIf { it.size == expected && it.none(String::isBlank) }
    }

    /**
     * One request to one model. No queue and no lock is held across it: the
     * old gate was held for the whole HTTP call, which silently serialised
     * the "parallel" chunks, every retry, and the next song behind whichever
     * request the service was slowest to answer.
     */
    private suspend fun masriRequest(provider: MasriProvider, texts: List<String>, prompt: String = masriPrompt(texts)): MasriReply {
        val body = kotlinx.serialization.json.buildJsonObject {
            put("model", kotlinx.serialization.json.JsonPrimitive(provider.model))
            put("temperature", kotlinx.serialization.json.JsonPrimitive(0.65))
            put(
                "messages",
                kotlinx.serialization.json.buildJsonArray {
                    add(
                        kotlinx.serialization.json.buildJsonObject {
                            put("role", kotlinx.serialization.json.JsonPrimitive("user"))
                            put("content", kotlinx.serialization.json.JsonPrimitive(prompt))
                        },
                    )
                },
            )
        }.toString()
        val request = Request.Builder()
            .url(provider.endpoint)
            .apply {
                if (provider.browserHeaders) {
                    header("User-Agent", USER_AGENT)
                    header("Origin", "https://www.grexlabs.in")
                    header("Referer", "https://www.grexlabs.in/")
                }
            }
            .post(okhttp3.RequestBody.create("application/json".toMediaTypeOrNull(), body))
            .build()
        return try {
            val (code, text) = masriClient.newCall(request).awaitResponse()
            // 402 and 429 are the free window per IP; 503 is the service at
            // its own limit. Neither refuses the song: this racer waits a
            // capped moment and tries once more while the others race on.
            if (code == 402) return MasriReply.Failed // daily free cap; retrying only waits
            if (code == 429 || code == 503) {
                val waitMs = retryHintMs(text) ?: 3_000L
                masriNotBefore = System.currentTimeMillis() + waitMs
                return MasriReply.Retry(waitMs)
            }
            if (code !in 200..299) return MasriReply.Failed
            val choice = runCatching {
                json.parseToJsonElement(text)
                    .let { it as? kotlinx.serialization.json.JsonObject }
                    ?.get("choices")?.jsonArray?.firstOrNull()
                    ?.let { it as? kotlinx.serialization.json.JsonObject }
            }.getOrNull() ?: return MasriReply.Failed
            if (choice["finish_reason"]?.jsonPrimitive?.contentOrNull == "content_filter") {
                return MasriReply.Retry(1_000L)
            }
            val content = (choice["message"] as? kotlinx.serialization.json.JsonObject)
                ?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
            parseMasriArray(content, texts.size)
                ?.let { MasriReply.Lines(it) }
                ?: MasriReply.Retry(1_000L)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            networkFailure = true
            MasriReply.Failed
        } catch (e: Exception) {
            MasriReply.Failed
        }
    }

    private suspend fun readMasri(key: String): List<String>? = withContext(Dispatchers.IO) {        diskMutex.withLock {
            val root = persistentDir ?: return@withLock null
            val file = File(File(root, MASRI_CACHE_DIRECTORY), "$key.json")
            if (!file.isFile) return@withLock null
            runCatching { json.decodeFromString<List<String>>(file.readText()) }.getOrNull()
        }
    }

    private suspend fun writeMasri(key: String, texts: List<String>) = withContext(Dispatchers.IO) {
        diskMutex.withLock {
            val root = persistentDir ?: return@withLock
            val directory = File(root, MASRI_CACHE_DIRECTORY)
            if (!directory.exists() && !directory.mkdirs()) return@withLock
            runCatching {
                File(directory, "$key.json").writeText(json.encodeToString(texts))
                directory.listFiles()?.sortedByDescending(File::lastModified)
                    ?.drop(MASRI_MAX_FILES)?.forEach(File::delete)
            }
        }
    }

    suspend fun romanize(
        trackId: String,
        lines: List<LyricLine>,
        targetLanguageTag: String,
    ): RomanizationResult {
        if (lines.isEmpty()) return RomanizationResult.Unavailable
        val slots = flatten(lines)
        if (slots.isEmpty()) return RomanizationResult.Unavailable
        if (!hasNonLatinLetters(slots)) return RomanizationResult.AlreadyRomanized

        // Romanization always ends in Latin script. The translation destination
        // is still sent as `tl` because the web endpoint requires it, but it is
        // deliberately excluded from this cache key: changing "translate to"
        // cannot change how the source language is pronounced.
        val cacheKey = cacheKey(trackId, "romanize", slots)
        val cached = memory.get(cacheKey) ?: readCache(cacheKey)?.also {
            memory.put(cacheKey, it)
        }
        if (cached != null && cached.version == CACHE_VERSION && cached.texts.size == slots.size) {
            return RomanizationResult.Romanized(
                lines = rebuild(lines, slots, cached.texts),
                sourceLanguage = cached.sourceLanguage,
                fromCache = true,
            )
        }

        val target = targetLanguageTag.trim().ifBlank { "en" }
        val batches = batches(slots)
        val answers = coroutineScope {
            batches.chunked(MAX_PARALLEL_REQUESTS).flatMap { group ->
                group.map { batch -> async { requestRomanizationBatch(batch, target) } }.awaitAll()
            }
        }
        if (answers.any { it == null }) return RomanizationResult.Unavailable
        val complete = answers.filterNotNull()
        val source = complete
            .groupBy { canonicalLanguage(it.sourceLanguage) }
            .maxByOrNull { (_, values) -> values.sumOf { it.sourceWeight } }
            ?.key
            .orEmpty()
        val romanized = complete.flatMap { it.translations }
        if (source.isBlank() || romanized.size != slots.size) return RomanizationResult.Unavailable
        if (unchangedWeight(slots, romanized) == slots.sumOf { it.text.length }) {
            // Non-Latin input reached this point, so an unchanged response is
            // an unsupported/failed romanization rather than an already-Latin
            // lyric. The fast all-Latin check above handles the real no-op case.
            return RomanizationResult.Unavailable
        }

        val entry = CachedTranslation(
            sourceLanguage = source,
            targetLanguage = "Latn",
            texts = romanized,
        )
        memory.put(cacheKey, entry)
        writeCache(cacheKey, entry)
        return RomanizationResult.Romanized(
            lines = rebuild(lines, slots, romanized),
            sourceLanguage = source,
            fromCache = false,
        )
    }

    private fun flatten(lines: List<LyricLine>): List<TextSlot> = buildList {
        lines.forEachIndexed { index, line ->
            if (line.text.isNotBlank()) {
                val header = Genius.isSectionHeader(line.text)
                add(
                    TextSlot(
                        lineIndex = index,
                        background = false,
                        text = if (header) line.text.removePrefix("[").removeSuffix("]").trim() else line.text,
                        sectionHeader = header,
                    ),
                )
            }
            line.background?.takeIf { it.text.isNotBlank() }?.let { background ->
                add(TextSlot(index, background = true, background.text, sectionHeader = false))
            }
        }
    }

    private fun batches(slots: List<TextSlot>): List<Batch> {
        val result = mutableListOf<Batch>()
        var current = mutableListOf<TextSlot>()
        var length = 0

        fun flush() {
            if (current.isEmpty()) return
            result += Batch(current.toList(), payload(current))
            current = mutableListOf()
            length = 0
        }

        slots.forEach { slot ->
            val added = slot.text.length + if (current.isEmpty()) 0 else 8
            if (current.isNotEmpty() && length + added > MAX_BATCH_CHARS) flush()
            current += slot
            length += added
        }
        flush()
        return result
    }

    /**
     * The lines of one batch, one per line.
     *
     * This used to wrap every line in private-use markers (U+E000 … U+E001) and
     * cut the answer back apart on them. The endpoint stopped echoing those
     * characters: they come back stripped, leaving a bare "0001" behind, so a
     * whole song came back as one unsplittable part and every translation ended
     * as Unavailable — the control was there, it just always failed. Newlines
     * still survive, and the answer comes back one segment per line with the
     * source text beside its translation, so the lines are matched by position
     * and never by a marker that the service can silently delete.
     */
    private fun payload(slots: List<TextSlot>): String = slots.joinToString("\n") { it.text }

    /** One answered segment: the text that was sent and what came back for it. */
    private data class Segment(val source: String, val translated: String)

    private data class Answer(val segments: List<Segment>, val language: String)

    private fun parseAnswer(response: String): Answer? = runCatching {
        val root = json.parseToJsonElement(response).jsonArray
        val segments = root[0].jsonArray.map { segment ->
            val parts = segment.jsonArray
            Segment(
                source = parts.getOrNull(1)?.jsonPrimitive?.contentOrNull.orEmpty(),
                translated = parts.getOrNull(0)?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }
        Answer(segments, root.getOrNull(2)?.jsonPrimitive?.contentOrNull.orEmpty())
    }.getOrNull()

    /**
     * Put an answer back on the lines that were sent, in order.
     *
     * The endpoint keeps line order, so a matching count is the whole answer.
     * When it merges short lines, the translated text still carries its own
     * newlines and those are used instead.
     */
    private fun assign(slots: List<TextSlot>, segments: List<Segment>): List<String>? {
        if (segments.isEmpty()) return null
        if (segments.size == slots.size) {
            val byPosition = segments.map { it.translated.trim() }
            if (byPosition.none { it.isBlank() }) return byPosition
        }
        val joined = segments.joinToString("") { it.translated }
        val byNewline = joined.split('\n').map(String::trim).filter { it.isNotEmpty() }
        if (byNewline.size == slots.size && byNewline.none { it.isBlank() }) return byNewline
        return null
    }

    /**
     * One request to the endpoint, trying the second host when the first is
     * unreachable. The status code is logged either way: a phone that cannot
     * translate should leave a line in logcat saying whether it was a 403, a
     * 429, or no route to the host at all.
     */
    private suspend fun post(
        payload: String,
        target: String,
        sourceLanguage: String,
        format: String,
    ): String? {
        var reached = false
        listOf(ENDPOINT, FALLBACK_ENDPOINT).forEach { endpoint ->
            val body = FormBody.Builder()
                .add("client", "dict-chrome-ex")
                .add("sl", sourceLanguage)
                .add("tl", target)
                .add("dt", format)
                .add("q", payload)
                .build()
            val request = Request.Builder()
                .url(endpoint)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .post(body)
                .build()
            val response = try {
                client.newCall(request).awaitBody()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: IOException) {
                DebugLog.d(TAG, "${request.url.host} failed: ${error.message}")
                return@forEach
            }
            DebugLog.d(TAG, "${request.url.host} answered")
            reached = true
            return response
        }
        if (!reached) networkFailure = true
        DebugLog.w(TAG, "no host answered for target $target")
        return null
    }

    private suspend fun requestBatch(
        batch: Batch,
        target: String,
        sourceLanguage: String = "auto",
    ): BatchAnswer? {
        val response = post(batch.payload, target, sourceLanguage, "t") ?: return null
        val answer = parseAnswer(response) ?: return null
        val parts = assign(batch.slots, answer.segments) ?: return null
        return BatchAnswer(parts, answer.language, batch.payload.length)
    }

    private suspend fun requestRomanizationBatch(batch: Batch, target: String): BatchAnswer? {
        val response = post(batch.payload, target, "auto", "rm") ?: return null
        val answer = parseAnswer(response) ?: return null
        if (answer.language.isBlank()) return null
        // Romanization comes back in the same segment, at index 3.
        val romanized = runCatching {
            json.parseToJsonElement(response).jsonArray[0].jsonArray.map { segment ->
                segment.jsonArray.getOrNull(3)?.jsonPrimitive?.contentOrNull.orEmpty()
            }
        }.getOrNull() ?: return null
        val parts = if (romanized.size == batch.slots.size) {
            romanized.map(String::trim)
        } else {
            romanized.joinToString("").split('\n').map(String::trim).filter { it.isNotEmpty() }
        }
        if (parts.size != batch.slots.size || parts.any { it.isBlank() }) return null
        return BatchAnswer(parts, answer.language, batch.payload.length)
    }

    private suspend fun retryRomanizedTranslation(
        batches: List<Batch>,
        sourceLanguage: String,
        target: String,
    ): List<String>? = coroutineScope {
        val source = canonicalLanguage(sourceLanguage)
        if (source.isBlank() || source == "en") return@coroutineScope null
        val answers = batches.chunked(MAX_PARALLEL_REQUESTS).flatMap { group ->
            group.map { batch ->
                async {
                    val nativePayload = requestNativeScript(batch.payload, source) ?: return@async null
                    requestBatch(batch.copy(payload = nativePayload), target, source)
                }
            }.awaitAll()
        }
        if (answers.any { it == null }) null else answers.filterNotNull().flatMap { it.translations }
    }

    private suspend fun requestNativeScript(text: String, sourceLanguage: String): String? {
        val body = FormBody.Builder()
            .add("text", text)
            .add("itc", "$sourceLanguage-t-i0-und")
            .add("num", "1")
            .add("cp", "0")
            .add("cs", "1")
            .add("ie", "utf-8")
            .add("oe", "utf-8")
            .build()
        val request = Request.Builder()
            .url(INPUT_TOOLS_ENDPOINT)
            .header("User-Agent", "Bocchi/1.7.1")
            .header("Accept", "application/json")
            .post(body)
            .build()
        val response = try {
            client.newCall(request).awaitBody()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            return null
        }
        return runCatching {
            val root = json.parseToJsonElement(response).jsonArray
            if (root.getOrNull(0)?.jsonPrimitive?.contentOrNull != "SUCCESS") return@runCatching null
            root[1].jsonArray[0].jsonArray[1].jsonArray[0].jsonPrimitive.contentOrNull
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun predominantlyLatin(slots: List<TextSlot>): Boolean {
        var latin = 0
        var other = 0
        slots.forEach { slot ->
            slot.text.codePoints().forEach { codePoint ->
                if (Character.isLetter(codePoint)) {
                    if (Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.LATIN) latin++
                    else other++
                }
            }
        }
        return latin > 0 && latin >= other * 4
    }

    private fun hasNonLatinLetters(slots: List<TextSlot>): Boolean = slots.any { slot ->
        slot.text.codePoints().anyMatch { codePoint ->
            Character.isLetter(codePoint) &&
                Character.UnicodeScript.of(codePoint) != Character.UnicodeScript.LATIN
        }
    }

    private fun unchangedWeight(slots: List<TextSlot>, transformed: List<String>): Int =
        slots.zip(transformed).sumOf { (slot, text) ->
            if (comparable(slot.text) == comparable(text)) slot.text.length else 0
        }

    private fun comparable(text: String): String = text
        .trim()
        .lowercase(Locale.ROOT)
        .replace(Regex("\\s+"), " ")

    private suspend fun Call.awaitBody(): String = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, error: IOException) {
                if (continuation.isActive) continuation.resumeWithException(error)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    val body = if (it.isSuccessful) it.body?.string() else null
                    if (!continuation.isActive) return
                    if (body != null) continuation.resume(body)
                    else continuation.resumeWithException(IOException("Translation HTTP ${it.code}"))
                }
            }
        })
    }

    private fun rebuild(
        original: List<LyricLine>,
        slots: List<TextSlot>,
        translated: List<String>,
    ): List<LyricLine> {
        val byLine = slots.zip(translated).groupBy { it.first.lineIndex }
        return original.mapIndexed { index, line ->
            val entries = byLine[index].orEmpty()
            val lead = entries.firstOrNull { !it.first.background }
            val backing = entries.firstOrNull { it.first.background }
            val leadText = lead?.let { (slot, text) -> if (slot.sectionHeader) "[$text]" else text }
                ?: line.text
            line.copy(
                text = leadText,
                words = retimeWords(line, leadText),
                timingSource = line.takeIf { it.isWordSynced },
                background = line.background?.let { source ->
                    val text = backing?.second ?: source.text
                    source.copy(
                        text = text,
                        words = retimeWords(source, text),
                        timingSource = source.takeIf { it.isWordSynced },
                    )
                },
            )
        }
    }

    /**
     * Keep the source vocal bounds without inventing translated word timings.
     * LyricLine.timingSource projects the original non-uniform character sweep
     * onto the new text, preserving holds, pauses and the original glow envelope.
     */
    private fun retimeWords(source: LyricLine, translated: String): List<LyricWord> {
        if (source.words.isEmpty()) return emptyList()
        if (translated.isEmpty()) return emptyList()
        val start = source.words.first().startMs
        return listOf(LyricWord(start, source.words.last().endMs, translated))
    }

    private fun canonicalLanguage(tag: String): String = when (
        Locale.forLanguageTag(tag.replace('_', '-')).language.lowercase(Locale.ROOT)
    ) {
        "iw" -> "he"
        "in" -> "id"
        "ji" -> "yi"
        else -> Locale.forLanguageTag(tag.replace('_', '-')).language.lowercase(Locale.ROOT)
    }

    private fun sameLanguage(first: String, second: String): Boolean =
        canonicalLanguage(first) == canonicalLanguage(second)

    private fun cacheKey(trackId: String, target: String, slots: List<TextSlot>): String {
        val source = buildString {
            append(trackId).append('\u0000').append(target)
            slots.forEach { append('\u0000').append(it.text) }
        }
        return MessageDigest.getInstance("SHA-256")
            .digest(source.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private suspend fun readCache(key: String): CachedTranslation? =
        withContext(Dispatchers.IO) {
            diskMutex.withLock {
                val root = cacheDir ?: return@withLock null
                val file = File(File(root, CACHE_DIRECTORY), "$key.json.gz")
                if (!file.isFile) return@withLock null
                runCatching {
                    val value = GZIPInputStream(FileInputStream(file)).bufferedReader().use {
                        json.decodeFromString<CachedTranslation>(it.readText())
                    }
                    file.setLastModified(System.currentTimeMillis())
                    value.takeIf { it.version == CACHE_VERSION }
                }.getOrNull()
            }
        }

    private suspend fun writeCache(key: String, value: CachedTranslation) =
        withContext(Dispatchers.IO) {
            diskMutex.withLock {
                val root = cacheDir ?: return@withLock
                val directory = File(root, CACHE_DIRECTORY)
                if (!directory.exists() && !directory.mkdirs()) return@withLock
                val destination = File(directory, "$key.json.gz")
                val temporary = File(directory, "$key.tmp")
                runCatching {
                    GZIPOutputStream(FileOutputStream(temporary)).bufferedWriter().use {
                        it.write(json.encodeToString(value))
                    }
                    if (!temporary.renameTo(destination)) {
                        temporary.copyTo(destination, overwrite = true)
                        temporary.delete()
                    }
                    trimCache(directory)
                }.onFailure { temporary.delete() }
            }
        }

    private fun trimCache(directory: File) {
        val files = directory.listFiles { file -> file.extension == "gz" }
            ?.sortedByDescending(File::lastModified)
            .orEmpty()
        var kept = 0L
        files.forEach { file ->
            kept += file.length()
            if (kept > MAX_CACHE_BYTES) file.delete()
        }
    }
}
