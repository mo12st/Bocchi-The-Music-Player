package com.bocchi.player.playback

import android.content.Context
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
 * Smart DJ: reads both songs, then mixes like a DJ — musically.
 *
 * [DjAnalysis] measures each deck (BPM/beat, energy sections:
 * intro/drop/outro, loudness). The plan is built from those
 * measurements: tempo-match deck B to deck A, ride the crossfader
 * smoothly at the drop, bass-swap with the filter during the ride,
 * echo tail into the outro, scratch (real song PCM) only at the
 * drop/transition moment, backspin only at the switch. No random
 * gimmicks on a timer — that read as silly («الاوتو ديجي اهبل»).
 *
 * The free model chain only chooses among measured options (move +
 * amounts) given the analysis features; local rules decide when it
 * fails. Key/stem analysis is NOT claimed — it isn't measured.
 */
object SmartDj {

    enum class GestureKind { SCRATCH, BACKSPIN, SPIN }

    /** One visible hand movement; [deck] 0 = A, 1 = B. */
    data class Gesture(val id: Long = 0, val deck: Int = 1, val kind: GestureKind = GestureKind.SCRATCH)

    data class Plan(
        val move: String = "Crossfade",
        val echo: Float = 0.25f,
        val filter: Float = 0f,
        val reverb: Float = 0.2f,
        val fromAi: Boolean = false,
        /** Human-readable read of the two songs, shown on the deck. */
        val reading: String = "",
    )

    val MOVES = listOf("Crossfade", "Echo drop", "Filter sweep", "Scratch", "Backspin")

    private val _plan = MutableStateFlow(Plan())
    val plan: StateFlow<Plan> = _plan.asStateFlow()

    private val _gesture = MutableStateFlow(Gesture())
    val gesture: StateFlow<Gesture> = _gesture.asStateFlow()

    /** What the AI DJ is doing right now, shown in the player. */
    enum class Status(val label: String) {
        IDLE("Ready"), ANALYZING("Analyzing tracks"),
        PREPARING("Preparing transition"), SYNCING("Synchronizing beats"),
        SCRATCHING("Performing scratch"), TRANSITION("Executing transition"),
        BUILDING("Building up"), MANUAL("Manual takeover"),
    }

    data class Session(
        val running: Boolean = false,
        val personality: DjBrain.Personality = DjBrain.Personality.ADAPTIVE,
        val status: Status = Status.IDLE,
        val energyStage: DjBrain.EnergyStage = DjBrain.EnergyStage.WARM_UP,
        val tracksPlayed: Int = 0,
        val scratchEnabled: Boolean = true,
        val effectsEnabled: Boolean = true,
        val nextTitle: String = "",
        /** AI Remix performance on the two loaded decks. */
        val remixing: Boolean = false,
    )

    private val _session = MutableStateFlow(Session())
    val session: StateFlow<Session> = _session.asStateFlow()
    val analysisAFlow = MutableStateFlow<DjAnalysis.Song?>(null)
    val analysisBFlow = MutableStateFlow<DjAnalysis.Song?>(null)

    private var lastTransition: DjBrain.Transition? = null
    private var planSeq = 0L
    private var currentPlan: DjBrain.TransitionPlan? = null
    private var sessionJob: Job? = null
    private var appContext: Context? = null
    private val playedIds = mutableSetOf<String>()

    fun setPersonality(personality: DjBrain.Personality) {
        _session.value = _session.value.copy(personality = personality)
        refreshPlan()
    }

    fun setScratchEnabled(on: Boolean) {
        _session.value = _session.value.copy(scratchEnabled = on)
    }

    fun setEffectsEnabled(on: Boolean) {
        _session.value = _session.value.copy(effectsEnabled = on)
        if (!on) {
            DjRemix.setEcho(0f); DjRemix.setFilter(0f); DjRemix.setReverb(0f)
            DjRemix.setHighPass(0f); DjRemix.setFlanger(0f); DjRemix.setBeatRepeat(0f)
        }
    }

    private fun setStatus(status: Status) {
        _session.value = _session.value.copy(status = status)
    }

