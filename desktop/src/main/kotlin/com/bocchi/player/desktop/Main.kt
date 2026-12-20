package com.bocchi.player.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.bocchi.player.data.model.LikeStatus
import com.bocchi.player.data.model.Song
import com.bocchi.player.playback.PlaybackPosition
import com.bocchi.player.ui.player.DesktopScrubberAndTransport
import com.bocchi.player.ui.player.DesktopVolumeRow
import com.bocchi.player.ui.player.NowPlayingScreen
import com.bocchi.player.ui.player.PlayerPlatform
import com.bocchi.player.ui.player.RepeatModes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import java.io.File

/**
 * The desktop window: the shell Spotify's desktop app is built from, measured
 * off the real thing, with his own player inside it.
 *
 * The grid is the measured one - a 64 px top bar, then three columns, then the
 * player bar, with 8 px between everything - and the transport in the bar is
 * his, from :sharedUi, not a second one drawn here.
 */
private val Gap = 8.dp
private val TopBarHeight = 64.dp
// 96, not the measured 72. His scrubber is a phone scrubber: a 53 px touch
// target with the two times 9 px under it, so its block is 58, and his
// transport needs 38 on top of that. At 72 or 84 the times were drawn past the
// bottom edge and clipped; at 96 the bar holds both at their own size.
private val BarHeight = 96.dp

fun main() {
    val engine = AudioEngine()
    val settings = DesktopSettings()
    PlayerPlatform.install(DesktopHost(engine, settings))

    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "Bocchi",
            state = rememberWindowState(width = 1440.dp, height = 900.dp),
        ) {
            BocchiDesktopTheme { DesktopApp(engine, settings) }
        }
    }
}

@Composable
private fun DesktopApp(engine: AudioEngine, settings: DesktopSettings) {
    val initial = System.getenv("BOCCHI_LIBRARY") ?: java.util.prefs.Preferences
        .userRoot().node("bocchi-desktop").get("folder", "")

    var tracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var current by remember { mutableStateOf(-1) }
    var volume by remember { mutableStateOf(0.85f) }
    var showPlayer by remember { mutableStateOf(false) }

    val playing by engine.playing.collectAsState()
    val positionMs by engine.positionMs.collectAsState()
    val durationMs by engine.durationMs.collectAsState()

    val position = remember { PlaybackPosition() }
    LaunchedEffect(positionMs, playing) { position.report(positionMs, isPlaying = playing) }

    LaunchedEffect(initial) {
        if (initial.isNotBlank()) {
            tracks = withContext(Dispatchers.IO) { Library.scan(File(initial)) }
            if (tracks.isNotEmpty()) {
                current = 0
                engine.load(File(tracks[0].path))
                engine.setVolume(volume)
            }
        }
    }

    fun play(index: Int) {
        val track = tracks.getOrNull(index) ?: return
        current = index
        engine.load(File(track.path))
        engine.setVolume(volume)
    }

    val songs = remember(tracks) { tracks.map { it.toSong() } }
    val song = songs.getOrNull(current)

    Box(Modifier.fillMaxSize().background(BocchiColors.Surface)) {
        Column(Modifier.fillMaxSize().padding(Gap)) {
            TopBar()

            Spacer(Modifier.height(Gap))
            Row(Modifier.fillMaxWidth().weight(1f)) {
                LibraryRail(
                    tracks = tracks,
                    current = current,
                    onPick = ::play,
                    modifier = Modifier.width(420.dp).fillMaxHeight(),
                )
                Spacer(Modifier.width(Gap))
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp))
                        .background(BocchiColors.SurfaceHigh),
                ) {
                    ContentColumn(
                        tracks = tracks,
                        songs = songs,
                        current = current,
                        showPlayer = showPlayer,
                        onTogglePlayer = { showPlayer = !showPlayer },
                        onPick = ::play,
                        playing = playing,
                        position = position,
                        durationMs = durationMs,
                        engine = engine,
                    )
                }
                Spacer(Modifier.width(Gap))
                NowPlayingRail(
                    song = song,
                    upcoming = tracks.drop(current + 1).take(6),
                    onPick = { offset -> play(current + 1 + offset) },
                    modifier = Modifier.width(420.dp).fillMaxHeight(),
                )
            }

            Spacer(Modifier.height(Gap))
            PlayerBar(
                song = song,
                isPlaying = playing,
                durationMs = durationMs,
                position = position,
                volume = volume,
                canPrevious = current > 0,
                canNext = current < songs.lastIndex,
                onPrevious = { if (current > 0) play(current - 1) },
                onNext = { play(current + 1) },
                onPlayPause = { engine.toggle() },
                onScrub = { f -> engine.seekTo((f * durationMs).toLong()) },
                onVolume = { v -> volume = v; engine.setVolume(v) },
            )
        }
    }
}

