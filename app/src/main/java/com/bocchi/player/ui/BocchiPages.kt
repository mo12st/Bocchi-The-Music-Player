package com.bocchi.player.ui

import com.bocchi.player.data.stats.RankedEntry
import com.bocchi.player.ui.navigation.AppRoute
import com.bocchi.player.ui.replay.ReplayState
import com.bocchi.player.ui.MainViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import com.bocchi.player.R
import com.bocchi.player.data.model.HomeShelf
import com.bocchi.player.data.model.KeyedMix
import com.bocchi.player.data.model.ShelfItem
import com.bocchi.player.data.model.Song
import com.bocchi.player.data.model.TopPick
import com.bocchi.player.data.model.TopPickMood
import com.bocchi.player.data.model.UiState
import com.bocchi.player.data.stats.ReplaySummary
import com.bocchi.player.ui.components.BottomTab
import com.bocchi.player.ui.components.MixesEntryCard
import com.bocchi.player.ui.screens.ExploreScreen
import com.bocchi.player.ui.screens.HomeScreen
import com.bocchi.player.ui.screens.LibraryScreen
import com.bocchi.player.ui.screens.LibraryLink
import com.bocchi.player.ui.screens.LocalLibraryScreen
import com.bocchi.player.ui.components.LibraryHeader
import com.bocchi.player.ui.screens.LibraryReplayEntry
import com.bocchi.player.ui.replay.cards
import com.bocchi.player.ui.rememberDeviceShelves
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.bocchi.player.ui.screens.MixesScreen
import com.bocchi.player.ui.screens.ProfileScreen
import com.bocchi.player.ui.screens.ReplayYearBadge

/*
 * The pages the five-tab bar opened, lifted out of BocchiApp.
 *
 * BocchiApp is the one composable every page passes through, and it crossed the
 * JVM's 64KB method limit when the Profile page, Radio's page as a route and
 * Discover's new sections were written inside it. Each function here takes the
 * values its branch read and makes the calls its branch made, in the same order,
 * so the app behaves as it did and the compiler emits several methods instead of
 * one.
 *
 * The rule for the lambdas: the heavy ones live in here, where they are compiled
 * into their own methods, and the call site passes thin ones - a single call each.
 * A lambda left at the call site would put its bytecode back in BocchiApp, which
 * is the thing being moved.
 */

/**
 * Home's stories row: this device's own top artists, from the same summary the
 * Replay and Profile pages read. Empty until that read lands, which is why the
 * row is absent on a first run rather than a row of grey circles.
 */
@Composable
fun rememberHomeStories(summary: ReplaySummary?): List<ShelfItem> = remember(summary) {
    summary?.artists.orEmpty().take(12).map { artist ->
        ShelfItem(
            title = artist.title,
            subtitle = artist.subtitle.orEmpty(),
            thumbnailUrl = artist.artworkUrl,
            videoId = null,
            browseId = artist.browseId,
        )
    }
}

/**
 * The Library header's tiles: one per shelf that says what it holds, with the
 * count that shelf carries.
 *
 * The labels are resolved by the caller, which owns the string catalogues, so
 * this stays a pure list build.
 */
@Composable
fun rememberLibraryHeaderEntries(
    state: UiState<com.bocchi.player.data.model.LibraryPage>,
    playlistsLabel: String,
    albumsLabel: String,
    artistsLabel: String,
    onOpenShelf: (HomeShelf) -> Unit,
): List<com.bocchi.player.ui.components.LibraryHeaderEntry> =
    remember(state, playlistsLabel, albumsLabel, artistsLabel) {
        (state as? UiState.Success)?.data?.shelves.orEmpty()
            .filter { it.kind != null }
            .distinctBy { it.kind }
            .map { shelf ->
                com.bocchi.player.ui.components.LibraryHeaderEntry(
                    label = when (shelf.kind) {
                        com.bocchi.player.data.model.ShelfKind.PLAYLISTS -> playlistsLabel
                        com.bocchi.player.data.model.ShelfKind.ALBUMS -> albumsLabel
                        com.bocchi.player.data.model.ShelfKind.ARTISTS -> artistsLabel
                        null -> ""
                    },
                    count = shelf.items.size,
                    onClick = { onOpenShelf(shelf) },
                )
            }
    }

