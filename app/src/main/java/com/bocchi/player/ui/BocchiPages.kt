package com.bocchi.player.ui

import com.bocchi.player.ui.SearchSource
import android.widget.Toast
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bocchi.player.data.model.BrowseItem
import com.bocchi.player.data.model.BrowseType
import com.bocchi.player.data.model.EntityType
import com.bocchi.player.data.model.PlaybackSourceType
import com.bocchi.player.data.model.SearchHistoryEntity
import com.bocchi.player.data.settings.AppSettings
import com.bocchi.player.data.sources.SourceRegistry
import com.bocchi.player.data.spotify.SPOTIFY_PAGE_PREFIX
import com.bocchi.player.data.stats.RankedEntry
import com.bocchi.player.playback.PlayerState
import com.bocchi.player.playback.QueueSource
import com.bocchi.player.ui.MainViewModel
import com.bocchi.player.ui.components.BrowseTarget
import com.bocchi.player.ui.components.LibraryHeader
import com.bocchi.player.ui.components.LookChipRow
import com.bocchi.player.ui.components.topBarHeight
import com.bocchi.player.ui.components.TopBarBandHold
import com.bocchi.player.ui.components.TopBarBandRun
import com.bocchi.player.ui.navigation.AppRoute
import com.bocchi.player.ui.rememberDeviceShelves
import com.bocchi.player.ui.replay.ReplayState
import com.bocchi.player.ui.replay.cards
import com.bocchi.player.ui.screens.LibraryScreen
import com.bocchi.player.ui.screens.LocalLibraryScreen
import com.bocchi.player.ui.screens.SearchScreen
import com.bocchi.player.ui.screens.SearchTile
import com.bocchi.player.ui.screens.SegmentedControl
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
import com.bocchi.player.ui.theme.LocalAppTokens
import com.bocchi.player.ui.theme.LocalStoriesRow
import com.bocchi.player.ui.theme.LocalSearchTiles
import com.bocchi.player.data.model.KeyedMix
import com.bocchi.player.data.model.ShelfKind
import com.bocchi.player.data.model.ShelfLayout
import com.bocchi.player.data.model.ShelfItem
import com.bocchi.player.data.model.Song
import com.bocchi.player.data.model.TopPick
import com.bocchi.player.data.model.TopPickMood
import com.bocchi.player.data.model.UiState
import com.bocchi.player.data.stats.ReplaySummary
import com.bocchi.player.ui.components.BottomTab
import com.bocchi.player.ui.components.MixesEntryCard
import com.bocchi.player.ui.screens.ExploreScreen
import com.bocchi.player.ui.screens.HomePost
import com.bocchi.player.ui.screens.HomeScreen
import com.bocchi.player.ui.screens.LibraryLink
import com.bocchi.player.ui.screens.LibraryReplayEntry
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

/** How many circles the row holds. */
private const val STORIES_MAX = 12

/**
 * Home's stories row: the circles above the post.
 *
 * Three sources, in this order and never mixed, so that every circle opens the
 * page its own source would open:
 *
 * 1. What this device has actually played, from the same Replay summary the
 *    Replay and Profile pages read. Only artists that carry a page id, because
 *    a circle nobody can open is worse than one that is not drawn.
 * 2. Nothing played yet, on Local or on Mixed: the device's own tagged artists,
 *    built by the very function the Library's artist cards are built by, so a
 *    circle lands on exactly the page that card opens.
 * 3. Nothing played yet on a catalogue source: that catalogue's own artist
 *    shelf, when the account has one. Spotify has no artist shelf, so its Home
 *    draws no row.
 *
 * Empty is a real answer at every step. A first run with an empty library gets
 * no row rather than a row of grey circles, and nothing here is a placeholder.
 */
