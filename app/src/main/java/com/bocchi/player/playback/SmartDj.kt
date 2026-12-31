package com.bocchi.player.playback

import com.bocchi.player.data.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import kotlin.math.sin

/**
 * Smart DJ auto mode: a DJ you can watch working, not a plan on paper.
 * When deck B is loaded it performs on a loop — scratching the disc
 * (audible, with the disc rocking under its hand), sweeping the
 * crossfader across and back, backspinning into the next phrase,
 * riding echo/filter — and it dresses every Automix transition the
 * same way. The deck UI collects [gesture] and animates the discs and
 * crossfader in sync with what the audio is doing.
 *
 * The next move comes from the same free model chain the Egyptian
 * lyrics use; if every model fails or answers nonsense, local rules
 * rotate the moves instead. A plan is only ever a move name and three
 * 0..1 amounts, validated and clamped before anything plays.
 */
object SmartDj {

    enum class GestureKind { SCRATCH, BACKSPIN, SPIN }

    /** One visible hand movement; [deck] 0 = A, 1 = B. */
    data class Gesture(val id: Long = 0, val deck: Int = 1, val kind: GestureKind = GestureKind.SCRATCH)

    data class Plan(
        val move: String = "Scratch",
        val echo: Float = 0.25f,
        val filter: Float = 0f,
        val reverb: Float = 0.2f,
        val fromAi: Boolean = false,
    )

    val MOVES = listOf("Scratch", "Backspin", "Crossfade", "Echo drop", "Filter sweep")

    private val _plan = MutableStateFlow(Plan())
    val plan: StateFlow<Plan> = _plan.asStateFlow()

    private val _gesture = MutableStateFlow(Gesture())
    val gesture: StateFlow<Gesture> = _gesture.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watchJob: Job? = null
    private var performJob: Job? = null
    private var transitions = 0
    private var gestureSeq = 0L
    private var routineStep = 0

    /** Start/stop performing. Safe to call repeatedly. */
    fun setEnabled(enabled: Boolean) {
        if (!enabled) {
            watchJob?.cancel(); watchJob = null
            performJob?.cancel(); performJob = null
            DjScratchSound.stop()
            return
        }
        if (watchJob?.isActive == true) return
        refreshPlan()
        watchJob = scope.launch {
            var wasMixing = false
            com.bocchi.player.data.settings.AppSettings.smartMixInProgress.collect { mixing ->
                if (mixing && !wasMixing) onTransition()
                wasMixing = mixing
            }
        }
        performJob = scope.launch {
            // The show: while two songs are on the decks, work them.
            // With no deck B there is nothing to perform on, so it
            // waits quietly for the Automix transitions instead.
            while (true) {
                delay(9_000)
                if (DjRemix.state.value.song != null) performRoutine()
            }
        }
    }

    private fun emit(deck: Int, kind: GestureKind) {
        _gesture.value = Gesture(id = ++gestureSeq, deck = deck, kind = kind)
    }

    /** Audible scratch burst: velocity oscillates like a hand rocking. */
    private suspend fun scratchBurst(deck: Int, millis: Long = 900) {
        emit(deck, GestureKind.SCRATCH)
        DjScratchSound.start()
        val steps = (millis / 45).toInt().coerceAtLeast(1)
        for (i in 0 until steps) {
            val t = i.toDouble() / steps
            DjScratchSound.update((sin(t * Math.PI * 6) * 1100).toFloat())
            delay(45)
        }
        DjScratchSound.stop()
    }

    /** Crossfader thrown toward B and pulled back to centre, visibly. */
    private suspend fun crossfaderSweep() {
        val from = DjRemix.state.value.crossfade
        val steps = 24
        for (i in 1..steps) {
            val t = i.toFloat() / steps
            // Out fast, hold a beat, back — a DJ cut, not a fade.
            val pos = when {
                t < 0.35f -> from + (0.75f - from) * (t / 0.35f)
                t < 0.6f -> 0.75f
                else -> 0.75f + (from - 0.75f) * ((t - 0.6f) / 0.4f)
            }
            DjRemix.setCrossfade(pos)
            delay(45)
        }
        DjRemix.setCrossfade(from)
    }