@Composable
private fun TopBar() {
    // The bar is the same three columns as the body, so the wordmark sits over
    // the library and the search field is exactly the content column: nothing
    // in it lands on a line the panels below do not also sit on.
    Row(
        modifier = Modifier.fillMaxWidth().height(TopBarHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(420.dp), contentAlignment = Alignment.CenterStart) {
            Text(
                "بوتشي",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = BocchiColors.OnSurface,
                modifier = Modifier.padding(start = 16.dp),
            )
        }
        Spacer(Modifier.width(Gap))
        Box(Modifier.weight(1f)) {
            Box(
                Modifier.fillMaxWidth().height(40.dp).clip(CircleShape)
                    .background(BocchiColors.SurfaceHigher),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    "ابحث في مكتبتك",
                    color = BocchiColors.OnSurfaceMuted,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(start = 20.dp),
                )
            }
        }
        Spacer(Modifier.width(Gap))
        Spacer(Modifier.width(420.dp))
    }
}

@Composable
private fun LibraryRail(
    tracks: List<Track>,
    current: Int,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.clip(RoundedCornerShape(8.dp)).background(BocchiColors.SurfaceHigh).padding(8.dp),
    ) {
        Text(
            "مكتبتك",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = BocchiColors.OnSurface,
            modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 12.dp),
        )
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(tracks, key = { _, t -> t.path }) { index, track ->
                val active = index == current
                Row(
                    Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(6.dp))
                        .background(if (active) BocchiColors.SurfaceHigher else BocchiColors.SurfaceHigh)
                        .clickable { onPick(index) }
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val art = remember(track.path) { track.artUri?.let(::loadArtUri) }
                    Box(
                        Modifier.size(48.dp).clip(RoundedCornerShape(4.dp))
                            .background(BocchiColors.Surface),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (art != null) Image(art, contentDescription = null, modifier = Modifier.fillMaxSize())
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            track.title,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (active) BocchiColors.Accent else BocchiColors.OnSurface,
                        )
                        if (track.artist.isNotBlank()) {
                            Text(
                                track.artist,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = BocchiColors.OnSurfaceMuted,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NowPlayingRail(
    song: Song?,
    upcoming: List<Track>,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.clip(RoundedCornerShape(8.dp)).background(BocchiColors.SurfaceHigh).padding(16.dp),
    ) {
        Text("قيد التشغيل", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = BocchiColors.OnSurface)
        Spacer(Modifier.height(16.dp))
        if (song == null) {
            Text("—", color = BocchiColors.OnSurfaceMuted)
        } else {
            val art = remember(song.thumbnailUrl) { song.thumbnailUrl?.let(::loadArtUri) }
            // Square, full rail width: a cover is square art, and a slot that
            // letterboxes it is the one thing Spotify never does.
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp))
                    .background(BocchiColors.Surface),
                contentAlignment = Alignment.Center,
            ) {
                if (art != null) {
                    Image(
                        art,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                song.title,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = BocchiColors.OnSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (song.artist.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(song.artist, fontSize = 14.sp, color = BocchiColors.OnSurfaceMuted)
            }
            Spacer(Modifier.height(24.dp))
            Text("التالي", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = BocchiColors.OnSurface)
            Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.weight(1f)) {
                itemsIndexed(upcoming, key = { _, t -> t.path }) { offset, track ->
                Row(
                    Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(6.dp))
                        .clickable { onPick(offset) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val art = remember(track.artUri) { track.artUri?.let(::loadArtUri) }
                    Box(
                        Modifier.size(40.dp).clip(RoundedCornerShape(4.dp)).background(BocchiColors.Surface),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (art != null) {
                            Image(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            track.title,
                            fontSize = 13.sp,
                            color = BocchiColors.OnSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            track.artist,
                            fontSize = 11.sp,
                            color = BocchiColors.OnSurfaceMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun PlayerBar(
    song: Song?,
    isPlaying: Boolean,
    durationMs: Long,
    position: PlaybackPosition,
    volume: Float,
    canPrevious: Boolean,
    canNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onPlayPause: () -> Unit,
    onScrub: (Float) -> Unit,
    onVolume: (Float) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(BarHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // Left: what is playing, the way the desktop app puts it.
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            val art = remember(song?.thumbnailUrl) { song?.thumbnailUrl?.let(::loadArtUri) }
            Box(
                Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)).background(BocchiColors.SurfaceHigher),
                contentAlignment = Alignment.Center,
            ) {
                if (art != null) Image(art, contentDescription = null, modifier = Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    song?.title ?: "—",
                    fontSize = 14.sp,
                    color = BocchiColors.OnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (song != null && song.artist.isNotBlank()) {
                    Text(
                        song.artist,
                        fontSize = 12.sp,
                        color = BocchiColors.OnSurfaceMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Centre: his own scrubber and transport, from :sharedUi.
        Box(Modifier.weight(2f)) {
            DesktopScrubberAndTransport(
                isPlaying = isPlaying,
                isLoading = false,
                previousEnabled = canPrevious,
                nextEnabled = canNext,
                onPrevious = onPrevious,
                onPlayPause = onPlayPause,
                onNext = onNext,
                shown = { if (durationMs > 0) (position.positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f },
                durationMs = durationMs,
                onScrub = onScrub,
                onScrubFinished = {},
            )
        }

        // Right: his volume row, in the bar's third zone.
        Box(Modifier.weight(1f).padding(start = 24.dp, end = 12.dp)) {
            DesktopVolumeRow(
                value = { volume },
                onValueChange = onVolume,
                onValueChangeFinished = {},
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

private fun loadArtUri(uri: String): ImageBitmap? = runCatching {
    val file = if (uri.startsWith("file:")) File(java.net.URI(uri)) else File(uri)
    SkiaImage.makeFromEncoded(file.readBytes()).toComposeImageBitmap()
}.getOrNull()

/**
 * Spotify's content column, at the numbers measured off the real app: 40 px
 * side padding, 24 px / 700 section titles, compact rows on a 56 px pitch with
 * 48 px thumbnails.
 *
 * His player is a mode inside this column, not the column itself: the button in
 * the header swaps the browsing view for `NowPlayingScreen`, which is the phone's
 * own composable. The column is the desktop's; the player inside it is his.
 */
@Composable
private fun ContentColumn(
    tracks: List<Track>,
    songs: List<Song>,
    current: Int,
    showPlayer: Boolean,
    onTogglePlayer: () -> Unit,
    onPick: (Int) -> Unit,
    playing: Boolean,
    position: PlaybackPosition,
    durationMs: Long,
    engine: AudioEngine,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 40.dp, end = 40.dp, top = 24.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (showPlayer) "قيد التشغيل" else "أهلاً",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = BocchiColors.OnSurface,
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.clip(RoundedCornerShape(999.dp))
                    .background(BocchiColors.SurfaceHigher)
                    .clickable { onTogglePlayer() }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text(
                    if (showPlayer) "المكتبة" else "المشغّل",
                    fontSize = 13.sp,
                    color = BocchiColors.OnSurface,
                )
            }
        }

        if (showPlayer && songs.getOrNull(current) != null) {
            val song = songs[current]
            Box(Modifier.fillMaxSize()) {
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
                    onNext = { onPick(current + 1) },
                    onPrevious = { if (current > 0) onPick(current - 1) },
                    previousRestarts = { false },
                    currentPlaybackSong = { song },
                    onBlockedControl = {},
                    onSeek = { engine.seekTo(it) },
                    onSeekFraction = { f -> engine.seekTo((f * durationMs).toLong()) },
                    onToggleShuffle = {},
                    onCycleRepeat = {},
                    onToggleAutoplay = {},
                    onJumpTo = { onPick(it) },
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
                    windowWidth = 960.dp,
                    windowHeight = 720.dp,
                )
            }
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 40.dp),
            ) {
                val albums = tracks.groupBy { it.album.ifBlank { "—" } }.entries.take(3)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    albums.forEach { (album, list) ->
                        Column(Modifier.weight(1f)) {
                            val art = remember(list.first().artUri) { list.first().artUri?.let(::loadArtUri) }
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp))
                                    .background(BocchiColors.Surface),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (art != null) {
                                    Image(
                                        art,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                album,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = BocchiColors.OnSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${list.size} أغاني",
                                fontSize = 12.sp,
                                color = BocchiColors.OnSurfaceMuted,
                            )
                        }
                    }
                    repeat((3 - albums.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
                }

                Spacer(Modifier.height(32.dp))
                Text(
                    "الأغاني",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = BocchiColors.OnSurface,
                )
                Spacer(Modifier.height(8.dp))
                tracks.forEachIndexed { index, track ->
                    val active = index == current
                    Row(
                        Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(6.dp))
                            .background(if (active) BocchiColors.SurfaceHigher else BocchiColors.SurfaceHigh)
                            .clickable { onPick(index) }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val art = remember(track.artUri) { track.artUri?.let(::loadArtUri) }
                        Box(
                            Modifier.size(48.dp).clip(RoundedCornerShape(4.dp))
                                .background(BocchiColors.Surface),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (art != null) {
                                Image(
                                    art,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                track.title,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (active) BocchiColors.Accent else BocchiColors.OnSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (track.artist.isNotBlank()) {
                                Text(
                                    track.artist,
                                    fontSize = 12.sp,
                                    color = BocchiColors.OnSurfaceMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
