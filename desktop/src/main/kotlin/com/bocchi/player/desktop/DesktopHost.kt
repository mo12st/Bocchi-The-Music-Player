package com.bocchi.player.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import javax.sound.sampled.AudioSystem
import androidx.compose.ui.Modifier
import com.bocchi.player.data.canvas.CanvasArtwork
import com.bocchi.player.data.lyrics.LyricLine
import com.bocchi.player.data.lyrics.LyricsSource
import com.bocchi.player.data.model.Song
import com.bocchi.player.data.settings.AudioQuality
import com.bocchi.player.data.settings.LastPlayerScreen
import com.bocchi.player.data.settings.MixBlend
import com.bocchi.player.data.settings.MixTransitionView
import com.bocchi.player.data.settings.PlayerTheme
import com.bocchi.player.data.settings.SmartAnalysis
import com.bocchi.player.data.settings.TransitionWindow
import com.bocchi.player.ui.player.AudioOutputDevice
import com.bocchi.player.ui.player.AudioOutputKind
import com.bocchi.player.ui.player.LyricsRomanizationResult
import com.bocchi.player.ui.player.LyricsTranslationResult
import com.bocchi.player.ui.player.OutputFormatUi
import com.bocchi.player.ui.player.PartyUi
import com.bocchi.player.ui.player.PlayerHost
import com.bocchi.player.ui.player.PlayerSettingsSource
import com.bocchi.player.ui.player.SystemVolume
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import java.util.prefs.Preferences

/**
 * The desktop's answers to everything the player asks its host.
 *
 * The player itself — layout, gestures, the lyric sheet, the queue — is the
 * phone's own code from :sharedUi. This class only supplies what differs on a
 * computer: where settings are kept, what an audio output is, and the several
 * things a desktop has no answer for at all (no Canvas decoder, no Cast, no
 * watch), which are answered honestly rather than faked.
 */
