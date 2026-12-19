package com.bocchi.player.desktop

import androidx.compose.runtime.Composable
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
    override fun rememberAudioOutputs(): List<AudioOutputDevice> =
        listOf(AudioOutputDevice(id = 0, name = "Speakers", kind = AudioOutputKind.OTHER, isActive = true))

    @Composable
    override fun rememberOutputPicker(onOpen: () -> Unit): () -> Unit = onOpen

    override fun selectAudioOutput(id: Int?) = Unit

    override val outputFormat: StateFlow<OutputFormatUi> = MutableStateFlow(OutputFormatUi())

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
    override fun SoundSheet(onDismiss: () -> Unit) = Unit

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
class DesktopSettings {
    private val prefs: Preferences = Preferences.userRoot().node("bocchi-desktop/settings")

    private fun bool(key: String, default: Boolean) =
        MutableStateFlow(prefs.getBoolean(key, default))

    private fun int(key: String, default: Int) = MutableStateFlow(prefs.getInt(key, default))

    private fun string(key: String, default: String) = MutableStateFlow(prefs.getString(key, default) ?: default)

    private fun <T> writeBool(key: String, flow: MutableStateFlow<Boolean>, value: Boolean) {
        flow.value = value
        prefs.putBoolean(key, value)
    }

    val animatedCanvas = bool("animated_canvas", true)
    val audioQualityCellular = MutableStateFlow(AudioQuality.LOSSLESS)
    val audioQualityWifi = MutableStateFlow(AudioQuality.LOSSLESS)
    val canvasOverCellular = bool("canvas_over_cellular", false)
    val fullBleedArtwork = bool("full_bleed_artwork", true)
    val showTotalDuration = bool("show_total_duration", false)
    val hideSongStatus = bool("hide_song_status", false)
    val hideLyricsPreview = bool("hide_lyrics_preview", false)
    val showQueueHistory = bool("show_queue_history", true)
    val hideVolumeBar = bool("hide_volume_bar", false)
    val hideStatusBar = MutableStateFlow(false)
    val lastPlayerScreen = MutableStateFlow(LastPlayerScreen.MAIN)
    val playerTheme = MutableStateFlow(PlayerTheme.DEFAULT)
    val lyricsBlur = bool("lyrics_blur", true)
    val lyricsOffsetMs = int("lyrics_offset_ms", 0)
    val lyricsLeadMs = int("lyrics_lead_ms", 120)
    val lyricsSourceOrder = MutableStateFlow(LyricsSource.entries.toList())
    val meteredConnection = MutableStateFlow<Boolean?>(null)
    val streamCeilingOverride = MutableStateFlow<AudioQuality?>(null)
    val preferUsbDac = MutableStateFlow(false)
    val disableSpotifyCanvas = bool("disable_spotify_canvas", false)
    val prioritizeSpotifyCanvas = bool("prioritize_spotify_canvas", false)
    val reduceAnimation = bool("reduce_animation", false)
    val reduceDynamicBlur = bool("reduce_dynamic_blur", false)
    val disableBlendEffects = bool("disable_blend_effects", false)
    val showNerdStats = bool("show_nerd_stats", false)
    val showBestPart = bool("show_best_part", true)
    val showListenTogetherButton = bool("show_listen_together_button", true)
    val smartAnalysis = MutableStateFlow(SmartAnalysis())
    val automixDetail = MutableStateFlow<String?>(null)
    val smartFadeEnabled = bool("smart_fade_enabled", true)
    val smartMixInProgress = MutableStateFlow(false)
    val smartMixBlend = MutableStateFlow<MixBlend?>(null)
    val smartMixView = MutableStateFlow<MixTransitionView?>(null)
    val smartMixProgress = MutableStateFlow(0f)
    val smartMixPreview = MutableStateFlow<MixTransitionView?>(null)
    val smartTransitionWindow = MutableStateFlow<TransitionWindow?>(null)
    val spotifyCanvasAutoHide = bool("spotify_canvas_auto_hide", true)
    val syncedLyrics = bool("synced_lyrics", true)
    val translationLanguage = string("translation_language", "ar")
    val versionAlignmentInProgress = MutableStateFlow(false)
    val eightDMode = int("eight_d_mode", -1)

    fun setLastPlayerScreen(value: LastPlayerScreen) {
        lastPlayerScreen.value = value
    }

    fun setLyricsOffsetMs(value: Int) {
        lyricsOffsetMs.value = value
        prefs.putInt("lyrics_offset_ms", value)
    }

    fun setLyricsLeadMs(value: Int) {
        lyricsLeadMs.value = value
        prefs.putInt("lyrics_lead_ms", value)
    }

    fun setEightDMode(value: Int) {
        eightDMode.value = value
        prefs.putInt("eight_d_mode", value)
    }

    fun setMixViewOpen(open: Boolean) = Unit

    fun setAnimatedCanvas(value: Boolean) = writeBool("animated_canvas", animatedCanvas, value)
    fun setFullBleedArtwork(value: Boolean) = writeBool("full_bleed_artwork", fullBleedArtwork, value)
    fun setReduceDynamicBlur(value: Boolean) = writeBool("reduce_dynamic_blur", reduceDynamicBlur, value)
}