/** Radio's mixes, for Discover's first section, from the state Radio's page draws. */
@Composable
fun rememberMixItems(state: UiState<List<KeyedMix>>): List<ShelfItem> = remember(state) {
    (state as? UiState.Success)?.data.orEmpty().map { it.item }
}

/**
 * Home.
 *
 * The two heavy lambdas - what a card does, and what changing the source does -
 * live in here rather than at the call site, which is what takes their bytecode
 * out of BocchiApp. The call site hands in one call each: how to turn a shelf
 * item into a song, how to play one, how to open a page, and what to do when the
 * source picked needs an account.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomePage(
    state: UiState<List<HomeShelf>>,
    listState: LazyListState,
    currentSong: Song?,
    isPlaying: Boolean,
    signedIn: Boolean,
    onRequestSignIn: () -> Unit,
    homeSource: String,
    youtubeSource: String,
    mixedSource: String,
    onHomeSourceChange: (String) -> Unit,
    onSourceNeedsAccount: (String) -> Unit,
    continueItem: ShelfItem?,
    toSong: (ShelfItem) -> Song?,
    onPlaySong: (Song, String) -> Unit,
    onOpenDetail: (ShelfItem) -> Unit,
    onShelfLongPress: (ShelfItem) -> Unit,
    onRetry: () -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    pullState: PullToRefreshState,
    contentPadding: PaddingValues,
    onLoadMore: () -> Unit,
    loadingMore: Boolean,
    recentlyPlayedLoading: Boolean,
    topPicks: List<TopPick>?,
    topPicksLoading: Boolean,
    listenerName: String?,
    showTopPicks: Boolean,
    onTopPickClick: ((TopPick, String) -> Unit)?,
    onMoodClick: ((TopPickMood, String) -> Unit)?,
    showMoods: Boolean,
    onMoodsShowAll: () -> Unit,
    stories: List<ShelfItem>,
    artworkMotion: Boolean,
    replayYear: ReplayYearBadge?,
) {
    HomeScreen(
        state = state,
        listState = listState,
        currentSong = currentSong,
        isPlaying = isPlaying,
        title = stringResource(R.string.listen_now),
        signedIn = signedIn,
        onSignIn = onRequestSignIn,
        homeSource = homeSource,
        onHomeSourceChange = { source ->
            onHomeSourceChange(source)
            onSourceNeedsAccount(source)
        },
        continueItem = continueItem,
        onContinueClick = { item ->
            toSong(item)?.let { song -> onPlaySong(song, CONTINUE_SHELF) }
        },
        onItemClick = { item, shelfTitle ->
            val song = toSong(item)
            // Hoisted because ShelfItem lives in :shared, and Kotlin will not
            // smart-cast a public nullable property declared in another module.
            val browseId = item.browseId
            when {
                song != null -> onPlaySong(song, shelfTitle)
                browseId != null -> onOpenDetail(item)
            }
        },
        onItemLongPress = onShelfLongPress,
        onRetry = onRetry,
        refreshing = refreshing,
        onRefresh = onRefresh,
        pullState = pullState,
        contentPadding = contentPadding,
        onLoadMore = onLoadMore,
        loadingMore = loadingMore,
        recentlyPlayedLoading = recentlyPlayedLoading,
        // Top Picks and the mood cards are YouTube Music's: they show on its Home
        // and in Mixed, never on Local or Spotify.
        topPicks = if (homeSource == youtubeSource || homeSource == mixedSource) topPicks else null,
        topPicksLoading = topPicksLoading,
        listenerName = listenerName,
        // Neither shelf is drawn without its callback.
        onTopPickClick = onTopPickClick.takeIf { showTopPicks },
        onMoodClick = onMoodClick.takeIf { showMoods },
        onMoodsShowAll = onMoodsShowAll,
        stories = stories,
        onStoryClick = { story -> onOpenDetail(story) },
        artworkMotion = artworkMotion,
        replayYear = replayYear,
        onTopPickLongPress = { pick ->
            pick.browseId?.let { browseId ->
                onShelfLongPress(
                    ShelfItem(
                        title = pick.title,
                        subtitle = pick.artistName.orEmpty(),
                        thumbnailUrl = pick.images.firstOrNull(),
                        videoId = null,
                        browseId = browseId,
                    ),
                )
            }
        },
    )
}

/** The shelf name Home's continue banner plays under, as the banner itself has it. */
private const val CONTINUE_SHELF = "Continue listening"

