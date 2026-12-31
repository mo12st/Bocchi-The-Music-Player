package com.bocchi.player.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.bocchi.player.data.settings.AppSettings
import com.bocchi.player.data.Http
import com.bocchi.player.data.innertube.StreamResolver
import com.bocchi.player.data.model.Song
import com.bocchi.player.data.model.durationMillis
import com.bocchi.player.data.model.isUnresolvedSpotify
import com.bocchi.player.data.spotify.SpotifyImporter
import com.bocchi.player.data.spotify.SpotifyTrack
import com.bocchi.player.data.sources.SourceRegistry
import com.bocchi.player.data.sources.SourceResolver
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
import kotlin.math.cos
import kotlin.math.sin

/**
 * DJ Remix: a second song playing ON TOP of the one already playing, like a
 * remix/mashup — not Automix, which only blends the end of one track into
 * the start of the next.
 *
 * The main player is never touched: this owns a separate, focus-less
 * ExoPlayer, so starting/stopping a remix cannot pause, seek or re-queue
 * what is playing. The second track resolves through the same resolvers
 * the main player uses (local file, source catalogue, or YouTube).
 */
object DjRemix {

    data class State(
        val song: Song? = null,
        val loading: Boolean = false,
        val playing: Boolean = false,
        /** Deck B reached its end: song stays loaded, DJ page/mode stay. */
        val ended: Boolean = false,
        val error: String? = null,
        /** Second song's own volume, 0..1. */
        val volume: Float = 1f,
        /** Crossfader: -1 = main only, 0 = both, 1 = remix only. */
        val crossfade: Float = 0f,
        /** Deck B tempo, 0.5..1.5 (1 = normal). */
        val tempo: Float = 1f,
        /** Deck B pitch, 0.5..1.5 (1 = normal), independent of tempo. */
        val pitch: Float = 1f,
        /** Deck B loops instead of ending. */
        val loop: Boolean = false,
        /** Deck B effects, 0..1 each. */
        val echo: Float = 0f,
        val filter: Float = 0f,
        val reverb: Float = 0f,
        val highPass: Float = 0f,
        val flanger: Float = 0f,
        val beatRepeat: Float = 0f,
        /** Centre/vocals and side/music gains, 0..1 (1 = full). */
        val vocals: Float = 1f,
        val music: Float = 1f,
        /** Deck A own volume + vocals/music, 0..1. */
        val volumeA: Float = 1f,
        val vocalsA: Float = 1f,
        val musicA: Float = 1f,
        /** Crossfader curve: false = smooth equal-power, true = cut. */
        val cutCurve: Boolean = false,
        /** 3-band EQ deck B: 0.5 flat, 0 kill, 1 boost. */
        val eqLow: Float = 0.5f, val eqMid: Float = 0.5f, val eqHigh: Float = 0.5f,
        /** Keylock: tempo moves keep pitch (off = vinyl pitch follows). */
        val keylock: Boolean = true,
        /** Slip: loop roll / cue work returns to where the song would be. */
        val slip: Boolean = true,
        /** Loop roll length in beats while held, 0 = off. */
        val loopRollBeats: Int = 0,
        /** Four hot cues on deck B, positions in ms, null = unset. */
        val cues: List<Long?> = listOf(null, null, null, null),
    ) {
        val active: Boolean get() = song != null
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /**
     * True while the full DJ mix player page is up. Adding a second
     * song raises it — the player becomes the mix page between the
     * two songs — and closing DJ drops it back to the normal player
     * of the song that was playing.
     */
    private val _mixPageOpen = MutableStateFlow(false)
    val mixPageOpen: StateFlow<Boolean> = _mixPageOpen.asStateFlow()

    fun openMixPage() { _mixPageOpen.value = true }
    fun closeMixPage() { _mixPageOpen.value = false }

    /** Main player's controller, kept so the crossfader (and Smart
     *  DJ's hand on it) can move deck A's volume from here. */
    private var mainController: MediaController? = null

    /** MediaController is main-looper only; off-main callers get nothing. */
    private fun main(): MediaController? =
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) mainController else null
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private fun onMain(block: (MediaController) -> Unit) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            mainController?.let(block)
        } else mainHandler.post { mainController?.let(block) }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var player: ExoPlayer? = null
    private var loadJob: Job? = null
    private var blendJob: Job? = null
    private var appContext: Context? = null
    /** Deck B ended before the main controller connected: restore
     *  deck A's volume/tempo as soon as it does. */
    private var pendingRestoreMain = false
    /** Resolved deck-B stream, for decoding the scratch PCM window. */
    @Volatile var streamUri: String? = null
        private set
    @Volatile var streamHeaders: Map<String, String> = emptyMap()
        private set
    private val fx = DjFxProcessor()
    /** Original deck-B stream (stem mixes swap the item, this stays). */
    @Volatile private var originalUrl: String? = null
    @Volatile private var stemMixActive = false
    private var stemJob: Job? = null
    private var renderJob: Job? = null

    /**
     * Bumped on every start/stop. A resolve that finishes late checks it:
     * without it, restarting the same song let the first load build a
     * second player that nothing owned — deck B kept playing after stop
     * because only the newest player was released.
     */
    var generation = 0
        private set

    /** Starts [song] from its beginning, on top of whatever is playing. */
    fun start(context: Context, song: Song) {
        val keep = _state.value
        val pageWasOpen = _mixPageOpen.value
        stop()
        _mixPageOpen.value = pageWasOpen
        val gen = ++generation
        val appContext = context.applicationContext
        this.appContext = appContext
        pendingRestoreMain = false
        connectMain(appContext)
        _state.value = State(
            song = song, loading = true, volume = keep.volume,
            crossfade = keep.crossfade, tempo = keep.tempo,
            pitch = keep.pitch, loop = keep.loop,
            echo = keep.echo, filter = keep.filter, reverb = keep.reverb,
            highPass = keep.highPass, flanger = keep.flanger,
            beatRepeat = keep.beatRepeat, vocals = keep.vocals, music = keep.music,
            cutCurve = keep.cutCurve, eqLow = keep.eqLow, eqMid = keep.eqMid,
            eqHigh = keep.eqHigh, keylock = keep.keylock, slip = keep.slip,
        )
        loadJob = scope.launch {
            // Resolve AND player build/setup inside runCatching: a
            // build failure used to escape the coroutine and crash,
            // instead of landing in the deck's error state.
            runCatching {
                val (url, headers) = resolve(song)
                if (gen != generation) return@runCatching
                streamUri = url
                streamHeaders = headers
                fx.filterAmount = _state.value.filter
                fx.echoAmount = _state.value.echo
                fx.reverbAmount = _state.value.reverb
                fx.highPassAmount = _state.value.highPass
                fx.flangerAmount = _state.value.flanger
                fx.beatRepeatAmount = _state.value.beatRepeat
                fx.vocalsGain = _state.value.vocals
                fx.musicGain = _state.value.music
                fx.eqLow = _state.value.eqLow; fx.eqMid = _state.value.eqMid; fx.eqHigh = _state.value.eqHigh
                val exo = ExoPlayer.Builder(appContext)
                    .setRenderersFactory(object : DefaultRenderersFactory(appContext) {
                        override fun buildAudioSink(
                            context: Context,
                            enableFloatOutput: Boolean,
                            enableAudioTrackPlaybackParams: Boolean,
                        ): AudioSink = DefaultAudioSink.Builder(context)
                            .setEnableFloatOutput(enableFloatOutput)
                            .setEnableAudioTrackPlaybackParams(
                                enableAudioTrackPlaybackParams || enableFloatOutput,
                            )
                            .setAudioProcessorChain(
                                DefaultAudioSink.DefaultAudioProcessorChain(
                                    fx,
                                    SonicAudioProcessor(),
                                ),
                            )
                            .build()
                    })
                    .setMediaSourceFactory(
                        DefaultMediaSourceFactory(
                            DefaultDataSource.Factory(
                                appContext,
                                OkHttpDataSource.Factory(Http.client)
                                    .setDefaultRequestProperties(headers),
                            ),
                        ),
                    )
                    // No audio focus: the main player owns it, and asking
                    // here would pause the song being remixed over.
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(C.USAGE_MEDIA)
                            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                            .build(),
                        /* handleAudioFocus = */ false,
                    )
                    .setWakeMode(C.WAKE_MODE_LOCAL)
                    .build()
                try {
                    if (gen != generation) {
                        exo.release()
                        return@runCatching
                    }
                    player = exo
                    exo.addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(state: Int) {
                            if (state == Player.STATE_ENDED && player === exo) {
                                // Deck B ended: deck A gets its full
                                // volume and normal tempo back — the
                                // crossfader share must not leave the
                                // main song ducked/silent or bent.
                                // But DJ mode/page STAY: when both
                                // songs finish it just stops, it does
                                // not throw the user out of DJ. The
                                // song stays loaded (play restarts it);
                                // only the explicit X/toggle exits.
                                blendJob?.cancel(); blendJob = null
                                _state.value = _state.value.copy(
                                    playing = false, loading = false, ended = true,
                                )
                                restoreMain()
                            }
                        }

                        override fun onIsPlayingChanged(isPlaying: Boolean) {
                            if (player === exo) {
                                _state.value = _state.value.copy(playing = isPlaying)
                            }
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            if (player !== exo) return
                            _state.value = _state.value.copy(
                                loading = false,
                                playing = false,
                                error = error.message ?: "Remix failed to play",
                            )
                            // A silent deck B must not leave A ducked.
                            restoreMain()
                        }
                    })
                    exo.setMediaItem(
                        MediaItem.Builder().setMediaId(song.videoId).setUri(url).build(),
                    )
                    exo.volume = 0f
                    exo.playbackParameters = PlaybackParameters(
                        _state.value.tempo, effectivePitch(_state.value.tempo),
                    )
                    exo.repeatMode = if (_state.value.loop) {
                        Player.REPEAT_MODE_ONE
                    } else {
                        Player.REPEAT_MODE_OFF
                    }
                    exo.prepare()
                    exo.play()
                } catch (e: Throwable) {
                    if (player === exo) player = null
                    runCatching { exo.release() }
                    throw e
                }
                if (gen != generation) return@runCatching
                _state.value = _state.value.copy(loading = false, playing = true)
                blendIn(exo)
                originalUrl = url; stemMixActive = false
                // Real stem separation in the background (UMX model):
                // Vocals/Music sliders become true stems when ready;
                // until then centre/side covers, honestly labelled.
                stemJob?.cancel()
                stemJob = scope.launch(Dispatchers.IO) {
                    val ok = DjStems.separate(appContext, url, headers)
                    if (ok && gen == generation) {
                        withContext(Dispatchers.Main) {
                            fx.vocalsGain = 1f; fx.musicGain = 1f
                            if (_state.value.vocals != 1f || _state.value.music != 1f)
                                scheduleStemRender()
                        }
                    }
                }
            }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (gen == generation) {
                    _state.value = _state.value.copy(
                        loading = false,
                        playing = false,
                        error = e.message ?: "Could not load that song",
                    )
                    restoreMain()
                }
            }
        }
    }

    /** Deck A back to full volume and normal speed. */
    private fun restoreMain() {
        pendingRestoreMain = true
        onMain {
            it.volume = 1f
            it.playbackParameters = PlaybackParameters.DEFAULT
            pendingRestoreMain = false
        }
        if (mainController == null) appContext?.let { connectMain(it) }
    }

    /** Resolve a song stream for background pre-analysis. */
    suspend fun resolveForAnalysis(song: Song) = resolve(song)

    private suspend fun resolve(song: Song): Pair<String, Map<String, String>> =
        withContext(Dispatchers.IO) {
            song.localUri?.takeIf { it.isNotBlank() }?.let { return@withContext it to emptyMap() }
            if (song.videoId.startsWith("content://") || song.videoId.startsWith("file://")) {
                return@withContext song.videoId to emptyMap()
            }
            SourceRegistry.parseTrackKey(song.videoId)?.let { (configId, trackId) ->
                val stream = SourceResolver.resolve(
                    Uri.parse(SourceRegistry.trackUri(configId, trackId).toString()),
                ) ?: error("That song could not be loaded")
                return@withContext stream.url to stream.headers
            }
            // A Spotify row still waiting on its YouTube match carries
            // an sp:/sp-miss: id — match it first, never build a
            // youtube.com/watch?v=sp:... URL out of it.
            val videoId = if (song.isUnresolvedSpotify) {
                val matched = SpotifyImporter.matchTrack(
                    SpotifyTrack(
                        id = song.videoId.substringAfter(':'),
                        title = song.title, artist = song.artist,
                        album = song.albumName,
                        durationMs = song.durationMillis().toInt(),
                        imageUrl = song.thumbnailUrl,
                    ),
                ) ?: error("That song could not be found")
                matched.videoId
            } else song.videoId
            val url = StreamResolver.resolve(videoId)
            url to StreamResolver.mediaHeadersFor(url)
        }

    fun setVolume(volume: Float) {
        _state.value = _state.value.copy(volume = volume.coerceIn(0f, 1f))
        player?.volume = effectiveVolume()
    }

    /** Returns the main player's share; also applies it to deck A. */
    fun setCrossfade(crossfade: Float): Float {
        _state.value = _state.value.copy(crossfade = crossfade.coerceIn(-1f, 1f))
        player?.volume = effectiveVolume()
        onMain { it.volume = mainShare() }
        return mainShare()
    }

    private fun connectMain(appContext: Context) {
        this.appContext = appContext
        if (mainController != null) return
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        val future = MediaController.Builder(appContext, token).setApplicationLooper(android.os.Looper.getMainLooper()).buildAsync()
        future.addListener(
            {
                runCatching {
                    mainController = future.get()
                    when {
                        pendingRestoreMain -> restoreMain()
                        _state.value.song != null ->
                            onMain { it.volume = mainShare() }
                    }
                }
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }

    fun setCutCurve(cut: Boolean) {
        _state.value = _state.value.copy(cutCurve = cut)
        player?.volume = effectiveVolume()
        onMain { it.volume = mainShare() }
    }

    /**
     * Crossfader shares. Smooth: equal-power, middle not quieter
     * than the ends. Cut: each deck stays full until the fader is
     * nearly across, then drops fast — for scratch cutting.
     */
    fun mainShare(): Float {
        val x = _state.value.crossfade
        val share = if (_state.value.cutCurve) {
            if (x < 0.8f) 1f else (1f - (x - 0.8f) / 0.2f).coerceIn(0f, 1f)
        } else {
            cos((x + 1f) / 2f * (Math.PI / 2)).toFloat().coerceIn(0f, 1f)
        }
        return maxOf(share * _state.value.volumeA, DjCue.floorFor(deckIsB = false))
    }

    private fun remixShare(): Float {
        val x = _state.value.crossfade
        return if (_state.value.cutCurve) {
            if (x > -0.8f) 1f else (1f - (-0.8f - x) / 0.2f).coerceIn(0f, 1f)
        } else {
            sin((x + 1f) / 2f * (Math.PI / 2)).toFloat().coerceIn(0f, 1f)
        }
    }

    private fun effectiveVolume(): Float =
        maxOf(
            (_state.value.volume * remixShare() / 0.7071f).coerceIn(0f, 1f),
            // Split cue: deck B stays audible in the cue ear even
            // with the crossfader fully on A.
            DjCue.floorFor(deckIsB = true),
        )

    /** Split-cue channel routing for deck B + volume refresh. */
    fun setCueGains(left: Float, right: Float) {
        fx.leftGain = left; fx.rightGain = right
        player?.volume = effectiveVolume()
        onMain { it.volume = mainShare() }
    }

    /**
     * [keepState] applies a momentary tempo (pitch bend, release
     * inertia ramp) without overwriting the deck's set tempo.
     */
    fun setTempo(tempo: Float, keepState: Boolean = false) {
        if (!keepState) {
            _state.value = _state.value.copy(tempo = tempo.coerceIn(0.5f, 1.5f))
        }
        player?.playbackParameters = PlaybackParameters(
            tempo.coerceIn(0.5f, 1.5f), effectivePitch(tempo.coerceIn(0.5f, 1.5f)),
        )
    }

    fun setPitch(pitch: Float) {
        _state.value = _state.value.copy(pitch = pitch.coerceIn(0.5f, 1.5f))
        applyParameters()
    }

    /** Keylock on: pitch stays set. Off: vinyl — pitch follows tempo. */
    private fun effectivePitch(tempo: Float): Float =
        if (_state.value.keylock) _state.value.pitch else tempo

    private fun applyParameters() {
        player?.playbackParameters = PlaybackParameters(
            _state.value.tempo, effectivePitch(_state.value.tempo),
        )
    }

    fun setKeylock(on: Boolean) {
        _state.value = _state.value.copy(keylock = on); applyParameters()
    }
    fun setSlip(on: Boolean) { _state.value = _state.value.copy(slip = on) }
    fun setEqLow(v: Float) { _state.value=_state.value.copy(eqLow=v.coerceIn(0f,1f)); fx.eqLow=_state.value.eqLow }
    fun setEqMid(v: Float) { _state.value=_state.value.copy(eqMid=v.coerceIn(0f,1f)); fx.eqMid=_state.value.eqMid }
    fun setEqHigh(v: Float) { _state.value=_state.value.copy(eqHigh=v.coerceIn(0f,1f)); fx.eqHigh=_state.value.eqHigh }

    /**
     * Pro SYNC: tempo-match B to A from analysed BPM (half/double
     * folded) AND phase-align B's beatgrid onto A's. Falls back to
     * plain tempo copy before analysis lands.
     */
    fun syncToMain(mainTempo: Float) {
        val a = SmartDj.analysisAFlow.value; val b = SmartDj.analysisBFlow.value
        if (a?.usable != true || b?.usable != true) { syncTempo(mainTempo); return }
        var ratio = (a.bpm / b.bpm).toFloat()
        if (ratio > 1.4f) ratio /= 2f
        if (ratio < 0.7f) ratio *= 2f
        setTempo(ratio.coerceIn(0.5f, 1.5f))
        val beat = a.beatMs.toLong().coerceAtLeast(1)
        val phaseA = Math.floorMod(mainPositionMs() - a.beatOffsetMs, beat)
        val phaseB = Math.floorMod(positionMs() - b.beatOffsetMs, beat)
        var shift = phaseA - phaseB
        if (shift > beat / 2) shift -= beat
        if (shift < -beat / 2) shift += beat
        if (kotlin.math.abs(shift) > 30) nudge(shift)
    }

    private var rollJob: Job? = null
    private var rollSlipPos = 0L
    private var rollStartWall = 0L

    /**
     * Loop roll (hold): a [beats]-beat slice repeats while the song
     * keeps running underneath (slip). Release drops back to where
     * the music got to — or stays in the loop if slip is off.
     */
    fun startLoopRoll(beats: Int) {
        val exo = player ?: return
        stopLoopRoll(returnToSlip = false)
        val beatMs = SmartDj.analysisBFlow.value?.beatMs?.takeIf { it > 0 } ?: 500.0
        val segStart = exo.currentPosition
        val segLen = (beatMs * beats).toLong().coerceAtLeast(100)
        rollSlipPos = segStart; rollStartWall = System.currentTimeMillis()
        _state.value = _state.value.copy(loopRollBeats = beats)
        rollJob = scope.launch {
            while (true) {
                val p = player ?: break
                if (p.currentPosition >= segStart + segLen) p.seekTo(segStart)
                delay(25)
            }
        }
    }

    fun stopLoopRoll(returnToSlip: Boolean = true) {
        val wasRolling = rollJob != null
        rollJob?.cancel(); rollJob = null
        if (_state.value.loopRollBeats != 0)
            _state.value = _state.value.copy(loopRollBeats = 0)
        if (wasRolling && returnToSlip && _state.value.slip) {
            val elapsed = System.currentTimeMillis() - rollStartWall
            player?.seekTo(rollSlipPos + (elapsed * _state.value.tempo).toLong())
        }
    }

    fun setLoop(loop: Boolean) {
        _state.value = _state.value.copy(loop = loop)
        player?.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    /** Nudge deck B forward/back to line the beats up by ear. */
    fun nudge(millis: Long) {
        val exo = player ?: return
        exo.seekTo((exo.currentPosition + millis).coerceAtLeast(0L))
    }

    fun togglePlay() {
        val exo = player ?: return
        // playWhenReady, not isPlaying: pausing while buffering
        // leaves isPlaying false either way, and the state (which
        // Smart DJ's pause respect reads) must show the pause.
        if (exo.playWhenReady && !_state.value.ended) exo.pause() else {
            if (_state.value.ended || exo.playbackState == Player.STATE_ENDED) exo.seekTo(0)
            exo.play()
        }
        _state.value = _state.value.copy(playing = exo.playWhenReady, ended = false)
    }

    /** True while either deck is set to play (buffering counts). */
    fun eitherPlaying(): Boolean =
        (_state.value.playing && !_state.value.ended) ||
            main()?.playWhenReady == true

    /**
     * DJ mini-player transport: one button for the whole mix. If
     * either deck is playing, pause BOTH; otherwise resume BOTH
     * (an ended deck restarts from its top). The per-deck buttons
     * on the mix page stay individual. Returns the new state.
     */
    fun toggleBoth(): Boolean {
        val exo = player
        val controller = main()
        return if (eitherPlaying()) {
            exo?.pause()
            controller?.pause()
            _state.value = _state.value.copy(playing = false)
            false
        } else {
            if (controller?.playbackState == Player.STATE_ENDED) controller.seekTo(0)
            controller?.play()
            if (exo != null) {
                if (_state.value.ended || exo.playbackState == Player.STATE_ENDED) exo.seekTo(0)
                exo.play()
                _state.value = _state.value.copy(playing = true, ended = false)
            }
            true
        }
    }

    /** Back to the top of the remix song, for lining the two up again. */
    fun restart() {
        player?.seekTo(0)
        player?.play()
        _state.value = _state.value.copy(playing = true, ended = false)
    }

    fun setEcho(amount: Float) {
        _state.value = _state.value.copy(echo = amount.coerceIn(0f, 1f))
        fx.echoAmount = _state.value.echo
    }

    fun setFilter(amount: Float) {
        _state.value = _state.value.copy(filter = amount.coerceIn(0f, 1f))
        fx.filterAmount = _state.value.filter
    }

    fun setReverb(amount: Float) {
        _state.value = _state.value.copy(reverb = amount.coerceIn(0f, 1f))
        fx.reverbAmount = _state.value.reverb
    }

    fun setHighPass(amount: Float) {
        _state.value = _state.value.copy(highPass = amount.coerceIn(0f, 1f))
        fx.highPassAmount = _state.value.highPass
    }

    fun setFlanger(amount: Float) {
        _state.value = _state.value.copy(flanger = amount.coerceIn(0f, 1f))
        fx.flangerAmount = _state.value.flanger
    }

    fun setBeatRepeat(amount: Float) {
        _state.value = _state.value.copy(beatRepeat = amount.coerceIn(0f, 1f))
        fx.beatRepeatAmount = _state.value.beatRepeat
    }

    fun setVolumeA(volume: Float) {
        _state.value = _state.value.copy(volumeA = volume.coerceIn(0f, 1f))
        onMain { it.volume = mainShare() }
    }
    fun setVocalsA(amount: Float) {
        _state.value = _state.value.copy(vocalsA = amount.coerceIn(0f, 1f))
        DjDeckAFx.processor.vocalsGain = _state.value.vocalsA
    }
    fun setMusicA(amount: Float) {
        _state.value = _state.value.copy(musicA = amount.coerceIn(0f, 1f))
        DjDeckAFx.processor.musicGain = _state.value.musicA
    }

    fun setVocals(amount: Float) {
        _state.value = _state.value.copy(vocals = amount.coerceIn(0f, 1f))
        if (DjStems.ready) scheduleStemRender() else fx.vocalsGain = _state.value.vocals
    }

    fun setMusic(amount: Float) {
        _state.value = _state.value.copy(music = amount.coerceIn(0f, 1f))
        if (DjStems.ready) scheduleStemRender() else fx.musicGain = _state.value.music
    }

    /** Debounced: re-render voc*g+mus*g and swap deck B in place. */
    private fun scheduleStemRender() {
        renderJob?.cancel()
        val gen = generation
        renderJob = scope.launch {
            delay(350)
            val ctx = appContext ?: return@launch
            val v = _state.value.vocals; val m = _state.value.music
            if (v == 1f && m == 1f) {
                if (stemMixActive) originalUrl?.let { swapSource(it); stemMixActive = false }
                return@launch
            }
            val file = withContext(Dispatchers.IO) { DjStems.renderMix(ctx, v, m) }
            if (file != null && gen == generation) {
                swapSource(Uri.fromFile(file).toString())
                stemMixActive = true
            }
        }
    }

    /** Swap deck B's source keeping position, play state, tempo. */
    private fun swapSource(uri: String) {
        val exo = player ?: return
        val pos = exo.currentPosition
        val wasPlaying = exo.playWhenReady
        exo.setMediaItem(MediaItem.Builder().setUri(uri).build())
        exo.seekTo(pos)
        exo.volume = effectiveVolume()
        exo.playbackParameters = PlaybackParameters(
            _state.value.tempo, effectivePitch(_state.value.tempo))
        exo.repeatMode = if (_state.value.loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        exo.prepare()
        if (wasPlaying) exo.play() else exo.pause()
    }

    /** Reset every DJ control to defaults (sliders/toggles/FX/stems). */
    fun resetDefaults() {
        DjCue.reset()
        stopLoopRoll(returnToSlip = false)
        _state.value = _state.value.copy(
            volume = 1f, crossfade = 0f, tempo = 1f, pitch = 1f,
            loop = false, echo = 0f, filter = 0f, reverb = 0f,
            highPass = 0f, flanger = 0f, beatRepeat = 0f,
            vocals = 1f, music = 1f, volumeA = 1f, vocalsA = 1f, musicA = 1f, cutCurve = false,
            eqLow = 0.5f, eqMid = 0.5f, eqHigh = 0.5f,
            keylock = true, slip = true, loopRollBeats = 0,
            cues = listOf(null, null, null, null),
        )
        fx.filterAmount = 0f; fx.echoAmount = 0f; fx.reverbAmount = 0f
        fx.highPassAmount = 0f; fx.flangerAmount = 0f; fx.beatRepeatAmount = 0f
        fx.vocalsGain = 1f; fx.musicGain = 1f
        DjDeckAFx.processor.vocalsGain = 1f; DjDeckAFx.processor.musicGain = 1f
        fx.eqLow = 0.5f; fx.eqMid = 0.5f; fx.eqHigh = 0.5f
        player?.let { exo ->
            exo.volume = effectiveVolume()
            exo.playbackParameters = PlaybackParameters.DEFAULT
            exo.repeatMode = Player.REPEAT_MODE_OFF
        }
        onMain { it.volume = mainShare(); it.playbackParameters = PlaybackParameters.DEFAULT }
        if (stemMixActive) {
            stemMixActive = false
            originalUrl?.let { swapSource(it) }
        }
    }

    fun seekB(millis: Long) {
        val exo = player ?: return
        val dur = exo.duration.takeIf { it > 0 }
        val target = millis.coerceAtLeast(0L).let { if (dur != null) it.coerceAtMost(dur) else it }
        exo.seekTo(target)
        // Scrubbing back from the end revives the deck: it is no
        // longer "ended", so Play resumes from the scrubbed point
        // instead of restarting from the top.
        if (_state.value.ended && (dur == null || target < dur))
            _state.value = _state.value.copy(ended = false, playing = exo.playWhenReady)
    }
    fun playB() {
        if (_state.value.ended || player?.playbackState == Player.STATE_ENDED) player?.seekTo(0)
        player?.play(); _state.value = _state.value.copy(playing = true, ended = false)
    }
    fun pauseB() { player?.pause(); _state.value = _state.value.copy(playing = false) }

    /** Deck A transport for the autonomous session / phase nudge. */
    fun mainSeek(millis: Long) { onMain { it.seekTo(millis.coerceAtLeast(0L)) } }
    fun mainNudge(millis: Long) {
        onMain { it.seekTo((it.currentPosition + millis).coerceAtLeast(0L)) }
    }
    fun mainSetTempo(tempo: Float) {
        onMain { it.playbackParameters = PlaybackParameters(tempo.coerceIn(0.5f, 1.5f)) }
    }
    fun mainPlay() { onMain { it.play() } }
    fun mainPause() { onMain { it.pause() } }
    fun mainSongId(): String? = main()?.currentMediaItem?.mediaId
    fun mainTitle(): String? = main()?.mediaMetadata?.title?.toString()
    fun mainArtwork(): String? = main()?.mediaMetadata?.artworkUri?.toString()

    /** Queue songs after the current one, for autonomous selection. */
    fun upcomingQueue(): List<Pair<Int, Song>> {
        val controller = main() ?: return emptyList()
        val current = controller.currentMediaItemIndex
        return (0 until controller.mediaItemCount)
            .filter { it != current }
            .map { it to controller.getMediaItemAt(it).toSong() }
    }

    /** Make sure the main controller exists (session start). */
    fun ensureMain(context: Context) = connectMain(context.applicationContext)

    /** Long-press a cue pad to set it here; tap to jump back to it. */
    fun setCue(index: Int) {
        val exo = player ?: return
        // Quantized: snap to deck B's beatgrid when analysis knows it.
        var pos = exo.currentPosition
        val b = SmartDj.analysisBFlow.value
        if (b?.usable == true && b.beatMs > 0) {
            val beat = b.beatMs
            val n = Math.round((pos - b.beatOffsetMs) / beat)
            pos = (b.beatOffsetMs + n * beat).toLong().coerceAtLeast(0)
        }
        val cues = _state.value.cues.toMutableList()
        if (index in cues.indices) cues[index] = pos
        _state.value = _state.value.copy(cues = cues)
    }

    fun jumpCue(index: Int) {
        val at = _state.value.cues.getOrNull(index) ?: return
        // Quantized jump: land on deck A's next beat when known, so
        // the cue fires in time with the playing song, not mid-beat.
        val a = SmartDj.analysisAFlow.value
        if (a?.usable == true && a.beatMs > 0 && mainPlaying()) {
            val beat = a.beatMs.toLong().coerceAtLeast(1)
            val into = Math.floorMod(mainPositionMs() - a.beatOffsetMs, beat)
            val wait = beat - into
            if (wait in 40..beat) {
                scope.launch {
                    delay(wait)
                    player?.seekTo(at); player?.play()
                    _state.value = _state.value.copy(playing = true)
                }
                return
            }
        }
        player?.seekTo(at)
        player?.play()
        _state.value = _state.value.copy(playing = true)
    }

    /** Beat sync: deck B rides at deck A's tempo. */
    fun syncTempo(mainTempo: Float) = setTempo(mainTempo)

    private var scratchWasPlaying = false

    /**
     * Vinyl drag on deck B: the song KEEPS PLAYING. Scratch is an
     * overlay (real-song PCM) plus a rate bend from the hand — the
     * deck is never paused and never seeked, so release is seamless.
     */
    fun beginScratch() {
        scratchWasPlaying = player?.playWhenReady == true
    }

    fun scratchBy(millis: Long) {
        val exo = player ?: return
        exo.seekTo((exo.currentPosition + millis).coerceAtLeast(0L))
    }

    /**
     * Scratch by disc angle, real vinyl mapping: 33⅓ rpm means one
     * full turn (360°) is 1.8 seconds of music, forward or back,
     * as many turns as the hand makes.
     */
    fun scratchByAngle(degrees: Float) = scratchBy((degrees * 5f).toLong())

    fun endScratch() {
        // Nothing to resume: playback never stopped. If it was playing
        // it still is; if it was paused the scratch was overlay-only.
        _state.value = _state.value.copy(playing = player?.playWhenReady == true)
    }

    /**
     * Backspin: reverse real-song burst + rewind ~1.8 s (one turn),
     * playback keeps running underneath (slip-style), no pause.
     */
    fun backspin() {
        val exo = player ?: return
        scope.launch { DjScratchBuffer.playBurst(streamUri, streamHeaders, positionMs(), 700) }
        exo.seekTo((exo.currentPosition - 1800L).coerceAtLeast(0L))
    }

    /** Brake: speed ramps to a stop like power cut, then pauses. */
    fun brake() {
        val exo = player ?: return
        scope.launch {
            var speed = _state.value.tempo
            while (speed > 0.12f) {
                speed *= 0.82f
                exo.playbackParameters = PlaybackParameters(speed.coerceAtLeast(0.1f))
                delay(50)
            }
            exo.pause()
            _state.value = _state.value.copy(playing = false)
            applyParameters()
        }
    }

    fun positionMs(): Long = player?.currentPosition ?: 0L

    fun durationMs(): Long = player?.duration?.takeIf { it > 0 } ?: 0L

    /** Deck A facts for Smart DJ's analysis/planning. */
    fun mainUri(): String? =
        main()?.currentMediaItem?.localConfiguration?.uri?.toString()
    fun mainPositionMs(): Long = main()?.currentPosition ?: 0L
    fun mainDurationMs(): Long =
        main()?.duration?.takeIf { it > 0 } ?: 0L
    fun mainPlaying(): Boolean = main()?.isPlaying == true

    /**
     * Phase 1 queue sync: the track Smart DJ chose for deck B becomes
     * the main queue's actual next item, so UI "next", deck B and the
     * queue can never disagree.
     */
    fun syncQueueNext(songId: String): Boolean {
        val controller = main() ?: return false
        val current = controller.currentMediaItemIndex
        var found = -1
        for (i in 0 until controller.mediaItemCount) {
            if (controller.getMediaItemAt(i).mediaId == songId) { found = i; break }
        }
        if (found < 0 || found == current) return found == current
        val target = (current + 1).coerceAtMost(controller.mediaItemCount - 1)
        if (found != target) controller.moveMediaItem(found, target)
        return true
    }

    /**
     * Phase 1 atomic handoff: after the crossfade the main player
     * takes over deck B's track at deck B's position, deck B stops,
     * deck A volume/tempo restore. Exactly once per transition id
     * (DjHandoff claim); a second call is a no-op.
     */
    fun handoffToMain(transitionId: Long, songId: String): Boolean {
        if (!DjHandoff.claimHandoff(transitionId)) return false
        val controller = main()
        if (controller == null) { DjHandoff.fail(transitionId); return false }
        var index = -1
        for (i in 0 until controller.mediaItemCount) {
            if (controller.getMediaItemAt(i).mediaId == songId) { index = i; break }
        }
        if (index < 0) { DjHandoff.fail(transitionId); return false }
        val pos = positionMs()
        val wasPlaying = player?.playWhenReady == true
        controller.seekTo(index, pos)
        controller.volume = 1f
        controller.playbackParameters = PlaybackParameters.DEFAULT
        if (wasPlaying) controller.play()
        // Handoff is mid-session, not an exit: DJ page/mode stay up.
        stop(keepPage = true)
        return DjHandoff.completeHandoff(transitionId)
    }

    /**
     * The blend itself: deck B fades in over ~3.5s while deck A
     * ducks to its crossfader share, so the two songs actually mix
     * instead of B slamming in at full volume over A. Before this,
     * deck A's share was never applied on load at all — the fader
     * only moved A if the user dragged it after connecting.
     */
    private fun blendIn(exo: ExoPlayer) {
        blendJob?.cancel()
        blendJob = scope.launch {
            val fromA = main()?.volume ?: 1f
            val steps = 35
            for (i in 1..steps) {
                if (player !== exo) return@launch
                val t = i.toFloat() / steps
                val ease = t * t * (3 - 2 * t)
                exo.volume = effectiveVolume() * ease
                onMain { it.volume = fromA + (mainShare() - fromA) * ease }
                delay(100)
            }
            exo.volume = effectiveVolume()
            onMain { it.volume = mainShare() }
        }
    }

    fun stop(keepPage: Boolean = false) {
        generation++
        loadJob?.cancel()
        loadJob = null
        blendJob?.cancel()
        blendJob = null
        player?.stop()
        player?.release()
        player = null
        fx.filterAmount = 0f
        fx.echoAmount = 0f
        fx.reverbAmount = 0f
        fx.highPassAmount = 0f
        fx.flangerAmount = 0f
        fx.vocalsGain = 1f
        fx.musicGain = 1f
        fx.beatRepeatAmount = 0f
        fx.eqLow = 0.5f; fx.eqMid = 0.5f; fx.eqHigh = 0.5f
        fx.leftGain = 1f; fx.rightGain = 1f
        DjCue.reset()
        rollJob?.cancel(); rollJob = null
        stemJob?.cancel(); stemJob = null
        renderJob?.cancel(); renderJob = null
        stemMixActive = false; originalUrl = null
        DjStems.reset()
        if (!keepPage) _mixPageOpen.value = false
        streamUri = null
        streamHeaders = emptyMap()
        _state.value = State()
    }

    /**
     * The one way DJ Mode turns off, from every toggle: deck B stops and
     * deck A gets its full volume and normal speed back. The toggles in
     * Settings and the sound sheet used to only flip the setting, so
     * deck B kept playing over a crossfaded, tempo-shifted main song.
     */
    fun turnOff(context: Context) {
        // Every DJ-off toggle (Settings, sound sheet, mix page)
        // lands here: Smart DJ's session/remix/watcher/rides stop
        // too, not only deck B. Toggles that only flipped the
        // setting used to leave Smart DJ performing.
        SmartDj.setEnabled(false)
        // Persist OFF here, centrally: every off path (toggles, mix
        // page X) lands in turnOff, so no caller can stop the decks
        // and leave the persisted toggle ON behind it.
        AppSettings.setDjModeEnabled(false)
        AppSettings.setSmartDjEnabled(false)
        stop()
        val appContext = context.applicationContext
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        val future = MediaController.Builder(appContext, token).setApplicationLooper(android.os.Looper.getMainLooper()).buildAsync()
        future.addListener(
            {
                runCatching {
                    val controller = future.get()
                    controller.volume = 1f
                    controller.playbackParameters = PlaybackParameters.DEFAULT
                }
                MediaController.releaseFuture(future)
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }
}
