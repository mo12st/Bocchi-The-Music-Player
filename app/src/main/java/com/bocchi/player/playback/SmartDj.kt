package com.bocchi.player.playback

import com.bocchi.player.data.Http
import com.bocchi.player.data.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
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

/**
 * Smart DJ auto mode: Automix does the mixing (it already analyses both
 * songs and crossfades them), and Smart DJ dresses each transition —
 * a DJ sound at the mix point and deck-B effects — so the listener does
 * nothing. The plan comes from the same free model chain the Egyptian
 * lyrics use; if every model fails or answers nonsense, local rules
 * rotate the pads instead. A plan is only ever a pad name and three
 * 0..1 amounts, validated and clamped before anything plays.
 */
object SmartDj {

    data class Plan(
        val pad: String = "Scratch",
        val echo: Float = 0.25f,
        val filter: Float = 0f,
        val reverb: Float = 0.2f,
        val fromAi: Boolean = false,
    )

    private val _plan = MutableStateFlow(Plan())
    val plan: StateFlow<Plan> = _plan.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watchJob: Job? = null
    private var transitions = 0

    /** Start/stop watching Automix transitions. Safe to call repeatedly. */
    fun setEnabled(enabled: Boolean) {
        if (!enabled) {
            watchJob?.cancel()
            watchJob = null
            return
        }
        if (watchJob?.isActive == true) return
        refreshPlan()
        watchJob = scope.launch {
            var wasMixing = false
            AppSettings.smartMixInProgress.collect { mixing ->
                if (mixing && !wasMixing) onTransition()
                wasMixing = mixing
            }
        }
    }

    private fun onTransition() {
        transitions++
        val plan = _plan.value
        DjPads.play(plan.pad)
        DjRemix.setEcho(plan.echo)
        DjRemix.setFilter(plan.filter)
        DjRemix.setReverb(plan.reverb)
        // Plan the next transition while this one plays.
        refreshPlan()
    }

    /** Local rules: rotate pads, gentle effects. The AI only improves on this. */
    private fun localPlan(): Plan {
        val pads = listOf("Scratch", "Air horn", "Riser", "Drop", "Clap", "Siren")
        return Plan(
            pad = pads[transitions % pads.size],
            echo = 0.2f + (transitions % 3) * 0.1f,
            filter = if (transitions % 4 == 3) 0.35f else 0f,
            reverb = 0.2f,
            fromAi = false,
        )
    }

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
            {"pad":"Scratch","echo":0.25,"filter":0.0,"reverb":0.2}
            pad must be one of: ${DjPads.PADS.joinToString(", ")}.
            echo, filter and reverb are numbers from 0 to 1. Keep them tasteful:
            mostly under 0.5. Vary the pad; transition number $transitions.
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
            val pad = json.optString("pad")
            if (pad !in DjPads.PADS) return null
            fun amount(name: String): Float =
                json.optDouble(name, 0.0).toFloat().coerceIn(0f, 0.6f)
            return Plan(
                pad = pad,
                echo = amount("echo"),
                filter = amount("filter"),
                reverb = amount("reverb"),
                fromAi = true,
            )
        }
    }
}