class DesktopHost(
    val engine: AudioEngine,
    private val settingsStore: DesktopSettings,
    /** Called when the player asks for the sound controls, which live in settings here. */
    private val onSound: () -> Unit = {},
) : PlayerHost {

    override val settings: PlayerSettingsSource get() = settingsStore

    // ── Artwork ─────────────────────────────────────────────────────────────

    override fun cachedCanvas(song: Song): CanvasArtwork? = null

    override suspend fun canvasFor(song: Song): CanvasArtwork? = null

    @Composable
    override fun CanvasVideo(spec: com.bocchi.player.ui.player.CanvasVideoSpec, modifier: Modifier) = Unit

    @Composable
    override fun rememberRemoteArtworkUrl(song: Song?): String? = song?.thumbnailUrl

    // ── Output ──────────────────────────────────────────────────────────────

    override val volume: SystemVolume = DesktopVolume(engine)

    @Composable
    override fun rememberAudioOutputs(): List<AudioOutputDevice> {
        // Every output on the machine that can actually play a line, named the
        // way the system names it. The chosen one is the one the engine is
        // playing through, not a made-up "current".
        val chosen = engine.outputMixer()
        return remember(chosen) {
            outputs()
                .mapIndexed { index, mixer ->
                    AudioOutputDevice(
                        id = index,
                        name = mixer.mixerInfo.name,
                        kind = AudioOutputKind.OTHER,
                        isActive = mixer === chosen ||
                            (chosen == null && index == 0),
                    )
                }
        }
    }

    @Composable
    override fun rememberOutputPicker(onOpen: () -> Unit): () -> Unit = onOpen

    override fun selectAudioOutput(id: Int?) {
        val all = outputs()
        engine.setOutput(id?.let { all.getOrNull(it) })
    }

    /** The machine's mixers that can play a stereo line, in the system's order. */
    private fun outputs(): List<javax.sound.sampled.Mixer> = runCatching {
        val format = javax.sound.sampled.AudioFormat(44_100f, 16, 2, true, false)
        val info = javax.sound.sampled.DataLine.Info(
            javax.sound.sampled.SourceDataLine::class.java,
            format,
        )
        (0 until AudioSystem.getMixerInfo().size).mapNotNull { index ->
            val mixer = runCatching { AudioSystem.getMixer(AudioSystem.getMixerInfo()[index]) }.getOrNull()
            if (mixer != null && mixer.isLineSupported(info)) mixer else null
        }
    }.getOrDefault(emptyList())

    /** Everything the host starts lives as long as the window does. */
    private val hostScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default,
    )

    /**
     * The format of the track that is playing, from the decoded samples. It is
     * never bit-perfect here: the samples go through the system's own mixer on
     * their way to the output, which is what makes a desktop player's output a
     * remix rather than the file. Saying so is better than a badge that claims
     * otherwise.
     */
    override val outputFormat: StateFlow<OutputFormatUi> = run {
        val state = MutableStateFlow(OutputFormatUi())
        hostScope.launch {
            engine.formatSummary.collect { summary ->
                state.value = OutputFormatUi(summary = summary, bitPerfect = false, dacLimited = false)
            }
        }
        state
    }

    // ── Listen Together ─────────────────────────────────────────────────────

    override val party: StateFlow<PartyUi> = MutableStateFlow(PartyUi())

    // ── Lyrics services ─────────────────────────────────────────────────────

    override suspend fun translateLyrics(
        trackId: String,
        lines: List<LyricLine>,
        targetLanguageTag: String,
    ): LyricsTranslationResult = LyricsTranslationResult.Unavailable

    override suspend fun romanizeLyrics(
        trackId: String,
        lines: List<LyricLine>,
        targetLanguageTag: String,
    ): LyricsRomanizationResult = LyricsRomanizationResult.Unavailable

    // ── Sheets and notices ──────────────────────────────────────────────────

    @Composable
    /**
     * The player's sound sheet is the phone's: the equalizer, 8D and balance it
     * gathers live in this window's settings page instead, in his own words, so
     * asking for them opens that page rather than a sheet drawn twice.
     */
    override fun SoundSheet(onDismiss: () -> Unit) {
        onDismiss()
        onSound()
    }

    override fun showMessage(message: String) {
        println("Bocchi: $message")
    }

    @Composable
    override fun AudioPipelineDialog(hazeState: HazeState, isPlaying: Boolean, onDismiss: () -> Unit) = Unit
}

/** The desktop's output level: the player's slider, applied straight to the line. */
class DesktopVolume(private val engine: AudioEngine) : SystemVolume {
    private val _level = MutableStateFlow(1f)
    override val level: StateFlow<Float> = _level

    override fun set(level: Float) {
        _level.value = level.coerceIn(0f, 1f)
        engine.setVolume(_level.value)
    }

    override fun refresh() = Unit
}

/**
 * The settings the player reads, kept in this machine's preference store.
 *
 * The keys are the phone's own preference names, so a value read here means
 * the same thing it means there, and the defaults are the phone's defaults
 * rather than fresh guesses.
 */
class DesktopSettings : PlayerSettingsSource {
    private val prefs: Preferences = Preferences.userRoot().node("bocchi-desktop/settings")

    private fun bool(key: String, default: Boolean) =
        MutableStateFlow(prefs.getBoolean(key, default))

    private fun int(key: String, default: Int) = MutableStateFlow(prefs.getInt(key, default))

    private fun string(key: String, default: String) = MutableStateFlow(prefs.get(key, default) ?: default)

    private fun writeBool(key: String, flow: MutableStateFlow<Boolean>, value: Boolean) {
        flow.value = value
        prefs.putBoolean(key, value)
    }