    /** Manual takeover: session pauses, decks stay as they are. */
    fun manualTakeover() {
        sessionJob?.cancel(); sessionJob = null
        remixJob?.cancel(); remixJob = null
        _session.value = _session.value.copy(
            running = false, remixing = false, status = Status.MANUAL,
        )
    }

    private var remixJob: Job? = null

    /**
     * AI Remix: a performed remix of the two songs already on the
     * decks — not the autonomous queue session. The brain reads
     * both tracks (BPM/key/energy/sections), beatmatches B to A,
     * then performs planned transitions (never repeating the last),
     * real-PCM scratch techniques and effects, riding the
     * crossfader back to centre between moves so both songs stay
     * in the mix. Runs until stopped or deck B is emptied.
     * Returns false when there is no second song to remix with.
     */
    fun startAiRemix(context: Context): Boolean {
        if (DjRemix.state.value.song == null) return false
        appContext = context.applicationContext
        DjAnalysisCache.init(context)
        DjRemix.ensureMain(context)
        setEnabled(true)
        if (remixJob?.isActive == true) return true
        _session.value = _session.value.copy(
            remixing = true, scratchEnabled = true, effectsEnabled = true,
            status = Status.ANALYZING,
        )
        remixJob = scope.launch { remixLoop() }
        return true
    }

    fun stopAiRemix() {
        remixJob?.cancel(); remixJob = null
        _session.value = _session.value.copy(remixing = false, status = Status.IDLE)
    }

    private suspend fun remixLoop() {
        var move = 0
        while (DjRemix.state.value.song != null) {
            val songB = DjRemix.state.value.song ?: break
            setStatus(Status.ANALYZING)
            val mainId = DjRemix.mainSongId(); val mainUri = DjRemix.mainUri()
            val a = withContext(Dispatchers.IO) {
                DjAnalysisCache.analyzeCached(mainId, mainUri, emptyMap())
            }
            analysisA = a; analysisAFlow.value = a
            val b = withContext(Dispatchers.IO) {
                DjAnalysisCache.analyzeCached(
                    songB.videoId, DjRemix.streamUri, DjRemix.streamHeaders,
                )
            } ?: analysisB
            analysisB = b; analysisBFlow.value = b
            setStatus(Status.SYNCING)
            beatmatch(a, b)
            val plan = DjBrain.planTransition(
                id = ++planSeq, personality = _session.value.personality,
                a = a, b = b, last = lastTransition,
                seed = move * 31 + songB.videoId.hashCode(),
            )
            currentPlan = plan
            _plan.value = _plan.value.copy(move = plan.transition.label, reading = plan.reason)
            executeTransition(plan, b)
            lastTransition = plan.transition
            move++
            // Breathe in the blend, then ride back to centre so
            // the next move remixes both songs again.
            val beatMs = (b?.beatMs?.toLong() ?: 500L).coerceIn(300, 1000)
            setStatus(Status.BUILDING)
            delay(beatMs * 4)
            crossfaderRide(0f, beatMs * 4)
        }
        _session.value = _session.value.copy(remixing = false, status = Status.IDLE)
    }

    /**
     * START DJ: autonomous session. Picks the next track from the
     * queue by BPM/key/energy/personality, loads deck B, beatmatches
     * (tempo + phase nudge), executes the planned transition near
     * deck A's outro, then promotes B and repeats until stopped.
     * All execution is local deterministic code; the free model only
     * advises the plan amounts.
     */
    fun startSession(context: Context) {
        appContext = context.applicationContext
        DjAnalysisCache.init(context)
        DjRemix.ensureMain(context)
        setEnabled(true)
        if (sessionJob?.isActive == true) return
        _session.value = _session.value.copy(running = true, status = Status.ANALYZING)
        sessionJob = scope.launch { sessionLoop() }
    }

    fun stopSession() {
        sessionJob?.cancel(); sessionJob = null
        remixJob?.cancel(); remixJob = null
        currentPlan = null
        _session.value = _session.value.copy(
            running = false, remixing = false, status = Status.IDLE,
        )
    }