@Composable
fun rememberHomeStories(
    summary: ReplaySummary?,
    homeSource: String,
    localSource: String,
    mixedSource: String,
    shelves: List<HomeShelf>,
    deviceSongs: List<Song>,
): List<ShelfItem> = remember(summary, homeSource, localSource, mixedSource, shelves, deviceSongs) {
    val played = summary?.artists.orEmpty()
        .filter { it.browseId != null }
        .take(STORIES_MAX)
        .map { artist ->
            ShelfItem(
                title = artist.title,
                subtitle = artist.subtitle.orEmpty(),
                thumbnailUrl = artist.artworkUrl,
                videoId = null,
                browseId = artist.browseId,
            )
        }
    when {
        played.isNotEmpty() -> played
        homeSource == localSource || homeSource == mixedSource ->
            LibraryShelves.localArtists(deviceSongs, "", "")?.items.orEmpty().take(STORIES_MAX)
        else -> shelves
            .firstOrNull { it.layout == ShelfLayout.CIRCLES || it.kind == ShelfKind.ARTISTS }
            ?.items.orEmpty()
            .filter { it.browseId != null }
            .take(STORIES_MAX)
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
    // The feed's first post: the first item of the first shelf that has one,
    // so the block at the top of Home is whatever the catalogue leads with and
    // not a card invented for the top of the page.
    val leadShelf = (state as? UiState.Success)?.data?.firstOrNull { it.items.isNotEmpty() }
    val leadItem = leadShelf?.items?.firstOrNull()
    // The look's own gradient, which this module can read and :shared cannot.
    val lookGradient = LocalAppTokens.current?.gradient.orEmpty()
    val feedHome = LocalStoriesRow.current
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
        // The post is the feed look's, like the stories row above it: every other
        // look keeps Home's own order, which opens on the heading and whatever is
        // already playing rather than on one item drawn as a social post.
        post = if (feedHome && leadShelf != null && leadItem != null) {
            HomePost(
                title = leadItem.title,
                subtitle = leadItem.subtitle.ifBlank { leadShelf.title },
                artworkUrl = leadItem.thumbnailUrl,
                // His chip is the track's running time. An item that is not a
                // track has none, and the chip is left off rather than filled
                // with a number that means nothing.
                duration = toSong(leadItem)?.durationText,
                onPlay = { toSong(leadItem)?.let { song -> onPlaySong(song, leadShelf.title) } },
                onMore = { onShelfLongPress(leadItem) },
            )
        } else {
            null
        },
        lookGradient = lookGradient,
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
    onSwitchAccount: () -> Unit = {},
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
        onSwitchAccount = onSwitchAccount,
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
                // The same list/grid choice the account's own page keeps: this is
                // the same page, with the device's shelves as its chips.
                feedViewType = AppSettings.libraryViewType.collectAsStateWithLifecycle().value,
                onFeedViewTypeChange = { AppSettings.setLibraryViewType(it) },
                header = {
                    LibraryHeader(
                        entries = rememberLibraryHeaderEntries(
                            state = state,
                            playlistsLabel = stringResource(R.string.playlists),
                            albumsLabel = stringResource(R.string.albums),
                            artistsLabel = stringResource(R.string.artists),
                            onOpenShelf = onShowAll,
                        ),
                        title = stringResource(R.string.library),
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
                title = stringResource(R.string.library),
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
                // The same setting the Local Music folder's own menu writes, so
                // the device's music has one answer to rows or covers.
                feedViewType = AppSettings.localMusicViewType.collectAsStateWithLifecycle().value,
                onFeedViewTypeChange = { AppSettings.setLocalMusicViewType(it) },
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
            // The page's own list/grid choice, kept where the folder pages keep
            // theirs. Read by the look that draws the page as one list.
            feedViewType = AppSettings.libraryViewType.collectAsStateWithLifecycle().value,
            onFeedViewTypeChange = { AppSettings.setLibraryViewType(it) },
            header = {
                LibraryHeader(
                    entries = rememberLibraryHeaderEntries(
                        state = state,
                        playlistsLabel = stringResource(R.string.playlists),
                        albumsLabel = stringResource(R.string.albums),
                        artistsLabel = stringResource(R.string.artists),
                        onOpenShelf = onShowAll,
                    ),
                    title = stringResource(R.string.library),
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

/**
 * Search, wired to the view model here rather than at the call site.
 *
 * The screen itself lives in sharedUi, which cannot see the view model, so the
 * reading and the callbacks that compose it live in this module instead. What
 * travels is only what this wrapper cannot know: the player's own state, the
 * activity's callbacks and the remembered list state.
 */
@Composable
fun SearchPage(
    viewModel: MainViewModel,
    player: PlayerState,
    playRadio: (Song, QueueSource) -> Unit,
    playFrom: (List<Song>, Int, QueueSource) -> Unit,
    play: (List<Song>, Int) -> Unit,
    openSongMenu: (Song) -> Unit,
    openBrowseMenu: (BrowseTarget) -> Unit,
    onSongSwipe: (Song) -> Unit,
    searchListState: LazyListState,
    searchFocusRequested: Boolean,
    onFocusHandled: () -> Unit,
    searchLabel: String,
    playlistTarget: Song?,
    blockedAddonSong: Song?,
    onBlockedSongClick: (Song) -> Unit,
    onSearchSourceChange: (SearchSource) -> Unit,
    /**
     * A tile on the empty page opens its mood's own page. That page is drawn on
     * the Discover tab, so the call site moves the tab with the selection rather
     * than leaving the bar showing a title nothing renders.
     */
    onOpenMood: (com.bocchi.player.data.model.MoodGenre) -> Unit,
    listPadding: PaddingValues,
    downloadIdFor: (String?) -> String?,
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val searchHistory by viewModel.searchHistory.collectAsStateWithLifecycle()
    val searchSuggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val spotifySearchHits by viewModel.spotifyHits.collectAsStateWithLifecycle()
    val addonResults by viewModel.addonResults.collectAsStateWithLifecycle()
    val libraryResults by viewModel.libraryResults.collectAsStateWithLifecycle()
    val searchLoadingMore by viewModel.searchLoadingMore.collectAsStateWithLifecycle()
    val searchScrollReset by viewModel.searchScrollReset.collectAsStateWithLifecycle()
    val searchSource by viewModel.searchSource.collectAsStateWithLifecycle()
    // His Search page: the sources as chips, and the page's own moods and genres
    // as the tile grid an empty page opens on. Both read the same look decision
    // Home's circles do, so every other look keeps the segmented control and the
    // empty message it had, and nothing else on the page moves.
    val tileSearch = LocalSearchTiles.current
    val explore by viewModel.explore.collectAsStateWithLifecycle()
    // The field gives up focus with the tap, so the keyboard comes down before the
    // tab moves rather than sitting over the page the tile opened.
    val focusManager = LocalFocusManager.current
    val tiles = if (tileSearch) {
        (explore as? UiState.Success<List<com.bocchi.player.data.model.MoodGenreSection>>)
            ?.data
            ?.flatMap { section -> section.items }
            ?.map { item ->
                SearchTile(
                    label = item.title,
                    artworkUrl = item.thumbnailUrl,
                    color = item.stripeColor,
                    onClick = {
                        focusManager.clearFocus()
                        onOpenMood(item)
                    },
                )
            }
            ?.takeIf { it.isNotEmpty() }
    } else {
        null
    }
    // The grid is Discover's own data, so Search asks for it the way Discover
    // does the first time it is shown. The request is idempotent, so a page that
    // was already loaded is left alone and a first visit to Search still fills.
    LaunchedEffect(tileSearch) {
        if (tileSearch) viewModel.onExploreShown()
    }
    val context = LocalContext.current
    val addonCeiling = AppSettings.ceilingFor(
        wifi = AppSettings.audioQualityWifi.collectAsStateWithLifecycle().value,
        cellular = AppSettings.audioQualityCellular.collectAsStateWithLifecycle().value,
        metered = AppSettings.meteredConnection.collectAsStateWithLifecycle().value,
        override = AppSettings.streamCeilingOverride.collectAsStateWithLifecycle().value,
    )

    // The one place a search hit is played and recorded. It used to be written
    // out three times inside BocchiApp, once per entry point.
    fun playSearchHit(song: Song) {
        viewModel.recordEntity(SearchHistoryEntity(
            id = song.videoId,
            title = song.title,
            subtitle = song.artist.ifEmpty { "" },
            artworkUrl = song.thumbnailUrl,
            entityType = EntityType.TRACK,
        ))
        playRadio(song, QueueSource(searchLabel, PlaybackSourceType.SEARCH))
    }
    SearchScreen(
                                query = query,
                                onQueryChange = viewModel::onQueryChange,
                                filter = filter,
                                currentSong = player.song,
                                isPlaying = player.isPlaying,
                                onFilterChange = viewModel::onFilterChange,
                                results = results,
                                loadingMore = searchLoadingMore,
                                onLoadMore = viewModel::loadMoreSearchResults,
                                listState = searchListState,
                                scrollResetTrigger = searchScrollReset,
                                focusRequested = searchFocusRequested,
                                onFocusHandled = onFocusHandled,
                                // Search hits are alternatives to each other, not a running
                                // order — play the one tapped and build a station from it.
                                onSongClick = { songs, index -> songs.getOrNull(index)?.let { playSearchHit(it) } }, onSongLongPress = openSongMenu,
                                onSongSwipe = onSongSwipe,
                                onTopResultPlay = { playSearchHit(it) }, onTopResultPlaylist = { playSearchHit(it) }, onBrowseClick = { item ->
                                    viewModel.recordEntity(SearchHistoryEntity(
                                        id = item.browseId ?: "",
                                        title = item.title,
                                        subtitle = item.subtitle.ifBlank { "" },
                                        artworkUrl = item.thumbnailUrl,
                                        entityType = when (item.type) {
                                            BrowseType.ALBUM -> EntityType.ALBUM
                                            BrowseType.ARTIST -> EntityType.ARTIST
                                            BrowseType.PLAYLIST -> EntityType.PLAYLIST
                                            BrowseType.OTHER -> EntityType.OTHER
                                        },
                                    ))
                                    viewModel.openDetail(
                                        browseId = item.browseId,
                                        title = item.title,
                                        subtitle = item.subtitle,
                                        thumbnailUrl = item.thumbnailUrl,
                                        type = item.type,
                                    )
                                },
                                onBrowseLongPress = { item ->
                                    // A search row does say what it is, so its own type is
                                    // better than what the browse id can be read to mean.
                                    if (item.type != BrowseType.ARTIST) {
                                        openBrowseMenu(
                                            BrowseTarget(
                                                browseId = item.browseId,
                                                title = item.title,
                                                subtitle = item.subtitle,
                                                thumbnailUrl = item.thumbnailUrl,
                                                type = item.type,
                                                downloadId = downloadIdFor(item.browseId),
                                            ),
                                        )
                                    }
                                },
                                history = searchHistory,
                                suggestions = searchSuggestions,
                                typeaheadResults = viewModel.typeaheadResults.collectAsStateWithLifecycle().value,
                                onSubmit = viewModel::submitSearch,
                                // Suggestions land in search history via searchFor → recordSearch.
                                // History items (onHistoryClick) navigate/play without re-logging.
                                onSuggestionClick = viewModel::searchFor,
                                onHistoryClick = { entity ->
                                    // Tap a history entity: navigate to it or play it directly.
                                    // Do NOT recordEntity here — tapping an existing history item
                                    // must not update its timestamp and push it to the top.
                                    when (entity.entityType) {
                                        EntityType.TRACK -> {
                                            // Play the track by its video id
                                            playRadio(
                                                com.bocchi.player.data.model.Song(
                                                    videoId = entity.id,
                                                    title = entity.title,
                                                    artist = entity.subtitle,
                                                    thumbnailUrl = entity.artworkUrl,
                                                ),
                                                QueueSource(entity.title, PlaybackSourceType.SEARCH),
                                            )
                                        }
                                        EntityType.ALBUM, EntityType.ARTIST, EntityType.PLAYLIST, EntityType.OTHER -> {
                                            viewModel.openDetail(
                                                browseId = entity.id,
                                                title = entity.title,
                                                subtitle = entity.subtitle,
                                                thumbnailUrl = entity.artworkUrl,
                                            )
                                        }
                                    }
                                },
                                onHistoryRemove = viewModel::removeSearch,
                                onHistoryClear = viewModel::clearSearchHistory,
                                onTypeaheadLongPress = openSongMenu,
                                contentPadding = listPadding,
                                // Snug under the bar rather than a page's breathing
                                // gap below it: the field is in the bar (see the bar's
                                // accessory), so what comes next is the field's own
                                // suggestions and filters, and a gap reads as a break.
                                // Under his look the bar's own band runs past the bar
                                // and fades, so the chips start where the fade ends
                                // instead of with their top hidden under it.
                                topPadding = topBarHeight() + if (tileSearch) {
                                    TopBarBandHold + TopBarBandRun
                                } else {
                                    4.dp
                                },
                                showField = false,
                                tiles = tiles,
                                // The settings page's own two-state selector, so the
                                // app has one look for "pick one of these".
                                sourceSwitcher = {
                                    val sources = listOf(
                                        stringResource(R.string.search_source_youtube),
                                        stringResource(R.string.search_source_device),
                                        stringResource(R.string.search_source_spotify),
                                        stringResource(R.string.search_source_addons),
                                    )
                                    // His row of loose chips for the same four
                                    // sources: same list, same callback, his shape.
                                    // The segmented control is the app's own and
                                    // stays for every other look.
                                    if (tileSearch) {
                                        LookChipRow(
                                            options = sources,
                                            selectedIndex = searchSource.ordinal,
                                            onSelect = { index ->
                                                onSearchSourceChange(SearchSource.entries[index])
                                            },
                                        )
                                    } else {
                                        SegmentedControl(
                                            options = sources,
                                            selectedIndex = searchSource.ordinal,
                                            onSelect = { index ->
                                                onSearchSourceChange(SearchSource.entries[index])
                                            },
                                        )
                                    }
                                },
                                searchingLibrary = searchSource == SearchSource.DEVICE,
                                libraryResults = libraryResults,
                                searchingSpotify = searchSource == SearchSource.SPOTIFY,
                                spotifyResults = spotifySearchHits,
                                onSpotifyPlaylistClick = { playlist ->
                                    viewModel.openDetail(
                                        browseId = SPOTIFY_PAGE_PREFIX + playlist.id,
                                        title = playlist.name,
                                        subtitle = playlist.owner.orEmpty(),
                                        thumbnailUrl = playlist.imageUrl,
                                    )
                                },
                                onSpotifyTrackClick = { track ->
                                    viewModel.playSpotifyTrack(track) { song ->
                                        if (song == null) {
                                            Toast.makeText(context, R.string.spotify_no_match, Toast.LENGTH_SHORT).show()
                                        } else {
                                            playFrom(
                                                listOf(song),
                                                0,
                                                QueueSource(
                                                    context.getString(R.string.search_source_spotify),
                                                    PlaybackSourceType.BROWSE,
                                                    "spotify:search",
                                                ),
                                            )
                                        }
                                    }
                                },
                                onSpotifyArtistClick = { artist ->
                                    viewModel.openMatchedSpotifyBrowse(artist.name, null, true, artist.imageUrl) {
                                        Toast.makeText(context, R.string.spotify_no_match, Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onSpotifyAlbumClick = { album ->
                                    viewModel.openMatchedSpotifyBrowse(album.name, album.artist, false, album.imageUrl) {
                                        Toast.makeText(context, R.string.spotify_no_match, Toast.LENGTH_SHORT).show()
                                    }
                                },
                                searchingAddons = searchSource == SearchSource.ADDONS,
                                addonResults = addonResults,
                                isBlocked = { song ->
                                    val configId = SourceRegistry.parseTrackKey(song.videoId)?.first
                                    !SourceRegistry.permitsForPlayback(configId, addonCeiling)
                                },
                                onBlockedSongClick = onBlockedSongClick,
                                addonHistory =viewModel.addonSearchHistory.collectAsStateWithLifecycle().value,
                                onAddonHistoryClick = { term ->
                                    viewModel.onQueryChange(term)
                                    viewModel.submitSearch()
                                },
                                onAddonHistoryRemove = viewModel::removeAddonSearch,
                                onAddonHistoryClear = viewModel::clearAddonSearchHistory,
                                // The same queue opening the Local Music folder and
                                // tapping the row there would give.
                                onLibrarySongClick = { songs, index ->
                                    playFrom(
                                        songs,
                                        index,
                                        if (searchSource == SearchSource.ADDONS) {
                                            QueueSource(
                                                context.getString(R.string.search_source_addons),
                                                PlaybackSourceType.BROWSE,
                                                "addons:search",
                                            )
                                        } else {
                                            QueueSource(
                                                context.getString(R.string.local_music),
                                                PlaybackSourceType.BROWSE,
                                                "local:all",
                                            )
                                        },
                                    )
                                },
                            )
}