    override val animatedCanvas = bool("animated_canvas", true)
    override val audioQualityCellular = MutableStateFlow(AudioQuality.LOSSLESS)
    override val audioQualityWifi = MutableStateFlow(AudioQuality.LOSSLESS)
    override val canvasOverCellular = bool("canvas_over_cellular", false)
    override val fullBleedArtwork = bool("full_bleed_artwork", true)
    // Elapsed on the left and the track's length on the right, not a countdown
    // with a minus in front of it: the same preference the phone has, on by
    // default here because a desktop bar has the room for the total.
    override val showTotalDuration = bool("show_total_duration", true)
    override val hideSongStatus = bool("hide_song_status", false)
    override val hideLyricsPreview = bool("hide_lyrics_preview", false)
    override val showQueueHistory = bool("show_queue_history", true)
    override val hideVolumeBar = bool("hide_volume_bar", false)
    override val hideStatusBar = MutableStateFlow(false)
    override val lastPlayerScreen = MutableStateFlow(LastPlayerScreen.MAIN)
    override val playerTheme = MutableStateFlow(PlayerTheme.DEFAULT)
    override val lyricsBlur = bool("lyrics_blur", true)
    override val lyricsOffsetMs = int("lyrics_offset_ms", 0)
    override val lyricsLeadMs = int("lyrics_lead_ms", 120)
    override val lyricsSourceOrder = MutableStateFlow(LyricsSource.entries.toList())
    override val meteredConnection = MutableStateFlow<Boolean?>(null)
    override val streamCeilingOverride = MutableStateFlow<AudioQuality?>(null)
    override val preferUsbDac = MutableStateFlow(false)
    override val disableSpotifyCanvas = bool("disable_spotify_canvas", false)
    override val prioritizeSpotifyCanvas = bool("prioritize_spotify_canvas", false)
    // A capture rig has no GPU and no patience: the env switch lets a headless
    // run ask for the resting state instead of waiting out the entry animation.
    override val reduceAnimation = MutableStateFlow(
        System.getenv("BOCCHI_REDUCE_ANIMATION") == "1" || prefs.getBoolean("reduce_animation", false)
    )
    override val reduceDynamicBlur = bool("reduce_dynamic_blur", false)
    override val disableBlendEffects = bool("disable_blend_effects", false)
    override val showNerdStats = bool("show_nerd_stats", false)
    override val showBestPart = bool("show_best_part", true)
    override val showListenTogetherButton = bool("show_listen_together_button", true)
    override val smartAnalysis = MutableStateFlow(SmartAnalysis())
    override val automixDetail = MutableStateFlow<String?>(null)
    override val smartFadeEnabled = bool("smart_fade_enabled", true)
    override val smartMixInProgress = MutableStateFlow(false)
    override val smartMixBlend = MutableStateFlow<MixBlend?>(null)
    override val smartMixView = MutableStateFlow<MixTransitionView?>(null)
    override val smartMixProgress = MutableStateFlow(0f)
    override val smartMixPreview = MutableStateFlow<MixTransitionView?>(null)
    override val smartTransitionWindow = MutableStateFlow<TransitionWindow?>(null)
    override val spotifyCanvasAutoHide = bool("spotify_canvas_auto_hide", true)
    override val syncedLyrics = bool("synced_lyrics", true)
    override val translationLanguage = string("translation_language", "ar")
    override val versionAlignmentInProgress = MutableStateFlow(false)
    override val eightDMode = int("eight_d_mode", -1)

    override fun setLastPlayerScreen(value: LastPlayerScreen) {
        lastPlayerScreen.value = value
    }

    override fun setLyricsOffsetMs(value: Int) {
        lyricsOffsetMs.value = value
        prefs.putInt("lyrics_offset_ms", value)
    }

    override fun setLyricsLeadMs(value: Int) {
        lyricsLeadMs.value = value
        prefs.putInt("lyrics_lead_ms", value)
    }

    override fun setEightDMode(value: Int) {
        eightDMode.value = value
        prefs.putInt("eight_d_mode", value)
    }

    override fun setMixViewOpen(open: Boolean) = Unit

    fun setAnimatedCanvas(value: Boolean) = writeBool("animated_canvas", animatedCanvas, value)
    fun setFullBleedArtwork(value: Boolean) = writeBool("full_bleed_artwork", fullBleedArtwork, value)
    fun setReduceDynamicBlur(value: Boolean) = writeBool("reduce_dynamic_blur", reduceDynamicBlur, value)
}