/**
 * Radio's page, opened from Discover. Unchanged from the tab it used to be: the
 * same screen, the same arguments, and the same fetch on arrival, which the tab
 * used to do on selection.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MixesPage(
    title: String,
    state: UiState<List<KeyedMix>>,
    signedIn: Boolean,
    listState: LazyListState,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
    onRetry: () -> Unit,
    onSignIn: () -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    pullState: PullToRefreshState,
    contentPadding: PaddingValues,
    onShown: () -> Unit,
) {
    LaunchedEffect(Unit) { onShown() }
    MixesScreen(
        title = title,
        state = state,
        signedIn = signedIn,
        listState = listState,
        onItemClick = onItemClick,
        onItemLongPress = onItemLongPress,
        onRetry = onRetry,
        onSignIn = onSignIn,
        refreshing = refreshing,
        onRefresh = onRefresh,
        pullState = pullState,
        contentPadding = contentPadding,
    )
}

/**
 * Discover: the Explore page, with Radio as its first section when there are
 * mixes to show and the card that opens Radio's page when there are not.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverPage(
    state: UiState<List<com.bocchi.player.data.model.MoodGenreSection>>,
    listState: LazyListState,
    onCategoryClick: (com.bocchi.player.data.model.MoodGenre) -> Unit,
    onRetry: () -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    pullState: PullToRefreshState,
    contentPadding: PaddingValues,
    mixes: List<ShelfItem>,
    mixesTitle: String,
    onMixClick: (ShelfItem) -> Unit,
    onMixesSeeAll: () -> Unit,
    onOpenMixesPage: () -> Unit,
) {
    ExploreScreen(
        state = state,
        listState = listState,
        onCategoryClick = onCategoryClick,
        onRetry = onRetry,
        refreshing = refreshing,
        onRefresh = onRefresh,
        pullState = pullState,
        contentPadding = contentPadding,
        header = if (mixes.isEmpty()) {
            { MixesEntryCard(onClick = onOpenMixesPage) }
        } else {
            null
        },
        mixes = mixes,
        mixesTitle = mixesTitle,
        onMixClick = onMixClick,
        onMixesSeeAll = onMixesSeeAll,
    )
}

/** The Profile page: the listener's own numbers, and the way into the pages behind them. */
@Composable
fun ProfilePage(
    viewModel: MainViewModel,
    replay: ReplayState,
    listState: LazyListState,
    contentPadding: PaddingValues,
    onSignIn: () -> Unit,
) {
    // What the page reads, read here rather than computed at the call site:
    // every one of these used to be an expression inside BocchiApp.
    val signedIn by viewModel.signedIn.collectAsStateWithLifecycle()
    val account by viewModel.account.collectAsStateWithLifecycle()
    ProfileScreen(
        signedIn = signedIn,
        displayName = account?.name,
        memberSince = replay.memberSince,
        summary = replay.summary,
        loading = replay.loading,
        onSignIn = onSignIn,
        onOpenReplay = { viewModel.navigator.push(AppRoute.Replay) },
        onOpenHistory = { viewModel.navigator.push(AppRoute.History) },
        onOpenAccount = { viewModel.navigator.push(AppRoute.AccountScrobbling) },
        onOpenArtistAlbum = { entry ->
            entry.browseId?.let { browseId ->
                viewModel.openDetail(
                    browseId = browseId,
                    title = entry.title,
                    subtitle = entry.subtitle.orEmpty(),
                    thumbnailUrl = entry.artworkUrl,
                )
            }
        },
        listState = listState,
        contentPadding = contentPadding,
    )
}

