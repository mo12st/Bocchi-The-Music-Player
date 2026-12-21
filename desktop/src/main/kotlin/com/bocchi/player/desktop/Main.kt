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
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.bocchi.player.data.model.LikeStatus
import com.bocchi.player.data.model.Song
import com.bocchi.player.playback.PlaybackPosition
import com.bocchi.player.ui.player.DesktopScrubberAndTransport
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import com.bocchi.player.data.lyrics.LyricLine
import com.bocchi.player.data.lyrics.LyricsRepository
import com.bocchi.player.data.lyrics.LyricsSource
import com.bocchi.player.ui.LyricsProviderState
import com.bocchi.player.data.model.HomeShelf
import com.bocchi.player.data.model.LibraryPage
import com.bocchi.player.data.model.ShelfItem
import com.bocchi.player.data.model.ShelfLayout
import com.bocchi.player.data.model.UiState
import com.bocchi.player.ui.AppUi
import com.bocchi.player.data.model.SearchFilter
import com.bocchi.player.data.settings.LibrarySort
import com.bocchi.player.data.model.SearchResult
import com.bocchi.player.ui.icons.BocchiIcons
import com.bocchi.player.ui.screens.HomeScreen
import com.bocchi.player.ui.screens.SearchScreen
import com.bocchi.player.ui.screens.LibraryScreen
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

/**
 * The tracks on disk, for the pages that mark what is downloaded. The host is
 * installed before the first frame, so it reads through this rather than
 * waiting for the scan to finish.
 */
private val onDiskIds = java.util.concurrent.atomic.AtomicReference<Set<String>>(emptySet())

/** The window's size: what the capture asked for, or the measured 1440x900. */
private fun windowSize(): Pair<Dp, Dp> {
    val raw = System.getenv("BOCCHI_WINDOW")
    if (raw == null) {
        // What the window was when it was last closed, so it opens the way he
        // left it; the measured size is only the first-run answer.
        val remembered = DesktopPrefs.windowSize()
        if (remembered != null) return remembered.first.dp to remembered.second.dp
        return 1440.dp to 900.dp
    }
    val parts = raw.lowercase().split('x')
    val w = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: return 1440.dp to 900.dp
    val h = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: return 1440.dp to 900.dp
    return w.dp to h.dp
}

fun main() {
    val engine = AudioEngine()
    val settings = DesktopSettings()
    // The player asks for the sound controls through its host; on a desktop they
    // are rows on the settings page, so the request travels as a count the
    // window watches rather than a second sheet drawn here.
    val soundRequests = kotlinx.coroutines.flow.MutableStateFlow(0)
    PlayerPlatform.install(
        DesktopHost(engine, settings, onSound = { soundRequests.value = soundRequests.value + 1 }),
    )
    AppUi.install(DesktopAppUiHost { onDiskIds.get() })

    application {
        // The size and the place on screen are the person's: a capture sets
        // BOCCHI_WINDOW and gets exactly that, and otherwise the window opens
        // where it was last closed.
        val state = rememberWindowState(
            width = windowSize().first,
            height = windowSize().second,
            position = if (System.getenv("BOCCHI_WINDOW") != null) {
                WindowPosition.PlatformDefault
            } else {
                DesktopPrefs.windowPosition()
            },
        )
        Window(
            onCloseRequest = {
                DesktopPrefs.rememberWindow(
                    width = state.size.width.value.toInt(),
                    height = state.size.height.value.toInt(),
                    x = state.position.x.value.toInt(),
                    y = state.position.y.value.toInt(),
                )
                exitApplication()
            },
            title = "Bocchi",
            state = state,
        ) {
            BocchiDesktopTheme {
                // The window keeps the measured column order in every language.
                // An Arabic JVM turns Compose's layout direction round, which
                // mirrors the whole shell - library right, now-playing left -
                // and that is not the grid this window was measured against.
                // The strings still come out Arabic; only the axis is fixed.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    DesktopApp(engine, settings, soundRequests)
                }
            }
        }
    }
}