    private suspend fun sessionLoop() {
        val context = appContext ?: return
        while (true) {
            // Wait for a playing deck A with a queue to choose from.
            val queue = DjRemix.upcomingQueue()
            if (queue.isEmpty() || !DjRemix.mainPlaying()) {
                setStatus(Status.ANALYZING); delay(2_000); continue
            }
            setStatus(Status.ANALYZING)
            val currentId = DjRemix.mainSongId()
            if (currentId != null) playedIds.add(currentId)
            val mainUri = DjRemix.mainUri()
            val a = withContext(Dispatchers.IO) {
                DjAnalysisCache.analyzeCached(currentId, mainUri, emptyMap())
            }
            analysisA = a; analysisAFlow.value = a
            // Analyse candidates (cached after first read), pick next.
            val candidates = queue.take(12).map { (index, song) ->
                val analysis = withContext(Dispatchers.IO) {
                    DjAnalysisCache.get(song.videoId)
                }
                DjBrain.Candidate(index, analysis, song.videoId in playedIds)
            }
            val pickIndex = DjBrain.pickNext(_session.value.personality, a, candidates)
            val next = queue.firstOrNull { it.first == pickIndex }?.second
                ?: queue.first().second
            _session.value = _session.value.copy(nextTitle = next.title)
            if (DjRemix.state.value.song?.videoId != next.videoId) {
                setStatus(Status.PREPARING)
                DjRemix.start(context, next)
                DjRemix.openMixPage()
            }
            // Wait for deck B analysis (musicalWatcher fills it).
            var waited = 0L
            while (analysisB == null && waited < 20_000) { delay(500); waited += 500 }
            val b = analysisB
            // Beatmatch: tempo ratio + phase nudge to the beat grid.
            setStatus(Status.SYNCING)
            beatmatch(a, b)
            // Plan the transition; cancellable via plan id.
            val plan = DjBrain.planTransition(
                id = ++planSeq, personality = _session.value.personality,
                a = a, b = b, last = lastTransition,
                seed = (_session.value.tracksPlayed * 31 + next.videoId.hashCode()),
            )
            currentPlan = plan
            _plan.value = _plan.value.copy(move = plan.transition.label, reading = plan.reason)
            // Wait for deck A's outro / last stretch, then execute.
            setStatus(Status.BUILDING)
            val mainDur = DjRemix.mainDurationMs()
            val outroAt = when {
                a != null && a.outroMs > 0 && a.analysedMs >= mainDur - 5_000 -> a.outroMs
                mainDur > 40_000 -> mainDur - transitionMs(plan, b)
                else -> -1L
            }
            while (outroAt > 0 && DjRemix.mainPositionMs() < outroAt &&
                DjRemix.mainPlaying() && currentPlan?.id == plan.id
            ) delay(500)
            if (currentPlan?.id != plan.id) continue // cancelled/changed
            executeTransition(plan, b)
            lastTransition = plan.transition
            val played = _session.value.tracksPlayed + 1
            val energy = b?.energy?.average()?.toFloat() ?: 0.6f
            _session.value = _session.value.copy(
                tracksPlayed = played,
                energyStage = DjBrain.energyStage(
                    played, energy,
                    DjBrain.style(_session.value.personality).energyTarget,
                ),
            )
            // Promote: crossfader fully to B, then B becomes the
            // main song via queue advance when A ends; loop re-picks.
            delay(2_000)
        }
    }

    private fun transitionMs(plan: DjBrain.TransitionPlan, b: DjAnalysis.Song?): Long {
        val beat = b?.beatMs?.takeIf { it > 0 } ?: 500.0
        return (beat * plan.beats).toLong().coerceIn(2_000, 24_000)
    }

    /** Tempo-match B to A and nudge phase onto A's beat grid. */
    private fun beatmatch(a: DjAnalysis.Song?, b: DjAnalysis.Song?) {
        if (a?.usable != true || b?.usable != true) return
        var ratio = (a.bpm / b.bpm).toFloat()
        if (ratio > 1.4f) ratio /= 2f
        if (ratio < 0.7f) ratio *= 2f
        if (ratio in 0.85f..1.18f) DjRemix.setTempo(ratio)
        // Phase: align B's beat offset to A's within one beat.
        val beat = a.beatMs.toLong().coerceAtLeast(1)
        val phaseA = (DjRemix.mainPositionMs() - a.beatOffsetMs) % beat
        val phaseB = (DjRemix.positionMs() - b.beatOffsetMs) % beat
        var shift = phaseA - phaseB
        if (shift > beat / 2) shift -= beat
        if (shift < -beat / 2) shift += beat
        if (kotlin.math.abs(shift) > 30) DjRemix.nudge(shift)
    }

