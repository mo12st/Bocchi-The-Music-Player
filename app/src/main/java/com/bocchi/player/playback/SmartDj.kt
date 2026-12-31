package com.bocchi.player.playback

import android.content.Context
import com.bocchi.player.data.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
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
        if (!on) {
            // Silence a scratch already sounding; every entry point
            // below also checks the toggle before starting one.
            DjScratchBuffer.stop()
            DjScratchSound.stop()
        }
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

    /** Manual takeover: all Smart DJ jobs stop, decks stay as they are. */
    fun manualTakeover() {
        cancelAllJobs()
        resetAnalysis()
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
        if (remixJob?.isActive == true) return true
        // One performer at a time: AI Remix cancels the session
        // (and any watcher ride in flight), never runs beside it.
        sessionJob?.cancel(); sessionJob = null
        cancelRideJobs()
        appContext = context.applicationContext
        DjAnalysisCache.init(context)
        DjRemix.ensureMain(context)
        setEnabled(true)
        // The scratch/effects toggles are the user's: starting a
        // remix must not force them back on.
        _session.value = _session.value.copy(
            running = false, remixing = true, status = Status.ANALYZING,
        )
        remixJob = djScope().launch { remixLoop() }
        return true
    }

    fun stopAiRemix() {
        cancelAllJobs()
        resetAnalysis()
        _session.value = _session.value.copy(
            running = false, remixing = false, status = Status.IDLE,
        )
    }

    /**
     * Wait while deck B is loaded but paused/loading. Returns false
     * when B was emptied, replaced or failed — the caller must not
     * perform on a deck that is no longer the one it planned for.
     */
    private suspend fun awaitDeckBPlaying(songId: String): Boolean {
        while (true) {
            val state = DjRemix.state.value
            if (state.song?.videoId != songId || state.error != null || state.ended) return false
            if (state.playing) return true
            delay(250)
        }
    }

    private suspend fun remixLoop() {
        var move = 0
        while (true) {
            val songB = DjRemix.state.value.song ?: break
            if (DjRemix.state.value.error != null || DjRemix.state.value.ended) break
            setStatus(Status.ANALYZING)
            if (analysisBForId != songB.videoId) resetAnalysisB(songB.videoId)
            val mainId = DjRemix.mainSongId(); val mainUri = DjRemix.mainUri()
            if (mainId != null && analysisAForId != mainId) resetAnalysisA(mainId)
            val a = withContext(Dispatchers.IO) {
                DjAnalysisCache.analyzeCached(mainId, mainUri, emptyMap())
            }
            if (mainId != null && DjRemix.mainSongId() == mainId) {
                analysisA = a; analysisAFlow.value = a; analysisAForId = mainId
            }
            val b = withContext(Dispatchers.IO) {
                DjAnalysisCache.analyzeCached(
                    songB.videoId, DjRemix.streamUri, DjRemix.streamHeaders,
                )
            }
            if (DjRemix.state.value.song?.videoId != songB.videoId) continue
            // No stale fallback: a previous song's analysis must
            // never stand in for this deck B.
            analysisB = b; analysisBFlow.value = b; analysisBForId = songB.videoId
            // Respect pause: no beatmatch nudge, scratch or ride
            // while the user has deck B paused.
            if (!awaitDeckBPlaying(songB.videoId)) {
                if (DjRemix.state.value.song == null ||
                    DjRemix.state.value.error != null
                ) break else continue
            }
            setStatus(Status.SYNCING)
            beatmatch(a, b)
            // Moves land on a phrase boundary (8 beats), never
            // mid-bar: wait for deck A's next phrase line. First
            // move waits one full phrase so the blend is heard.
            awaitPhraseBoundary(a, minBeats = if (move == 0) 8 else 16)
            if (DjRemix.state.value.song?.videoId != songB.videoId) continue
            if (!awaitDeckBPlaying(songB.videoId)) continue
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
            // the next move remixes both songs again. Both waits
            // respect a paused deck B.
            val beatMs = (b?.beatMs?.toLong() ?: 500L).coerceIn(300, 1000)
            setStatus(Status.BUILDING)
            if (!awaitDeckBPlaying(songB.videoId)) {
                if (DjRemix.state.value.song == null ||
                    DjRemix.state.value.error != null
                ) break else continue
            }
            delay(beatMs * 4)
            if (!awaitDeckBPlaying(songB.videoId)) {
                if (DjRemix.state.value.song == null ||
                    DjRemix.state.value.error != null
                ) break else continue
            }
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
        if (sessionJob?.isActive == true) return
        // One performer at a time: START DJ cancels AI Remix
        // (and any watcher ride in flight), never runs beside it.
        remixJob?.cancel(); remixJob = null
        cancelRideJobs()
        appContext = context.applicationContext
        DjAnalysisCache.init(context)
        DjRemix.ensureMain(context)
        setEnabled(true)
        _session.value = _session.value.copy(
            running = true, remixing = false, status = Status.ANALYZING,
        )
        sessionJob = djScope().launch { sessionLoop() }
    }

    fun stopSession() {
        cancelAllJobs()
        resetAnalysis()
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
            if (currentId != null && analysisAForId != currentId) {
                resetAnalysisA(currentId)
            }
            val mainUri = DjRemix.mainUri()
            val a = withContext(Dispatchers.IO) {
                DjAnalysisCache.analyzeCached(currentId, mainUri, emptyMap())
            }
            if (DjRemix.mainSongId() != currentId) continue // A changed under us
            if (currentId != null) {
                analysisA = a; analysisAFlow.value = a; analysisAForId = currentId
            }
            // Analyse candidates (cached after first read), pick next.
            // Phase 2: not cache-only. Uncached candidates are
            // pre-analysed in the background (bounded: first 4,
            // sequential on IO) so picking uses real BPM/key.
            var preAnalysed = 0
            val candidates = queue.take(12).map { (index, song) ->
                var analysis = withContext(Dispatchers.IO) {
                    DjAnalysisCache.get(song.videoId)
                }
                if (analysis == null && preAnalysed < 4 &&
                    DjRemix.mainSongId() == currentId
                ) {
                    preAnalysed++
                    analysis = runCatching {
                        val (uri, headers) = DjRemix.resolveForAnalysis(song)
                        withContext(Dispatchers.IO) {
                            DjAnalysisCache.analyzeCached(song.videoId, uri, headers)
                        }
                    }.getOrNull()
                }
                DjBrain.Candidate(
                    index, analysis,
                    song.videoId in playedIds || song.videoId == currentId,
                )
            }
            if (DjRemix.mainSongId() != currentId) continue
            val pickIndex = DjBrain.pickNext(_session.value.personality, a, candidates)
            val next = queue.firstOrNull { it.first == pickIndex }?.second
                ?: queue.first().second
            _session.value = _session.value.copy(nextTitle = next.title)
            // Phase 1: queue, deck B and UI agree on "next".
            val handoffId = DjHandoff.begin(currentId, next.videoId)
            DjRemix.syncQueueNext(next.videoId)
            if (DjRemix.state.value.song?.videoId != next.videoId ||
                DjRemix.state.value.error != null
            ) {
                setStatus(Status.PREPARING)
                // New deck-B song: the old analysis is gone before
                // the new one lands, never read as this song's.
                resetAnalysisB(next.videoId)
                DjRemix.start(context, next)
                DjRemix.openMixPage()
            }
            // Wait for deck B's own analysis (musicalWatcher fills
            // it, keyed by song id), not a previous song's leftover.
            var waited = 0L
            while (analysisBForId != next.videoId && waited < 20_000) {
                val state = DjRemix.state.value
                if (state.song?.videoId != next.videoId || state.error != null) break
                delay(500); waited += 500
            }
            if (DjRemix.state.value.song?.videoId != next.videoId ||
                DjRemix.state.value.error != null || DjRemix.state.value.ended
            ) {
                // Deck B failed/emptied/ended: don't retry the same pick
                // in a tight loop; mark it played and re-pick.
                playedIds.add(next.videoId)
                delay(2_000)
                continue
            }
            val b = if (analysisBForId == next.videoId) analysisB else null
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
            // A paused A simply holds position here — the wait must
            // not fall through and transition over a paused deck.
            setStatus(Status.BUILDING)
            val mainDur = DjRemix.mainDurationMs()
            val outroAt = when {
                a != null && a.outroMs > 0 && a.analysedMs >= mainDur - 5_000 -> a.outroMs
                mainDur > 40_000 -> mainDur - transitionMs(plan, b)
                else -> -1L
            }
            var aborted = false
            while (outroAt > 0 && DjRemix.mainPositionMs() < outroAt) {
                if (DjRemix.mainSongId() != currentId ||
                    DjRemix.state.value.song?.videoId != next.videoId ||
                    DjRemix.state.value.error != null ||
                    currentPlan?.id != plan.id
                ) { aborted = true; break }
                delay(500)
            }
            if (aborted || currentPlan?.id != plan.id) {
                DjHandoff.cancel("transition aborted")
                continue
            }
            if (DjRemix.mainSongId() != currentId) continue
            // Deck B paused/loading holds the transition too.
            if (!awaitDeckBPlaying(next.videoId)) {
                playedIds.add(next.videoId)
                delay(2_000)
                continue
            }
            if (DjRemix.mainSongId() != currentId) continue
            if (!DjHandoff.isCurrent(handoffId, currentId, next.videoId)) continue
            DjHandoff.transitionStarted(handoffId)
            executeTransition(plan, b)
            lastTransition = plan.transition
            // Phase 1 atomic handoff: main player takes over B at
            // B's position; queue/current/UI move together, once.
            if (DjRemix.mainSongId() == currentId) {
                DjRemix.handoffToMain(handoffId, next.videoId)
            } else {
                DjHandoff.cancel("deck A changed during transition")
            }
            val played = _session.value.tracksPlayed + 1
            val energy = b?.energy?.average()?.toFloat() ?: 0.6f
            _session.value = _session.value.copy(
                tracksPlayed = played,
                energyStage = DjBrain.energyStage(
                    played, energy,
                    DjBrain.style(_session.value.personality).energyTarget,
                ),
            )
            delay(500) // let the handoff settle before re-picking
        }
    }

    private fun transitionMs(plan: DjBrain.TransitionPlan, b: DjAnalysis.Song?): Long {
        val beat = b?.beatMs?.takeIf { it > 0 } ?: 500.0
        return (beat * plan.beats).toLong().coerceIn(2_000, 24_000)
    }

    /**
     * Wait until deck A crosses an 8-beat phrase boundary, having
     * waited at least [minBeats]. Unknown grid: plain beat wait.
     */
    private suspend fun awaitPhraseBoundary(a: DjAnalysis.Song?, minBeats: Int) {
        val beatMs = (a?.beatMs?.toLong() ?: 500L).coerceIn(300, 1000)
        val startPos = DjRemix.mainPositionMs()
        val minWait = beatMs * minBeats
        while (true) {
            if (!DjRemix.mainPlaying()) { delay(250); continue }
            val pos = DjRemix.mainPositionMs()
            val waited = pos - startPos
            if (waited >= minWait) {
                if (a == null || a.beatMs <= 0) return
                val phrase = beatMs * 8
                val into = (pos - a.beatOffsetMs).mod(phrase)
                // Within one beat past the line counts as on it.
                if (into < beatMs) return
            }
            delay(60)
        }
    }

    /** Tempo-match B to A and nudge phase onto A's beat grid. */
    private fun beatmatch(a: DjAnalysis.Song?, b: DjAnalysis.Song?) {
        if (a?.usable != true || b?.usable != true) return
        var ratio = (a.bpm / b.bpm).toFloat()
        if (ratio > 1.4f) ratio /= 2f
        if (ratio < 0.7f) ratio *= 2f
        // Outside a musical tempo window, do not force it and do
        // not phase-nudge either: a seek over clashing tempos is
        // the audible stumble. Echo-out plans handle those pairs.
        if (ratio !in 0.88f..1.14f) return
        DjRemix.setTempo(ratio)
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
        // Toggles are read live at every application, not snapshotted:
        // switching effects/scratch off mid-transition stops them.
        fun fx() = _session.value.effectsEnabled
        if (fx()) {
            DjRemix.setEcho(plan.echo); DjRemix.setReverb(plan.reverb)
            DjRemix.setFlanger(plan.flanger)
        }
        val rideMs = transitionMs(plan, b)
        when (plan.transition) {
            DjBrain.Transition.SMOOTH_CROSSFADE ->
                crossfaderRide(plan.faderTarget, rideMs)
            DjBrain.Transition.BASS_SWAP -> {
                // Real two-deck bass swap: B enters bass-less, at
                // the midpoint A's low band is killed as B's returns.
                if (fx()) DjRemix.setEqLow(0f)
                crossfaderRide(0f, rideMs / 2)
                if (fx()) {
                    DjDeckAFx.processor.eqLow = 0f
                    DjRemix.setEqLow(0.5f)
                }
                crossfaderRide(plan.faderTarget, rideMs / 2)
                DjDeckAFx.reset()
            }
            DjBrain.Transition.FILTER -> {
                // Child of this transition: cancelling the session/
                // remix cancels the sweep with the ride, instead of
                // a detached launch sweeping on after STOP.
                coroutineScope {
                    val sweep = if (fx()) launch {
                        for (i in 0..10) {
                            if (!fx()) break
                            DjRemix.setFilter(i / 10f * 0.7f); delay(rideMs / 20)
                        }
                        for (i in 10 downTo 0) {
                            if (!fx()) break
                            DjRemix.setFilter(i / 10f * 0.7f); delay(rideMs / 20)
                        }
                        DjRemix.setFilter(0f)
                    } else null
                    crossfaderRide(plan.faderTarget, rideMs)
                    sweep?.join()
                }
            }
            DjBrain.Transition.ECHO_OUT -> {
                if (fx()) DjRemix.setEcho(0.65f)
                crossfaderRide(0.85f, rideMs / 2)
                crossfaderRide(plan.faderTarget, rideMs / 2)
            }
            DjBrain.Transition.BACKSPIN -> {
                if (_session.value.scratchEnabled) {
                    emit(0, GestureKind.BACKSPIN)
                    scratchTechnique(1, DjBrain.ScratchTechnique.BACKSPIN, b)
                }
                crossfaderRide(plan.faderTarget, rideMs / 2)
            }
            DjBrain.Transition.SCRATCH -> {
                if (_session.value.scratchEnabled) {
                    plan.scratch?.let { scratchTechnique(1, it, b) }
                }
                crossfaderRide(plan.faderTarget, rideMs / 2)
            }
            DjBrain.Transition.DROP_SWAP -> {
                // Cut to B at its drop: seek B to drop, fader across.
                if (b != null && b.dropMs > 0) DjRemix.seekB(b.dropMs)
                if (fx()) DjRemix.setBeatRepeat(0.6f)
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
        if (!_session.value.scratchEnabled) return
        setStatus(Status.SCRATCHING)
        emit(deck, GestureKind.SCRATCH)
        val beatMs = (b?.beatMs?.toLong() ?: 500L).coerceIn(300, 1000)
        try {
            val real = DjScratchBuffer.playPattern(
                DjRemix.streamUri, DjRemix.streamHeaders,
                DjRemix.positionMs(), technique, beatMs,
            )
            if (!real && _session.value.scratchEnabled) scratchBurst(deck, beatMs * 2)
        } finally {
            // Cancellation (STOP/toggle off) lands in playPattern's
            // delay, skipping its own release — silence the scratch
            // render thread here or it keeps sounding after stop.
            DjScratchBuffer.stop()
            DjScratchSound.stop()
        }
    }

    /**
     * Every Smart DJ job — watcher, performer, session, remix,
     * plan refresh, analysis, detached rides — is a child of one
     * root job. Cancelling the root therefore cancels ALL of them,
     * including rides/sweeps launched away from the loop that
     * started them; the old flat scope let those run on after
     * STOP. A fresh root is created on the next enable/start.
     */
    private var jobsRoot: Job? = null
    private var watchJob: Job? = null
    private var performJob: Job? = null
    private var planJob: Job? = null
    private var analysisJobA: Job? = null
    private var analysisJobB: Job? = null
    private val rideJobs = mutableSetOf<Job>()
    private var transitions = 0
    private var gestureSeq = 0L
    private var analysisA: DjAnalysis.Song? = null
    private var analysisB: DjAnalysis.Song? = null
    /** Song id [analysisA]/[analysisB] actually belong to; null
     *  while that deck's analysis is pending or reset. */
    private var analysisAForId: String? = null
    private var analysisBForId: String? = null
    private var pendingAId: String? = null
    private var pendingBId: String? = null
    private var analysedUriB: String? = null
    private var analysedGenB = -1
    private var dropDoneGen = -1
    private var outroDoneGen = -1

    private fun djScope(): CoroutineScope {
        val root = jobsRoot?.takeIf { it.isActive }
            ?: SupervisorJob().also { jobsRoot = it }
        return CoroutineScope(root + Dispatchers.Main)
    }

    /** Launch a detached ride as a tracked child of the root. */
    private fun launchRide(block: suspend () -> Unit): Job {
        val job = djScope().launch { block() }
        rideJobs.add(job)
        job.invokeOnCompletion { rideJobs.remove(job) }
        return job
    }

    private fun cancelRideJobs() {
        rideJobs.toList().forEach { it.cancel() }
        rideJobs.clear()
    }

    /** Cancel every Smart DJ job, detached rides included. */
    private fun cancelAllJobs() {
        jobsRoot?.cancel()
        jobsRoot = null
        watchJob = null
        performJob = null
        sessionJob = null
        remixJob = null
        planJob = null
        analysisJobA = null
        analysisJobB = null
        rideJobs.clear()
        DjScratchBuffer.stop()
        DjScratchSound.stop()
    }

    private fun resetAnalysisA(pendingId: String?) {
        analysisJobA?.cancel(); analysisJobA = null
        analysisA = null; analysisAFlow.value = null
        analysisAForId = null; pendingAId = pendingId
    }

    private fun resetAnalysisB(pendingId: String?) {
        analysisJobB?.cancel(); analysisJobB = null
        analysisB = null; analysisBFlow.value = null
        analysisBForId = null; pendingBId = pendingId
        analysedUriB = null; analysedGenB = -1
        dropDoneGen = -1; outroDoneGen = -1
    }

    /** Analysis belongs to the songs it was measured from: a new
     *  song or a stop clears it instead of showing the old read. */
    private fun resetAnalysis() {
        resetAnalysisA(null)
        resetAnalysisB(null)
        lastTransition = null
        currentPlan = null
    }

    /** Start/stop performing. Safe to call repeatedly. */
    fun setEnabled(enabled: Boolean) {
        if (!enabled) {
            cancelAllJobs()
            resetAnalysis()
            _session.value = _session.value.copy(
                running = false, remixing = false, status = Status.IDLE,
            )
            return
        }
        if (watchJob?.isActive == true && performJob?.isActive == true) return
        watchJob?.cancel(); performJob?.cancel()
        watchJob = djScope().launch {
            var wasMixing = false
            com.bocchi.player.data.settings.AppSettings.smartMixInProgress.collect { mixing ->
                if (mixing && !wasMixing) onTransition()
                wasMixing = mixing
            }
        }
        performJob = djScope().launch { musicalWatcher() }
        refreshPlan()
    }

    private fun emit(deck: Int, kind: GestureKind) {
        _gesture.value = Gesture(id = ++gestureSeq, deck = deck, kind = kind)
    }

    /** Scratch burst from the real song PCM; synth only if undecodable. */
    private suspend fun scratchBurst(deck: Int, millis: Long = 900) {
        if (!_session.value.scratchEnabled) return
        emit(deck, GestureKind.SCRATCH)
        try {
            val real = DjScratchBuffer.playBurst(
                DjRemix.streamUri, DjRemix.streamHeaders, DjRemix.positionMs(), millis,
            )
            if (!real && _session.value.scratchEnabled) {
                DjScratchSound.start()
                val steps = (millis / 45).toInt().coerceAtLeast(1)
                for (i in 0 until steps) {
                    if (!_session.value.scratchEnabled) break
                    val t = i.toDouble() / steps
                    DjScratchSound.update((sin(t * Math.PI * 6) * 1100).toFloat())
                    delay(45)
                }
            }
        } finally {
            DjScratchBuffer.stop()
            DjScratchSound.stop()
        }
    }

    /** Smooth crossfader ride to [target] over [millis], thumb visible. */
    private suspend fun crossfaderRide(target: Float, millis: Long = 4_000) {
        val from = DjRemix.state.value.crossfade
        val steps = (millis / 50).toInt().coerceAtLeast(1)
        for (i in 1..steps) {
            // Respect deck B pause: freeze the ride while B is
            // loaded but paused/loading; abandon it if B is
            // emptied or failed instead of riding a silent deck.
            while (true) {
                val state = DjRemix.state.value
                if (state.song == null || state.error != null) return
                if (state.playing) break
                delay(200)
            }
            val t = i.toFloat() / steps
            val ease = t * t * (3 - 2 * t)
            DjRemix.setCrossfade(from + (target - from) * ease)
            delay(50)
        }
        DjRemix.setCrossfade(target)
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
            // Deck A changed: its old analysis is reset at once and
            // the new song is read; a late result for the previous
            // song is dropped by the id check, never applied.
            val mainId = DjRemix.mainSongId()
            if (mainId == null && (analysisAForId != null || pendingAId != null)) {
                resetAnalysisA(null)
            }
            if (mainId != null && mainId != analysisAForId && mainId != pendingAId) {
                resetAnalysisA(mainId)
                val uriA = DjRemix.mainUri()
                analysisJobA = djScope().launch {
                    val a = withContext(Dispatchers.IO) {
                        DjAnalysisCache.analyzeCached(mainId, uriA, emptyMap())
                    }
                    if (pendingAId == mainId && DjRemix.mainSongId() == mainId) {
                        analysisA = a; analysisAFlow.value = a
                        analysisAForId = mainId
                        applyReading()
                    }
                }
            }
            val songB = DjRemix.state.value.song
            if (songB == null) {
                if (analysisBForId != null || pendingBId != null) resetAnalysisB(null)
                continue
            }
            val uriB = DjRemix.streamUri
            val genB = DjRemix.generation
            if ((songB.videoId != analysisBForId && songB.videoId != pendingBId) ||
                (uriB != null && (uriB != analysedUriB || genB != analysedGenB))
            ) {
                // New deck-B song (or same song reloaded): reset
                // before analysing so nothing reads the old song's
                // BPM/drop/outro as this one's.
                val headers = DjRemix.streamHeaders
                resetAnalysisB(songB.videoId)
                analysedUriB = uriB; analysedGenB = genB
                if (uriB != null) {
                    analysisJobB = djScope().launch {
                        val b = withContext(Dispatchers.IO) {
                            DjAnalysisCache.analyzeCached(songB.videoId, uriB, headers)
                        }
                        if (pendingBId == songB.videoId &&
                            DjRemix.state.value.song?.videoId == songB.videoId &&
                            DjRemix.generation == genB
                        ) {
                            analysisB = b; analysisBFlow.value = b
                            analysisBForId = songB.videoId
                            applyReading()
                            refreshPlan()
                        }
                    }
                }
            }
            val b = analysisB ?: continue
            if (analysisBForId != songB.videoId) continue
            if (!DjRemix.state.value.playing) continue
            // While START DJ / AI Remix performs, the watcher only
            // analyses — two drivers on one crossfader fought.
            if (_session.value.running || _session.value.remixing) continue
            val pos = DjRemix.positionMs()
            // Drop moment: scratch B in, ride the fader toward B,
            // filter (bass) swap during the ride, then settle centre.
            if (b.dropMs > 0 && dropDoneGen != genB &&
                pos in (b.dropMs - 1_200)..(b.dropMs + 2_000)
            ) {
                dropDoneGen = genB
                launchRide {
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
                    if (_session.value.effectsEnabled) {
                        val plan = _plan.value
                        val sweep = launchRide {
                            for (i in 0..10) {
                                if (!_session.value.effectsEnabled) break
                                DjRemix.setFilter(i / 10f * 0.6f); delay(160)
                            }
                            for (i in 10 downTo 0) {
                                if (!_session.value.effectsEnabled) break
                                DjRemix.setFilter(i / 10f * 0.6f); delay(160)
                            }
                            if (_session.value.effectsEnabled) {
                                DjRemix.setFilter(plan.filter)
                            }
                        }
                        crossfaderRide(0.55f, beatRideMs())
                        sweep.join()
                    } else {
                        crossfaderRide(0.55f, beatRideMs())
                    }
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
            if (outroAt > 0 && outroDoneGen != genB && pos >= outroAt) {
                outroDoneGen = genB
                launchRide {
                    if (_session.value.effectsEnabled) DjRemix.setEcho(0.55f)
                    crossfaderRide(-0.7f, beatRideMs() * 2)
                    if (_session.value.effectsEnabled) {
                        DjRemix.setEcho(_plan.value.echo)
                    }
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
        // START DJ / AI Remix already performs its transitions;
        // the Automix watcher must not ride/scratch over it.
        if (_session.value.running || _session.value.remixing) return
        val plan = _plan.value
        launchRide {
            // The switch: backspin gesture on the outgoing deck,
            // echo/filter tail, one scratch on the incoming deck —
            // at the transition, nowhere else. Toggles respected.
            if (_session.value.scratchEnabled) emit(0, GestureKind.BACKSPIN)
            if (_session.value.effectsEnabled) {
                DjRemix.setEcho(plan.echo)
                DjRemix.setFilter(plan.filter)
                DjRemix.setReverb(plan.reverb)
            }
            if (DjRemix.state.value.song != null) {
                if (_session.value.scratchEnabled) {
                    scratchBurst(deck = 1, millis = 800)
                }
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
                b?.dropMs != null && b.dropMs > 0 &&
                    _session.value.scratchEnabled -> "Scratch"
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
        // No model call while Smart DJ is off (e.g. personality
        // tapped after STOP), and a newer refresh replaces the old
        // job instead of stacking detached ones.
        if (watchJob?.isActive != true &&
            sessionJob?.isActive != true && remixJob?.isActive != true
        ) return
        planJob?.cancel()
        planJob = djScope().launch {
            val ai = withTimeoutOrNull(12_000) { askFreeModels() }
            if (ai != null) {
                _plan.value = if (!_session.value.scratchEnabled &&
                    ai.move == "Scratch"
                ) ai.copy(move = "Crossfade") else ai
            }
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