@Composable
private fun DesktopApp(
    engine: AudioEngine,
    settings: DesktopSettings,
    soundRequests: kotlinx.coroutines.flow.StateFlow<Int>,
) {
    val initial = System.getenv("BOCCHI_LIBRARY") ?: java.util.prefs.Preferences
        .userRoot().node("bocchi-desktop").get("folder", "")

    var tracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var current by remember { mutableStateOf(-1) }
    var folder by remember { mutableStateOf(initial) }
    var sort by remember { mutableStateOf(DesktopPrefs.sort()) }
    var eqPreset by remember { mutableStateOf(DesktopPrefs.eqPreset()) }
    var eqGains by remember { mutableStateOf(DesktopPrefs.eqGains()) }
    var eqEnabled by remember { mutableStateOf(DesktopPrefs.eqEnabled()) }
    var eightD by remember { mutableStateOf(DesktopPrefs.eightD()) }
    var volume by remember { mutableStateOf(DesktopPrefs.startVolume()) }
    var repeatMode by remember { mutableStateOf(DesktopPrefs.repeatMode()) }
    var shuffle by remember { mutableStateOf(DesktopPrefs.shuffle()) }
    // The order the player walks: empty means the folder as it is, and it is
    // filled in when the shuffle goes on or the queue is edited.
    var order by remember { mutableStateOf(List(0) { 0 }) }
    var autoplay by remember { mutableStateOf(DesktopPrefs.autoplay()) }
    // The player page is a toggle here, and a capture can open on it so the
    // page has a frame of its own.
    var showPlayer by remember {
        mutableStateOf("PLAYER".equals(System.getenv("BOCCHI_PAGE"), ignoreCase = true))
    }
    // Which page the window opens on. The capture sets this so each page gets
    // a frame of its own; a person just clicks the rail.
    var page by remember {
        mutableStateOf(
            runCatching { DesktopPage.valueOf(System.getenv("BOCCHI_PAGE") ?: "LIBRARY") }
                .getOrDefault(DesktopPage.LIBRARY),
        )
    }
    // What has been played, most recent first. Real history, kept in prefs, so
    // Home's "recently played" shelf has something true to show.
    var history by remember { mutableStateOf(History.load()) }

    val playing by engine.playing.collectAsState()
    val positionMs by engine.positionMs.collectAsState()
    val durationMs by engine.durationMs.collectAsState()

    val position = remember { PlaybackPosition() }
    LaunchedEffect(positionMs, playing) { position.report(positionMs, isPlaying = playing) }

    // The chain is rebuilt for each file's own sample rate, so the settings are
    // pushed again whenever a track loads; these keep the engine in step.
    LaunchedEffect(eqEnabled, eqGains) { engine.setEqualizer(eqEnabled || eqGains.any { it != 0f }, eqGains) }
    LaunchedEffect(eightD) { engine.setEightD(eightD) }

    LaunchedEffect(folder) {
        if (folder.isNotBlank()) {
            tracks = withContext(Dispatchers.IO) { Library.scan(File(folder)) }
            onDiskIds.set(tracks.map { it.path }.toSet())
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
        history = History.record(track.path)
    }

    /**
     * The next track in the order that is playing now: the folder, or the
     * shuffled order when the shuffle is on. Repeat one is handled by the
     * caller because it does not move; repeat all wraps the ends.
     */
    /** The order the player walks right now: the folder, or the one that was built. */
    fun playOrder(): List<Int> =
        if (order.isNotEmpty()) order else tracks.indices.toList()

    /** Edits the queue by changing a copy of the order that is playing now. */
    fun editOrder(edit: (MutableList<Int>) -> Unit) {
        val working = playOrder().toMutableList()
        edit(working)
        order = working
    }

    fun step(by: Int): Int {
        if (tracks.isEmpty()) return -1
        // Pure: the order is built when the shuffle goes on or the queue is
        // edited, so asking for the next track never changes anything.
        val walking = playOrder()
        val at = walking.indexOf(current).let { if (it < 0) 0 else it }
        val next = at + by
        if (next in walking.indices) return walking[next]
        return if (repeatMode == RepeatModes.ALL) {
            if (by > 0) walking.first() else walking.last()
        } else {
            -1
        }
    }

    // A fresh order for a new folder, or when the shuffle goes on, so the
    // order is always one the player can walk without building it mid-song.
    LaunchedEffect(tracks, shuffle) {
        order = if (shuffle) {
            (tracks.indices - current).shuffled().toMutableList().also { it.add(0, current) }
        } else {
            emptyList()
        }
    }

    // A track that played to its end advances on its own, and what it advances
    // to is the repeat and shuffle the transport is showing.
    val completed by engine.completed.collectAsState()
    var lastCompleted by remember { mutableStateOf(0L) }
    LaunchedEffect(completed) {
        if (completed <= lastCompleted) return@LaunchedEffect
        lastCompleted = completed
        if (repeatMode == RepeatModes.ONE) {
            engine.seekTo(0)
            engine.play()
            return@LaunchedEffect
        }
        val next = step(1)
        if (next >= 0) {
            play(next)
        } else if (autoplay && tracks.size > 1) {
            // The order has run out and autoplay is on: keep the music going
            // from somewhere else in the folder rather than stopping dead.
            val others = tracks.indices.filter { it != current }
            others.randomOrNull()?.let { play(it) }
        }
    }

    val songs = remember(tracks) { tracks.map { it.toSong() } }
    val song = songs.getOrNull(current)

    // Lyrics come from his own repository, the same providers his phone asks,
    // asked once per track rather than on every recomposition. A miss is his
    // "no lyrics" state, not a spinner that never stops.
    var lyrics by remember { mutableStateOf<List<LyricLine>?>(null) }
    var lyricsSource by remember { mutableStateOf<LyricsSource?>(null) }
    var lyricsStates by remember { mutableStateOf<Map<LyricsSource, LyricsProviderState>>(emptyMap()) }
    var lyricsUnavailable by remember { mutableStateOf(false) }
    var lyricsAsked by remember { mutableStateOf("") }
    LaunchedEffect(song?.videoId, durationMs) {
        val playing = song ?: return@LaunchedEffect
        if (playing.videoId == lyricsAsked) return@LaunchedEffect
        lyricsAsked = playing.videoId
        lyrics = null
        lyricsSource = null
        lyricsUnavailable = false
        lyricsStates = LyricsSource.offered.associateWith { LyricsProviderState.FETCHING }
        val result = runCatching {
            LyricsRepository.lyrics(
                videoId = playing.videoId,
                title = playing.title,
                artist = playing.artist,
                durationMs = durationMs,
                album = playing.albumName,
            )
        }.getOrNull()
        if (result == null) {
            lyricsStates = LyricsSource.offered.associateWith { LyricsProviderState.NOT_FOUND }
            lyricsUnavailable = true
        } else {
            lyrics = result.lines
            lyricsSource = result.source
            lyricsStates = LyricsSource.offered.associateWith {
                if (it == result.source) LyricsProviderState.FOUND else LyricsProviderState.NOT_FOUND
            }
            lyricsUnavailable = result.lines.isEmpty()
        }
    }

    // Keys the way a desktop player has them: space plays and pauses, the
    // arrows seek, N and P move through the same order the transport walks.
    // On the bubbling pass, so a field that is being typed in keeps its own
    // keys and only the unclaimed ones reach the player.
    // The player's sound request lands on the page that holds those rows.
    LaunchedEffect(Unit) {
        soundRequests.collect { count ->
            if (count > 0) {
                page = DesktopPage.SETTINGS
                showPlayer = false
            }
        }
    }

    val rootFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { rootFocus.requestFocus() } }
    Box(
        Modifier.fillMaxSize().background(BocchiColors.Surface)
            .focusRequester(rootFocus).focusable()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.Spacebar -> {
                        engine.toggle()
                        true
                    }
                    Key.DirectionRight -> {
                        engine.seekTo((positionMs + 5_000).coerceAtMost(durationMs))
                        true
                    }
                    Key.DirectionLeft -> {
                        engine.seekTo((positionMs - 5_000).coerceAtLeast(0))
                        true
                    }
                    Key.N -> {
                        val next = step(1)
                        if (next >= 0) play(next)
                        next >= 0
                    }
                    Key.P -> {
                        val previous = step(-1)
                        if (previous >= 0) play(previous)
                        previous >= 0
                    }
                    else -> false
                }
            },
    ) {
        // The measured grid is 420 / content / 420. A narrower window keeps the
        // library and the content column and drops the now-playing rail rather
        // than slicing it: a panel cut in half by the window edge is worse than
        // a panel that is not there, and the same album is one click away in the
        // library. The bar underneath is always the full width.
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 1280.dp
            val railWidth = if (wide) 420.dp else 320.dp
            // A shelf is a row of fixed cards, so a column that does not hold a
            // whole number of them cuts the next title in half at the window edge.
            // The pages below take the count and show that many cards; the rail
            // still lists every track, so a card that does not fit hides nothing.
            val contentWidth = maxWidth - Gap * 2f - railWidth - Gap -
                (if (wide) Gap + 420.dp else 0.dp)
            val shelfColumns = ((contentWidth - 80.dp + 12.dp) / 162.dp).toInt().coerceAtLeast(1)
        Column(Modifier.fillMaxSize().padding(Gap)) {
            TopBar(onSettings = { page = DesktopPage.SETTINGS }, railWidth = railWidth, wide = wide)

            Spacer(Modifier.height(Gap))
            Row(Modifier.fillMaxWidth().weight(1f)) {
                LibraryRail(
                    tracks = tracks,
                    current = current,
                    onPick = ::play,
                    page = page,
                    onPage = { page = it },
                    modifier = Modifier.width(railWidth).fillMaxHeight(),
                )
                Spacer(Modifier.width(Gap))
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp))
                        .background(BocchiColors.SurfaceHigh),
                ) {
                    ContentColumn(
                        shelfColumns = shelfColumns,
                        tracks = tracks,
                        songs = songs,
                        current = current,
                        folder = folder,
                        onFolder = { DesktopPrefs.setFolder(it); folder = it },
                        sort = sort,
                        onSort = { DesktopPrefs.setSort(it); sort = it },
                        volume = volume,
                        onVolume = { volume = it; DesktopPrefs.setStartVolume(it) },
                        eqGains = eqGains,
                        onEqGains = {
                            eqGains = it
                            DesktopPrefs.setEqGains(it)
                            DesktopPrefs.setEqEnabled(true)
                            eqEnabled = true
                        },
                        eqPreset = eqPreset,
                        onEqPreset = {
                            eqPreset = it
                            DesktopPrefs.setEqPreset(it)
                            val gains = EqPreset.eqPresetFor(it)
                            eqGains = gains
                            DesktopPrefs.setEqGains(gains)
                            DesktopPrefs.setEqEnabled(true)
                            eqEnabled = true
                        },
                        eightD = eightD,
                        onEightD = { eightD = it; DesktopPrefs.setEightD(it) },
                        page = page,
                        onPage = { page = it },
                        repeatMode = repeatMode,
                        shuffle = shuffle,
                        autoplay = autoplay,
                        onToggleAutoplay = {
                            autoplay = !autoplay
                            DesktopPrefs.setAutoplay(autoplay)
                        },
                        lyrics = lyrics,
                        lyricsSource = lyricsSource,
                        lyricsStates = lyricsStates,
                        lyricsUnavailable = lyricsUnavailable,
                        queue = playOrder().mapNotNull { songs.getOrNull(it) },
                        queueIndex = playOrder().indexOf(current).coerceAtLeast(0),
                        onRemoveFromQueue = { at ->
                            editOrder { if (it.isNotEmpty()) it.removeAt(at.coerceIn(0, it.lastIndex)) }
                        },
                        onMoveInQueue = { from, to ->
                            editOrder {
                                if (from in it.indices && to in it.indices) {
                                    it.add(to, it.removeAt(from))
                                }
                            }
                        },
                        onClearQueue = { order = listOf(current) },
                        onToggleShuffle = {
                            shuffle = !shuffle
                            DesktopPrefs.setShuffle(shuffle)
                            // A fresh order each time it goes on, starting where the
                            // player already is rather than jumping somewhere.
                            order = if (shuffle) {
                                (tracks.indices - current).shuffled().toMutableList().also {
                                    it.add(0, current)
                                }
                            } else {
                                emptyList()
                            }
                        },
                        onCycleRepeat = {
                            repeatMode = when (repeatMode) {
                                RepeatModes.OFF -> RepeatModes.ALL
                                RepeatModes.ALL -> RepeatModes.ONE
                                else -> RepeatModes.OFF
                            }
                            DesktopPrefs.setRepeatMode(repeatMode)
                        },
                        step = { by -> step(by) },
                        positionMs = positionMs,
                        history = history,
                        nowPlaying = song,
                        showPlayer = showPlayer,
                        onTogglePlayer = { showPlayer = !showPlayer },
                        onPick = ::play,
                        playing = playing,
                        position = position,
                        durationMs = durationMs,
                        engine = engine,
                    )
                }
                if (wide) {
                Spacer(Modifier.width(Gap))
                NowPlayingRail(
                    song = song,
                    upcoming = tracks.drop(current + 1).take(6),
                    onPick = { offset -> play(current + 1 + offset) },
                    modifier = Modifier.width(420.dp).fillMaxHeight(),
                )
                }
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
}