    /** Execute a planned transition with real automation. */
    private suspend fun executeTransition(
        plan: DjBrain.TransitionPlan, b: DjAnalysis.Song?,
    ) {
        setStatus(Status.TRANSITION)
        val fx = _session.value.effectsEnabled
        if (fx) {
            DjRemix.setEcho(plan.echo); DjRemix.setReverb(plan.reverb)
            DjRemix.setFlanger(plan.flanger)
        }
        val rideMs = transitionMs(plan, b)
        when (plan.transition) {
            DjBrain.Transition.SMOOTH_CROSSFADE ->
                crossfaderRide(plan.faderTarget, rideMs)
            DjBrain.Transition.BASS_SWAP -> {
                // Bass out of B while it enters, then swap at midpoint.
                if (fx) DjRemix.setHighPass(0.7f)
                crossfaderRide(0f, rideMs / 2)
                if (fx) { DjRemix.setHighPass(0f); DjRemix.setFilter(0.5f) }
                crossfaderRide(plan.faderTarget, rideMs / 2)
                DjRemix.setFilter(0f)
            }
            DjBrain.Transition.FILTER -> {
                scope.launch {
                    for (i in 0..10) { DjRemix.setFilter(i / 10f * 0.7f); delay(rideMs / 20) }
                    for (i in 10 downTo 0) { DjRemix.setFilter(i / 10f * 0.7f); delay(rideMs / 20) }
                }
                crossfaderRide(plan.faderTarget, rideMs)
            }
            DjBrain.Transition.ECHO_OUT -> {
                if (fx) DjRemix.setEcho(0.65f)
                crossfaderRide(0.85f, rideMs / 2)
                crossfaderRide(plan.faderTarget, rideMs / 2)
            }
            DjBrain.Transition.BACKSPIN -> {
                emit(0, GestureKind.BACKSPIN)
                if (_session.value.scratchEnabled) {
                    scratchTechnique(1, DjBrain.ScratchTechnique.BACKSPIN, b)
                }
                crossfaderRide(plan.faderTarget, rideMs / 2)
            }
            DjBrain.Transition.SCRATCH -> {
                plan.scratch?.let { scratchTechnique(1, it, b) }
                crossfaderRide(plan.faderTarget, rideMs / 2)
            }
            DjBrain.Transition.DROP_SWAP -> {
                // Cut to B at its drop: seek B to drop, fader across.
                if (b != null && b.dropMs > 0) DjRemix.seekB(b.dropMs)
                if (fx) DjRemix.setBeatRepeat(0.6f)
                crossfaderRide(plan.faderTarget, (rideMs / 4).coerceAtLeast(800))
                DjRemix.setBeatRepeat(0f)
            }
        }
        if (plan.scratch != null && plan.transition != DjBrain.Transition.SCRATCH &&
            plan.transition != DjBrain.Transition.BACKSPIN &&
            _session.value.scratchEnabled
        ) scratchTechnique(1, plan.scratch, b)
        setStatus(Status.BUILDING)
    }

    /** Real-PCM scratch technique; quiet synth only if undecodable. */
    private suspend fun scratchTechnique(
        deck: Int, technique: DjBrain.ScratchTechnique, b: DjAnalysis.Song?,
    ) {
        setStatus(Status.SCRATCHING)
        emit(deck, GestureKind.SCRATCH)
        val beatMs = (b?.beatMs?.toLong() ?: 500L).coerceIn(300, 1000)
        val real = DjScratchBuffer.playPattern(
            DjRemix.streamUri, DjRemix.streamHeaders,
            DjRemix.positionMs(), technique, beatMs,
        )
        if (!real) scratchBurst(deck, beatMs * 2)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watchJob: Job? = null
    private var performJob: Job? = null
    private var transitions = 0
    private var gestureSeq = 0L
    private var analysisA: DjAnalysis.Song? = null
    private var analysisB: DjAnalysis.Song? = null
    private var analysedUriB: String? = null
    private var dropDoneFor: String? = null
    private var outroDoneFor: String? = null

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
        performJob = scope.launch { musicalWatcher() }
    }