    private suspend fun performRoutine() {
        val plan = _plan.value
        when (MOVES[routineStep++ % MOVES.size]) {
            "Scratch" -> {
                scratchBurst(deck = 1)
                DjRemix.nudge(-450)
                delay(120)
                DjRemix.nudge(450)
            }
            "Backspin" -> {
                emit(1, GestureKind.BACKSPIN)
                DjScratchSound.start()
                DjScratchSound.update(-1400f)
                DjRemix.nudge(-1_800) // one full turn back, 33⅓ rpm
                delay(650)
                DjScratchSound.stop()
            }
            "Crossfade" -> crossfaderSweep()
            "Echo drop" -> {
                emit(1, GestureKind.SPIN)
                DjRemix.setEcho(0.55f)
                delay(1_600)
                DjRemix.setEcho(plan.echo)
            }
            else -> { // Filter sweep
                emit(1, GestureKind.SPIN)
                for (i in 0..10) { DjRemix.setFilter(i / 10f * 0.7f); delay(70) }
                for (i in 10 downTo 0) { DjRemix.setFilter(i / 10f * 0.7f); delay(70) }
                DjRemix.setFilter(plan.filter)
            }
        }
        refreshPlan()
    }

    private fun onTransition() {
        transitions++
        val plan = _plan.value
        scope.launch {
            // Hands on both decks at the mix point: backspin the
            // outgoing feel, scratch the incoming, throw the fader.
            emit(0, GestureKind.BACKSPIN)
            scratchBurst(deck = 1, millis = 1_100)
            DjRemix.setEcho(plan.echo)
            DjRemix.setFilter(plan.filter)
            DjRemix.setReverb(plan.reverb)
            if (DjRemix.state.value.song != null) crossfaderSweep()
        }
        // Plan the next transition while this one plays.
        refreshPlan()
    }

    /** Local rules: rotate moves, gentle effects. The AI only improves on this. */
    private fun localPlan(): Plan = Plan(
        move = MOVES[transitions % MOVES.size],
        echo = 0.2f + (transitions % 3) * 0.1f,
        filter = if (transitions % 4 == 3) 0.35f else 0f,
        reverb = 0.2f,
        fromAi = false,
    )

    private fun refreshPlan() {
        _plan.value = localPlan()
        scope.launch {
            val ai = withTimeoutOrNull(12_000) { askFreeModels() }
            if (ai != null) _plan.value = ai
        }
    }

    private suspend fun askFreeModels(): Plan? = withContext(Dispatchers.IO) {
        val prompt = """
            You are a DJ planning the next song transition in a music app.
            Reply with ONLY a JSON object, no other text:
            {"move":"Scratch","echo":0.25,"filter":0.0,"reverb":0.2}
            move must be one of: ${MOVES.joinToString(", ")}.
            echo, filter and reverb are numbers from 0 to 1. Keep them tasteful:
            mostly under 0.5. Vary the move; transition number $transitions.
        """.trimIndent()
        // Same free, no-key chain as the lyrics translator.
        val providers = listOf(
            "https://api.free.ai/v1/chat/completions" to "auto",
            "https://www.grexlabs.in/api/v1/chat/completions" to "auto:free",
            "https://text.pollinations.ai/openai" to "openai-fast",
        )
        for ((url, model) in providers) {
            val plan = runCatching { ask(url, model, prompt) }.getOrNull()
            if (plan != null) return@withContext plan
        }
        null
    }

    private fun ask(url: String, model: String, prompt: String): Plan? {
        val body = JSONObject()
            .put("model", model)
            .put(
                "messages",
                org.json.JSONArray().put(
                    JSONObject().put("role", "user").put("content", prompt),
                ),
            )
            .toString()
        val request = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .apply {
                if (url.contains("grexlabs")) {
                    header("Origin", "https://www.grexlabs.in")
                    header("Referer", "https://www.grexlabs.in/")
                }
            }
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        Http.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val text = response.body?.string() ?: return null
            val content = JSONObject(text)
                .optJSONArray("choices")?.optJSONObject(0)
                ?.optJSONObject("message")?.optString("content")
                ?: return null
            val jsonText = content.substringAfter('{').substringBeforeLast('}')
            val json = JSONObject("{$jsonText}")
            val move = json.optString("move")
            if (move !in MOVES) return null
            fun amount(name: String): Float =
                json.optDouble(name, 0.0).toFloat().coerceIn(0f, 0.6f)
            return Plan(
                move = move,
                echo = amount("echo"),
                filter = amount("filter"),
                reverb = amount("reverb"),
                fromAi = true,
            )
        }
    }
}