@Composable
private fun TopBar(onSettings: () -> Unit, railWidth: Dp, wide: Boolean) {
    // The bar is the same three columns as the body, so the wordmark sits over
    // the library and the search field is exactly the content column: nothing
    // in it lands on a line the panels below do not also sit on.
    Row(
        modifier = Modifier.fillMaxWidth().height(TopBarHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(railWidth), contentAlignment = Alignment.CenterStart) {
            Text(
                DesktopStrings.app_name,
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
                    DesktopStrings.search_library_hint,
                    color = BocchiColors.OnSurfaceMuted,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(start = 20.dp),
                )
            }
        }
        Spacer(Modifier.width(Gap))
        // The right end of the bar was empty; this is where the settings live,
        // the same place the desktop app puts its own. It keeps its place when
        // the now-playing rail is gone, so the gear does not move.
        Box(Modifier.width(if (wide) 420.dp else railWidth), contentAlignment = Alignment.CenterEnd) {
            IconButton(onClick = onSettings, modifier = Modifier.padding(end = 8.dp)) {
                Icon(
                    Icons.Filled.Settings,
                    contentDescription = DesktopStrings.settings,
                    tint = BocchiColors.OnSurfaceMuted,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun LibraryRail(
    tracks: List<Track>,
    current: Int,
    onPick: (Int) -> Unit,
    page: DesktopPage,
    onPage: (DesktopPage) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.clip(RoundedCornerShape(8.dp)).background(BocchiColors.SurfaceHigh).padding(8.dp),
    ) {
        // Where the phone's tab bar goes on a desktop: the same three pages,
        // as rows at the head of the rail, which is where the desktop app puts
        // its own. The grid underneath is untouched.
        RailNavItem(DesktopStrings.home, BocchiIcons.Home, page == DesktopPage.HOME) { onPage(DesktopPage.HOME) }
        RailNavItem(DesktopStrings.search, BocchiIcons.Search, page == DesktopPage.SEARCH) { onPage(DesktopPage.SEARCH) }
        RailNavItem(DesktopStrings.library, BocchiIcons.TabLibrary, page == DesktopPage.LIBRARY) { onPage(DesktopPage.LIBRARY) }
        Spacer(Modifier.height(8.dp))
        Text(
            DesktopStrings.library,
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
        // No heading here: the player page behind this rail already says what is
        // playing, and two identical headings side by side is a hierarchy fault.
        Spacer(Modifier.height(8.dp))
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
            Text(DesktopStrings.up_next, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = BocchiColors.OnSurface)
            Spacer(Modifier.height(8.dp))
            // Whole rows only. A row cut in half at the panel's edge reads as a
            // mistake rather than as a list that goes on, and the player page
            // behind this rail carries the whole queue anyway.
            BoxWithConstraints(Modifier.weight(1f)) {
            val rows = (maxHeight / 48.dp).toInt().coerceAtLeast(0)
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(upcoming.take(rows), key = { _, t -> t.path }) { offset, track ->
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

/**
 * The folder, as the page his Library screen expects.
 *
 * A shelf of albums and a shelf of tracks, which is what a folder of files can
 * honestly say it has: no playlists, no account, no likes. Every card's
 * [ShelfItem.videoId] is a track path, so a click comes back as a track to play
 * rather than as a page to open.
 */
private fun libraryPage(
    tracks: List<Track>,
    sort: LibrarySort = LibrarySort.DEFAULT,
    columns: Int = Int.MAX_VALUE,
): LibraryPage {
    val albums = tracks.groupBy { it.album.ifBlank { "—" } }.entries.toList()
        .sortedFor(sort) { it.key }
        .associate { it.key to it.value }
    val albumCards = albums.map { (album, list) ->
        ShelfItem(
            title = album,
            subtitle = songCount(list.size),
            thumbnailUrl = list.first().artUri,
            videoId = list.first().path,
            browseId = null,
        )
    }
    val songRows = tracks.sortedFor(sort) { it.title }.map { track ->
        ShelfItem(
            title = track.title,
            subtitle = track.artist,
            thumbnailUrl = track.artUri,
            videoId = track.path,
            browseId = null,
        )
    }
    return LibraryPage(
        likedSongs = emptyList(),
        librarySongs = tracks.map { it.toSong() },
        shelves = listOf(
            HomeShelf(title = DesktopStrings.albums, items = albumCards.take(columns), layout = ShelfLayout.CARDS),
            HomeShelf(title = DesktopStrings.songs, items = songRows.take(columns), layout = ShelfLayout.LIST),
        ),
    )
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
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContentColumn(
    /** How many shelf cards the content column holds whole. */
    shelfColumns: Int,
    tracks: List<Track>,
    songs: List<Song>,
    current: Int,
    folder: String,
    onFolder: (String) -> Unit,
    sort: LibrarySort,
    onSort: (LibrarySort) -> Unit,
    volume: Float,
    onVolume: (Float) -> Unit,
    eqGains: FloatArray,
    onEqGains: (FloatArray) -> Unit,
    eqPreset: EqPreset,
    onEqPreset: (EqPreset) -> Unit,
    eightD: Boolean,
    onEightD: (Boolean) -> Unit,
    page: DesktopPage,
    onPage: (DesktopPage) -> Unit,
    repeatMode: Int,
    shuffle: Boolean,
    autoplay: Boolean,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleAutoplay: () -> Unit,
    /** The words for the track that is playing, from his own repository. */
    lyrics: List<LyricLine>?,
    lyricsSource: LyricsSource?,
    lyricsStates: Map<LyricsSource, LyricsProviderState>,
    lyricsUnavailable: Boolean,
    /** The queue as the player walks it, and the edits the page can make to it. */
    queue: List<Song>,
    queueIndex: Int,
    onRemoveFromQueue: (Int) -> Unit,
    onMoveInQueue: (Int, Int) -> Unit,
    onClearQueue: () -> Unit,
    /** The next track in the order playing now, or -1 at the end of it. */
    step: (Int) -> Int,
    positionMs: Long,
    history: List<String>,
    nowPlaying: Song?,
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
                when {
                    showPlayer -> DesktopStrings.now_playing
                    page == DesktopPage.SEARCH -> DesktopStrings.search
                    page == DesktopPage.SETTINGS -> DesktopStrings.settings
                    page == DesktopPage.HOME -> DesktopStrings.home
                    else -> DesktopStrings.library
                },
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
                    if (showPlayer) DesktopStrings.library else DesktopStrings.now_playing,
                    fontSize = 13.sp,
                    color = BocchiColors.OnSurface,
                )
            }
        }

        if (showPlayer && songs.getOrNull(current) != null) {
            val song = songs[current]
            // The player page lays itself out from the window it is in, so it
            // gets the window and not a number written here.
            val density = LocalDensity.current
            val container = LocalWindowInfo.current.containerSize
            val windowWidthDp = with(density) { container.width.toDp() }
            val windowHeightDp = with(density) { container.height.toDp() }
            Box(Modifier.fillMaxSize()) {
                NowPlayingScreen(
                    song = song,
                    isPlaying = playing,
                    isLoading = false,
                    position = position,
                    durationMs = durationMs,
                    audioVersionSwitching = false,
                    qualityUpgraded = false,
                    queue = queue,
                    queueIndex = queueIndex,
                    // What the transport can reach, which is the repeat and the
                    // shuffle showing on it rather than the folder alone.
                    hasPrevious = step(-1) >= 0,
                    hasNext = step(1) >= 0,
                    repeatMode = repeatMode,
                    shuffleEnabled = shuffle,
                    autoplayEnabled = autoplay,
                    signedIn = false,
                    accountName = null,
                    likeStatus = LikeStatus.INDIFFERENT,
                    onToggleLike = {},
                    onPlayPause = { engine.toggle() },
                    onNext = { val next = step(1); if (next >= 0) onPick(next) },
                    onPrevious = {
                        // His player restarts the track when it is past three
                        // seconds, and steps back when it is not.
                        if (positionMs > 3_000) engine.seekTo(0) else {
                            val previous = step(-1)
                            if (previous >= 0) onPick(previous)
                        }
                    },
                    previousRestarts = { positionMs > 3_000 },
                    currentPlaybackSong = { song },
                    onBlockedControl = {},
                    onSeek = { engine.seekTo(it) },
                    onSeekFraction = { f -> engine.seekTo((f * durationMs).toLong()) },
                    onToggleShuffle = onToggleShuffle,
                    onCycleRepeat = onCycleRepeat,
                    onToggleAutoplay = onToggleAutoplay,
                    onJumpTo = { onPick(it) },
                    onRemoveFromQueue = onRemoveFromQueue,
                    onMoveInQueue = onMoveInQueue,
                    onClearQueue = onClearQueue,
                    onOpenMenu = {},
                    onOpenAlbum = {},
                    onOpenArtist = { _, _ -> },
                    onOpenPlaybackSource = {},
                    onListenTogether = {},
                    lyrics = lyrics,
                    lyricsSource = lyricsSource,
                    lyricsProviderStates = lyricsStates,
                    onSelectLyricsProvider = {},
                    lyricsUnavailable = lyricsUnavailable,
                    lyricsOffsetOpen = false,
                    onDismissLyricsOffset = {},
                    windowWidth = windowWidthDp,
                    windowHeight = windowHeightDp,
                )
            }
        } else if (page == DesktopPage.SETTINGS) {
            DesktopSettingsPage(
                folder = folder,
                onFolder = onFolder,
                sort = sort,
                onSort = onSort,
                startVolume = volume,
                onStartVolume = onVolume,
                eqGains = eqGains,
                onEqGains = onEqGains,
                eqPreset = eqPreset,
                onEqPreset = onEqPreset,
                eightD = eightD,
                onEightD = onEightD,
            )
        } else if (page == DesktopPage.HOME) {
            val shelves = remember(tracks, history, sort, shelfColumns) {
                homeShelves(tracks, history, sort, shelfColumns)
            }
            HomeScreen(
                state = if (tracks.isEmpty()) UiState.Loading else UiState.Success(shelves),
                listState = rememberLazyListState(),
                onItemClick = { item, _ ->
                    val index = songs.indexOfFirst { it.videoId == item.videoId }
                    if (index >= 0) onPick(index)
                },
                onRetry = {},
                refreshing = false,
                onRefresh = {},
                pullState = rememberPullToRefreshState(),
                contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 8.dp, bottom = 24.dp),
                title = null,
                currentSong = nowPlaying,
                isPlaying = playing,
                // The phone fits four cards to a screen at 116 px, which on a
                // window cuts every title to "Golden Tap...". His own wider
                // shelf card is what the Library page uses, and titles fit.
                cardWidth = 150.dp,
            )
        } else if (page == DesktopPage.SEARCH) {
            // His search page, over the folder: the query filters the tracks
            // that are here rather than asking a service for ones that are not.
            var query by remember { mutableStateOf("") }
            val matches = remember(query, songs) {
                val q = query.trim()
                if (q.isEmpty()) emptyList()
                else songs.filter {
                    it.title.contains(q, true) || it.artist.contains(q, true) ||
                        it.albumName.orEmpty().contains(q, true)
                }
            }
            SearchScreen(
                query = query,
                onQueryChange = { query = it },
                filter = SearchFilter.ALL,
                currentSong = nowPlaying,
                isPlaying = playing,
                onFilterChange = {},
                results = if (query.isBlank()) null else UiState.Success(matches.map { SearchResult.Track(it) }),
                loadingMore = false,
                onLoadMore = {},
                listState = rememberLazyListState(),
                scrollResetTrigger = 0,
                focusRequested = false,
                onFocusHandled = {},
                onSongClick = { list, index ->
                    val song = list.getOrNull(index) ?: return@SearchScreen
                    val position = songs.indexOfFirst { it.videoId == song.videoId }
                    if (position >= 0) onPick(position)
                },
                onSongLongPress = {},
                onSongSwipe = {},
                onTopResultPlay = {},
                onTopResultPlaylist = {},
                onBrowseClick = {},
                history = emptyList(),
                suggestions = emptyList(),
                typeaheadResults = emptyList(),
                onSubmit = {},
                onSuggestionClick = {},
                onHistoryClick = {},
                onHistoryRemove = {},
                onHistoryClear = {},
                contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 8.dp, bottom = 24.dp),
                topPadding = 0.dp,
                fieldHint = DesktopStrings.search_library_hint,
                emptyHint = DesktopStrings.search_library_empty,
            )
        } else {
            // His own Library page with the folder's tracks behind it: the
            // shelves, the rows and the cards are sharedUi's, not drawn here.
            val shelvesPage = remember(tracks, sort, shelfColumns) { libraryPage(tracks, sort, shelfColumns) }
            LibraryScreen(
                signedIn = true,
                state = if (tracks.isEmpty()) UiState.Loading else UiState.Success(shelvesPage),
                listState = rememberLazyListState(),
                onShelfItemClick = { item ->
                    val index = songs.indexOfFirst { it.videoId == item.videoId }
                    if (index >= 0) onPick(index)
                },
                onShelfItemLongPress = {},
                onNewPlaylist = {},
                onShowAll = {},
                replay = {},
                onSignIn = {},
                onRetry = {},
                refreshing = false,
                onRefresh = {},
                pullState = rememberPullToRefreshState(),
                contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 8.dp, bottom = 24.dp),
                links = emptyList(),
                deviceItems = emptyList(),
                showTitle = false,
                showPlaylists = false,
            )
        }
    }
}

/** The pages the rail's head switches between, as the phone's tab bar does. */
private enum class DesktopPage { HOME, SEARCH, LIBRARY, SETTINGS }

/** One row of that head: his icon, his label, the page it opens. */
@Composable
private fun RailNavItem(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(6.dp))
            .background(if (selected) BocchiColors.SurfaceHigher else BocchiColors.SurfaceHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (selected) BocchiColors.OnSurface else BocchiColors.OnSurfaceMuted,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) BocchiColors.OnSurface else BocchiColors.OnSurfaceMuted,
        )
    }
}