    private fun emit(deck: Int, kind: GestureKind) {
        _gesture.value = Gesture(id = ++gestureSeq, deck = deck, kind = kind)
    }

    /** Scratch burst from the real song PCM; synth only if undecodable. */
    private suspend fun scratchBurst(deck: Int, millis: Long = 900) {
        emit(deck, GestureKind.SCRATCH)
        val real = DjScratchBuffer.playBurst(
            DjRemix.streamUri, DjRemix.streamHeaders, DjRemix.positionMs(), millis,
        )
        if (!real) {
            DjScratchSound.start()
            val steps = (millis / 45).toInt().coerceAtLeast(1)
            for (i in 0 until steps) {
                val t = i.toDouble() / steps
                DjScratchSound.update((sin(t * Math.PI * 6) * 1100).toFloat())
                delay(45)
            }
            DjScratchSound.stop()
        }
    }

    /** Smooth crossfader ride to [target] over [millis], thumb visible. */
    private suspend fun crossfaderRide(target: Float, millis: Long = 4_000) {
        val from = DjRemix.state.value.crossfade
        val steps = (millis / 50).toInt().coerceAtLeast(1)
        for (i in 1..steps) {
            val t = i.toFloat() / steps
            val ease = t * t * (3 - 2 * t)
            DjRemix.setCrossfade(from + (target - from) * ease)
            delay(50)
        }
    }

    /**
     * The musical watcher: analyse both decks when B loads, then act
     * only at measured moments — B's drop (scratch in + ride across +
     * bass swap), B's outro (echo tail + ride back), and Automix
     * transitions. Between moments it does nothing, like a DJ.
     */
    private suspend fun musicalWatcher() {
        while (true) {
            delay(500)
            val songB = DjRemix.state.value.song ?: continue
            val uriB = DjRemix.streamUri
            if (uriB != null && uriB != analysedUriB) {
                analysedUriB = uriB
                dropDoneFor = null; outroDoneFor = null
                val headers = DjRemix.streamHeaders
                val uriA = DjRemix.mainUri(); val mainId = DjRemix.mainSongId()
                val (a, b) = withContext(Dispatchers.IO) {
                    DjAnalysisCache.analyzeCached(mainId, uriA, emptyMap()) to
                        DjAnalysisCache.analyzeCached(songB.videoId, uriB, headers)
                }
                analysisA = a; analysisB = b
                analysisAFlow.value = a; analysisBFlow.value = b
                applyReading()
                refreshPlan()
            }
            val b = analysisB ?: continue
            if (!DjRemix.state.value.playing) continue
            val pos = DjRemix.positionMs()
            // Drop moment: scratch B in, ride the fader toward B,
            // filter (bass) swap during the ride, then settle centre.
            if (b.dropMs > 0 && dropDoneFor != uriB &&
                pos in (b.dropMs - 1_200)..(b.dropMs + 2_000)
            ) {
                dropDoneFor = uriB
                scope.launch {
                    val dropPlan = DjBrain.planTransition(
                        id = ++planSeq, personality = _session.value.personality,
                        a = analysisA, b = b, last = lastTransition,
                        seed = (uriB?.hashCode() ?: 0),
                    )
                    lastTransition = dropPlan.transition
                    if (_session.value.scratchEnabled) {
                        scratchTechnique(1, dropPlan.scratch
                            ?: DjBrain.ScratchTechnique.BABY, b)
                    }
                    val plan = _plan.value
                    launch {
                        for (i in 0..10) { DjRemix.setFilter(i / 10f * 0.6f); delay(160) }
                        for (i in 10 downTo 0) { DjRemix.setFilter(i / 10f * 0.6f); delay(160) }
                        DjRemix.setFilter(plan.filter)
                    }
                    crossfaderRide(0.55f, beatRideMs())
                    delay(beatRideMs() / 2)
                    crossfaderRide(0f, beatRideMs())
                }
            }
            // Outro: echo tail on B, ride back to A, leave B low.
            val outroAt = when {
                b.outroMs > 0 -> b.outroMs
                DjRemix.durationMs() > 30_000 -> DjRemix.durationMs() - 12_000
                else -> -1L
            }
            if (outroAt > 0 && outroDoneFor != uriB && pos >= outroAt) {
                outroDoneFor = uriB
                scope.launch {
                    DjRemix.setEcho(0.55f)
                    crossfaderRide(-0.7f, beatRideMs() * 2)
                    DjRemix.setEcho(_plan.value.echo)
                }
            }
        }
    }