/**
 * The bar's five destinations and the translation back to a tab.
 *
 * Held in one place because a position in the bar is not a tab index any more:
 * the bar draws Home, Search, Discover, Library, Profile while the pages behind
 * them keep their own numbers.
 */
class BottomBarState(
    val tabs: List<BottomTab>,
    val order: List<Int>,
    val selectedIndex: Int,
    val onTabSelected: (Int) -> Unit,
)

@Composable
fun rememberBottomBar(
    titles: List<BottomTab>,
    order: List<Int>,
    selectedTab: Int,
    onTabSelected: (Int) -> Unit,
): BottomBarState {
    val tabs = remember(titles, order) { order.map { titles[it] } }
    return BottomBarState(
        tabs = tabs,
        order = order,
        selectedIndex = order.indexOf(selectedTab).coerceAtLeast(0),
        onTabSelected = { position -> onTabSelected(order.getOrElse(position) { selectedTab }) },
    )
}

/**
 * The Library page, in all four shapes it has: the account's own shelves, Mixed
 * (the device's albums and artists and the Spotify playlists over them), Local
 * (the phone's files), and Spotify's own library.
 *
 * This is one function rather than four because the four share the header, the
 * Replay row and the folders row, and because the point of the move is to get
 * their lambdas out of BocchiApp, where they were compiled into a method that no
 * longer fits. Nothing about the four pages changed: same arguments, same order,
 * same callbacks.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryPage(
    context: android.content.Context,
    homeSource: String,
    localSource: String,
    mixedSource: String,
    mediaGranted: Boolean,
    signedIn: Boolean,
    holder: String,
    state: UiState<com.bocchi.player.data.model.LibraryPage>,
    listState: LazyListState,
    onShelfItemClick: (ShelfItem) -> Unit,
    onShelfItemLongPress: (ShelfItem) -> Unit,
    onNewPlaylist: () -> Unit,
    onImportSpotifyPlaylist: () -> Unit,
    onShowAll: (HomeShelf) -> Unit,
    onSignIn: () -> Unit,
    onRetry: () -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    pullState: PullToRefreshState,
    contentPadding: PaddingValues,
    currentSong: Song?,
    isPlaying: Boolean,
    onPlayFrom: (List<Song>, Int) -> Unit,
    onSongLongPress: (Song) -> Unit,
    localSort: com.bocchi.player.data.settings.LocalMusicSort,
    onLocalSortChange: (com.bocchi.player.data.settings.LocalMusicSort) -> Unit,
    replaySummary: ReplaySummary?,
    replayLoading: Boolean,
    replayMemberSince: String?,
    onOpenReplay: (com.bocchi.player.ui.replay.ReplayStoryPage) -> Unit,
) {
    if (homeSource == localSource || homeSource == mixedSource) {
        // The phone's own files, read once for both modes that show them: Local
        // lists every song, Mixed folds the same tags into its own page.
        var localSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
        LaunchedEffect(mediaGranted) {
            if (mediaGranted) {
                localSongs = runCatching {
                    com.bocchi.player.data.LocalMediaRepository.getLocalMusicEnriched(context)
                }.getOrDefault(emptyList())
            }
        }
        if (homeSource == mixedSource) {
            val mixedShelves = rememberMixedShelves(localSongs)
            LibraryScreen(
                signedIn = signedIn,
                state = state,
                listState = listState,
                onShelfItemClick = onShelfItemClick,
                onShelfItemLongPress = onShelfItemLongPress,
                onNewPlaylist = onNewPlaylist,
                onImportSpotifyPlaylist = onImportSpotifyPlaylist,
                onShowAll = onShowAll,
                header = {
                    LibraryHeader(
                        entries = rememberLibraryHeaderEntries(
                            state = state,
                            playlistsLabel = stringResource(R.string.playlists),
                            albumsLabel = stringResource(R.string.albums),
                            artistsLabel = stringResource(R.string.artists),
                            onOpenShelf = onShowAll,
                        ),
                    )
                },
                replay = {
                    LibraryReplayEntry(
                        cards = replaySummary?.takeUnless { it.isEmpty }?.cards(context).orEmpty(),
                        loading = replayLoading,
                        holder = holder,
                        memberSince = replayMemberSince,
                        onOpenReplay = onOpenReplay,
                    )
                },
                onSignIn = onSignIn,
                onRetry = onRetry,
                refreshing = refreshing,
                onRefresh = onRefresh,
                pullState = pullState,
                contentPadding = contentPadding,
                links = listOf(
                    LibraryLink(
                        item = ShelfItem(
                            title = context.getString(R.string.local_music),
                            subtitle = context.getString(R.string.audio_files_on_device),
                            thumbnailUrl = null,
                            videoId = null,
                            browseId = "local:all",
                        ),
                        icon = androidx.compose.material.icons.Icons.Rounded.Folder,
                    ),
                ),
                deviceItems = emptyList(),
                extraShelves = mixedShelves,
                onExtraItemClick = onShelfItemClick,
                onExtraItemLongPress = onShelfItemLongPress,
                onExtraShowAll = onShowAll,
            )
        } else {
            LocalLibraryScreen(
                songs = localSongs,
                sort = localSort,
                onSortChange = onLocalSortChange,
                listState = rememberLazyListState(),
                currentSong = currentSong,
                isPlaying = isPlaying,
                onSongClick = { list, index -> onPlayFrom(list, index) },
                onSongLongPress = { onSongLongPress(it) },
                onOpenFolders = {
                    onShelfItemClick(
                        ShelfItem(
                            title = context.getString(R.string.local_music),
                            subtitle = context.getString(R.string.audio_files_on_device),
                            thumbnailUrl = null,
                            videoId = null,
                            browseId = "local:all",
                        ),
                    )
                },
                contentPadding = contentPadding,
                extraShelves = rememberDeviceShelves(localSongs),
                onShelfItemClick = onShelfItemClick,
                onShelfItemLongPress = onShelfItemLongPress,
            )
        }
    } else {
        LibraryScreen(
            signedIn = signedIn,
            state = state,
            listState = listState,
            onShelfItemClick = onShelfItemClick,
            onShelfItemLongPress = onShelfItemLongPress,
            onNewPlaylist = onNewPlaylist,
            onImportSpotifyPlaylist = onImportSpotifyPlaylist,
            onShowAll = onShowAll,
            header = {
                LibraryHeader(
                    entries = rememberLibraryHeaderEntries(
                        state = state,
                        playlistsLabel = stringResource(R.string.playlists),
                        albumsLabel = stringResource(R.string.albums),
                        artistsLabel = stringResource(R.string.artists),
                        onOpenShelf = onShowAll,
                    ),
                )
            },
            replay = {
                LibraryReplayEntry(
                    cards = replaySummary?.takeUnless { it.isEmpty }?.cards(context).orEmpty(),
                    loading = replayLoading,
                    holder = holder,
                    memberSince = replayMemberSince,
                    onOpenReplay = onOpenReplay,
                )
            },
            onSignIn = onSignIn,
            onRetry = onRetry,
            refreshing = refreshing,
            onRefresh = onRefresh,
            pullState = pullState,
            contentPadding = contentPadding,
            links = emptyList(),
            deviceItems = emptyList(),
        )
    }
}

/** The Replay row's cards, from the same summary the Replay page and Profile draw. */
private fun replayCards(
    summary: ReplaySummary?,
    context: android.content.Context,
): List<com.bocchi.player.ui.replay.ReplayHeroCard> =
    summary?.takeUnless { it.isEmpty }?.cards(context).orEmpty()