/**
 * What has been played, newest first, kept in the same preferences node the
 * folder comes from. Small on purpose: it is a history, not a log.
 */
private object History {
    private const val KEY = "history"
    private const val LIMIT = 40
    private fun node() = java.util.prefs.Preferences.userRoot().node("bocchi-desktop")

    fun load(): List<String> =
        node().get(KEY, "").split('\u0001').filter { it.isNotBlank() }

    fun record(path: String): List<String> {
        val next = (listOf(path) + load().filterNot { it == path }).take(LIMIT)
        node().put(KEY, next.joinToString("\u0001"))
        return next
    }
}

/**
 * Home's shelves, from the folder and the history behind it: what was played
 * recently, then the albums that are here. No account, so nothing invented.
 */
private fun homeShelves(
    tracks: List<Track>,
    history: List<String>,
    sort: LibrarySort = LibrarySort.DEFAULT,
    columns: Int = Int.MAX_VALUE,
): List<HomeShelf> {
    val byPath = tracks.associateBy { it.path }
    val recent = history.mapNotNull { byPath[it] }.take(10).map { it.toShelfItem() }
    val albums = tracks.groupBy { it.album.ifBlank { "—" } }.entries.toList()
        .sortedFor(sort) { it.key }
        .map { (album, list) ->
        ShelfItem(
            title = album,
            subtitle = songCount(list.size),
            thumbnailUrl = list.first().artUri,
            videoId = list.first().path,
            browseId = null,
        )
    }
    return buildList {
        if (recent.isNotEmpty()) add(HomeShelf(DesktopStrings.home_local_played, recent, layout = ShelfLayout.CARDS))
        add(HomeShelf(DesktopStrings.albums, albums, layout = ShelfLayout.CARDS))
        add(
            HomeShelf(
                DesktopStrings.songs,
                tracks.sortedFor(sort) { it.title }.map { it.toShelfItem() },
                layout = ShelfLayout.CARDS,
            ),
        )
    }.map { it.copy(items = it.items.take(columns)) }
}

/** "3 songs", in the app's own words: the number goes through its own format. */
private fun songCount(count: Int): String =
    String.format(java.util.Locale.ROOT, DesktopStrings.card_songs_format, count)

private fun Track.toShelfItem() = ShelfItem(
    title = title,
    subtitle = artist,
    thumbnailUrl = artUri,
    videoId = path,
    browseId = null,
)