    /** One ride = 8 beats at the measured tempo (fallback ~4s). */
    private fun beatRideMs(): Long {
        val beat = analysisB?.beatMs?.takeIf { it > 0 }
            ?: analysisA?.beatMs?.takeIf { it > 0 } ?: 500.0
        return (beat * 8).toLong().coerceIn(2_000, 8_000)
    }

    /** Tempo-match B to A from measured BPM; publish the reading. */
    private fun applyReading() {
        val a = analysisA; val b = analysisB
        if (a?.usable == true && b?.usable == true) {
            val ratio = (a.bpm / b.bpm).toFloat()
            // Only stretch within a musical range; wild ratios mean
            // half/double-time — fold them before applying.
            val folded = when {
                ratio > 1.4f -> ratio / 2f
                ratio < 0.7f -> ratio * 2f
                else -> ratio
            }
            if (folded in 0.85f..1.18f) DjRemix.setTempo(folded)
        }
        val reading = buildString {
            if (a?.usable == true) append("A ${a.bpm.toInt()} BPM")
            if (b?.usable == true) {
                if (isNotEmpty()) append(" · ")
                append("B ${b.bpm.toInt()} BPM")
                if (b.dropMs > 0) append(" · drop ${b.dropMs / 1000}s")
                if (b.outroMs > 0) append(" · outro ${b.outroMs / 1000}s")
            }
            if (isEmpty()) append("Reading the songs…")
        }
        _plan.value = _plan.value.copy(reading = reading)
    }

    private fun onTransition() {
        transitions++
        val plan = _plan.value
        scope.launch {
            // The switch: backspin gesture on the outgoing deck,
            // echo/filter tail, one scratch on the incoming deck —
            // at the transition, nowhere else.
            emit(0, GestureKind.BACKSPIN)
            DjRemix.setEcho(plan.echo)
            DjRemix.setFilter(plan.filter)
            DjRemix.setReverb(plan.reverb)
            if (DjRemix.state.value.song != null) {
                scratchBurst(deck = 1, millis = 800)
                crossfaderRide(0.4f, beatRideMs())
                crossfaderRide(0f, beatRideMs())
            }
        }
        refreshPlan()
    }

    /** Local rules from the measurement, when no model answers. */
    private fun localPlan(): Plan {
        val b = analysisB
        return Plan(
            move = when {
                b?.dropMs != null && b.dropMs > 0 -> "Scratch"
                transitions % 3 == 2 -> "Echo drop"
                else -> "Crossfade"
            },
            echo = 0.25f,
            filter = 0f,
            reverb = 0.2f,
            fromAi = false,
            reading = _plan.value.reading,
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
            {"move":"Scratch","echo":0.25,"filter":0.0,"reverb":0.2}
            move must be one of: ${MOVES.joinToString(", ")}.
            echo, filter and reverb are numbers from 0 to 1. Keep them tasteful:
            mostly under 0.5. Measured analysis: deck A BPM ${analysisA?.bpm?.toInt() ?: "unknown"},
            deck B BPM ${analysisB?.bpm?.toInt() ?: "unknown"},
            B drop at ${analysisB?.dropMs?.div(1000) ?: -1}s, B outro at ${analysisB?.outroMs?.div(1000) ?: -1}s,
            B loudness ${analysisB?.loudness ?: 0f}. Scratch only fits a drop;
            echo fits an outro. Transition number $transitions.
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
                reading = _plan.value.reading,
            )
        }
    }
}
