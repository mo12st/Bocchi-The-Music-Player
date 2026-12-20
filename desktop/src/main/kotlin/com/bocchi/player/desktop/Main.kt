package com.bocchi.player.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.bocchi.player.data.model.LikeStatus
import com.bocchi.player.data.model.Song
import com.bocchi.player.playback.PlaybackPosition
import com.bocchi.player.ui.player.NowPlayingScreen
import com.bocchi.player.ui.player.PlayerPlatform
import com.bocchi.player.ui.player.RepeatModes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The desktop app.
 *
 * The player on screen is the phone's own: `NowPlayingScreen` out of :sharedUi,
 * the same composable the Android app draws, given a desktop host for
 * everything it cannot know by itself. Nothing here reimplements a screen.
 */
/** The window the app opens at, overridable for a capture run. */
private fun envSize(): Pair<androidx.compose.ui.unit.Dp, androidx.compose.ui.unit.Dp> {
    val raw = System.getenv("BOCCHI_WINDOW") ?: return 430.dp to 900.dp
    val parts = raw.split("x", "X")
    val w = parts.getOrNull(0)?.toFloatOrNull()
    val h = parts.getOrNull(1)?.toFloatOrNull()
    return if (w != null && h != null) w.dp to h.dp else 430.dp to 900.dp
}

fun main() {
    val (startWidth, startHeight) = envSize()
    val engine = AudioEngine()
    val settings = DesktopSettings()
    PlayerPlatform.install(DesktopHost(engine, settings))

    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "Bocchi",
            // Phone-shaped by default: he asked for the look his phone has.
            // The environment can ask for another size, which is how a headless
            // capture compares the same screen at two widths.
            state = rememberWindowState(width = startWidth, height = startHeight),
        ) {
            BocchiDesktopTheme { DesktopApp(engine, settings) }
        }
    }
}

@Composable
private fun DesktopApp(engine: AudioEngine, settings: DesktopSettings) {
    // A folder handed in by the environment, so a headless run has a library to
    // draw without anyone clicking. The saved folder is the normal path.
    val initial = System.getenv("BOCCHI_LIBRARY") ?: java.util.prefs.Preferences
        .userRoot().node("bocchi-desktop").get("folder", "")

    var tracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var current by remember { mutableStateOf(-1) }

    val playing by engine.playing.collectAsState()
    val positionMs by engine.positionMs.collectAsState()
    val durationMs by engine.durationMs.collectAsState()
    val error by engine.error.collectAsState()

    val position = remember { PlaybackPosition() }
    LaunchedEffect(positionMs, playing) { position.report(positionMs, isPlaying = playing) }

    LaunchedEffect(initial) {
        if (initial.isNotBlank()) {
            tracks = withContext(Dispatchers.IO) { Library.scan(File(initial)) }
            if (tracks.isNotEmpty()) {
                current = 0
                engine.load(File(tracks[0].path))
                engine.setVolume(0.85f)
            }
        }
    }

    fun play(index: Int) {
        val track = tracks.getOrNull(index) ?: return
        current = index
        engine.load(File(track.path))
    }

    val songs = remember(tracks) { tracks.map { it.toSong() } }
    val song = songs.getOrNull(current)

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        if (song == null) {
            // Nothing to draw the player with yet. Deliberately not a layout of
            // our own: one line, until a folder with music is given.
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (error != null) error!! else "Bocchi",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            val state = rememberWindowState()
            NowPlayingScreen(
                song = song,
                isPlaying = playing,
                isLoading = false,
                position = position,
                durationMs = durationMs,
                audioVersionSwitching = false,
                qualityUpgraded = false,
                queue = songs,
                queueIndex = current,
                hasPrevious = current > 0,
                hasNext = current < songs.lastIndex,
                repeatMode = RepeatModes.OFF,
                shuffleEnabled = false,
                autoplayEnabled = true,
                signedIn = false,
                accountName = null,
                likeStatus = LikeStatus.INDIFFERENT,
                onToggleLike = {},
                onPlayPause = { engine.toggle() },
                onNext = { play(current + 1) },
                onPrevious = { if (current > 0) play(current - 1) },
                previousRestarts = { false },
                currentPlaybackSong = { song },
                onBlockedControl = {},
                onSeek = { engine.seekTo(it) },
                onSeekFraction = { fraction -> engine.seekTo((fraction * durationMs).toLong()) },
                onToggleShuffle = {},
                onCycleRepeat = {},
                onToggleAutoplay = {},
                onJumpTo = { play(it) },
                onRemoveFromQueue = {},
                onMoveInQueue = { _, _ -> },
                onClearQueue = {},
                onOpenMenu = {},
                onOpenAlbum = {},
                onOpenArtist = { _, _ -> },
                onOpenPlaybackSource = {},
                onListenTogether = {},
                lyrics = null,
                lyricsSource = null,
                lyricsProviderStates = emptyMap(),
                onSelectLyricsProvider = {},
                lyricsUnavailable = true,
                lyricsOffsetOpen = false,
                onDismissLyricsOffset = {},
                windowWidth = state.size.width,
                windowHeight = state.size.height,
            )
        }
    }
}

/** A library file as the player's own [Song]. */
private fun Track.toSong(): Song = Song(
    videoId = path,
    title = title,
    artist = artist,
    thumbnailUrl = artUri,
    albumName = album.ifBlank { null },
    durationText = null,
    localPath = path,
    localUri = null,
    trackNumber = trackNumber,
)
