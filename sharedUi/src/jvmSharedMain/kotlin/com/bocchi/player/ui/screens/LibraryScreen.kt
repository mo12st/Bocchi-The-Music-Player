package com.bocchi.player.ui.screens

import com.bocchi.player.sharedui.resources.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import com.bocchi.player.ui.components.ShelfRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import coil3.compose.AsyncImage
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bocchi.player.data.YtMusicRepository
import com.bocchi.player.data.model.HomeShelf
import com.bocchi.player.data.model.LibraryPage
import com.bocchi.player.data.model.ShelfItem
import com.bocchi.player.data.model.ShelfKind
import com.bocchi.player.data.settings.LibraryViewType
import com.bocchi.player.data.model.UiState
import com.bocchi.player.data.settings.LibrarySort
import com.bocchi.player.ui.AppUi
import com.bocchi.player.ui.icons.BocchiIcons
import com.bocchi.player.ui.components.LIBRARY_GRID_SPACING
import com.bocchi.player.ui.components.LookChipRow
import com.bocchi.player.ui.components.contextClick
import com.bocchi.player.ui.components.longPressMenuClickable
import com.bocchi.player.ui.theme.LocalLibraryFeed
import com.bocchi.player.ui.components.MessageState
import com.bocchi.player.ui.components.PAGE_GUTTER
import com.bocchi.player.ui.components.PullToRefresh
import com.bocchi.player.ui.components.SearchPlayingBars
import com.bocchi.player.ui.components.SHELF_CARD_WIDTH
import com.bocchi.player.ui.components.libraryGrid
import com.bocchi.player.ui.components.librarySkeleton

/**
 * The signed-in library: the saved collections, as shelves of cards.
 *
 * Deliberately only the collections. This page used to end with two runs of
 * track rows — "Liked Music" and "Songs" — which are two overlapping answers
 * to the same question and read as one list that couldn't make up its mind: a
 * track that stopped being liked didn't leave the page, it moved down it, into
 * a section most people had taken for more of the same. Liked Music is a
 * playlist, and it is reached the way every other playlist here is, by opening
 * its card.
 *
 * The liked list is still fetched — it is what the rest of the app reads a
 * track's rating off (see MainViewModel's `likeStatuses`); it just isn't a
 * second place to browse it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    signedIn: Boolean,
    state: UiState<LibraryPage>,
    listState: LazyListState,
    onShelfItemClick: (ShelfItem) -> Unit,
    onShelfItemLongPress: (ShelfItem) -> Unit,
    onNewPlaylist: () -> Unit,
    onImportSpotifyPlaylist: (() -> Unit)? = null,
    /**
     * A shelf's "Show all" — every shelf's row here stops at five cards (see
     * [LibraryGridShelf]), so this is the only way to reach whatever didn't
     * fit.
     */
    onShowAll: (HomeShelf) -> Unit,
    /**
     * The way in to Replay at the head of the page — the row of Replay cards,
     * their placeholders while the history is read, or nothing at all.
     */
    replay: @Composable () -> Unit,
    onSignIn: () -> Unit,
    onRetry: () -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    pullState: PullToRefreshState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues,
    /**
     * The device's folders — downloads, local files, the remote libraries this
     * build supports — drawn as a list under the Replay cards. Built by the
     * app, since which of those exist is the platform's business.
     */
    links: List<LibraryLink>,
    /**
     * The "On device" shelf under that list: the releases kept on this device
     * whole. Left off the page entirely while there are none.
     */
    deviceItems: List<ShelfItem>,
    /** The big "Library" heading; the desktop's pages carry none. */
    showTitle: Boolean = true,
    /**
     * Shelves from the other sources, which only Mixed mode has: the device's
     * own albums and artists, and the Spotify account's playlists. They are
     * drawn above the account's own shelves, because in that mode this page is
     * the one place every source the mode mixes is meant to be visible at once
     * — not a YouTube Music library with the rest bolted underneath.
     */
    extraShelves: List<HomeShelf> = emptyList(),
    onExtraItemClick: (ShelfItem) -> Unit = {},
    onExtraItemLongPress: (ShelfItem) -> Unit = {},
    /** A Mixed shelf's "Show all", which opens the same grid page an account shelf does. */
    onExtraShowAll: ((HomeShelf) -> Unit)? = null,
    /**
     * A strip above the Replay row: the page's own numbers and the way to each
     * shelf, built by the app. Null draws nothing and leaves the page as it was.
     */
    header: (@Composable () -> Unit)? = null,
    /**
     * How his list lays the chosen shelf out: rows, or a grid of covers. Read by
     * the look that draws the page as one list, and ignored by every other look.
     */
    feedViewType: LibraryViewType = LibraryViewType.LIST,
    /** The listener's choice of the two, kept the way the folder pages keep theirs. */
    onFeedViewTypeChange: (LibraryViewType) -> Unit = {},
) {
    val pinnedPlaylists by AppUi.host.pinnedPlaylists.collectAsStateWithLifecycle()
    val onDevice = stringResource(Res.string.on_device)
    // His Library: the page's name and its one real control, the shelves as
    // chips, and the chosen shelf as a vertical list. Every other look keeps the
    // count tiles and the sideways shelves, because this is the only branch that
    // reads the look.
    val feedLook = LocalLibraryFeed.current
    // The shelves this page actually has, in the order it draws them, as the
    // chips' options. A shelf with nothing in it gets no chip: an empty chip
    // would open an empty list. Keyed on the titles, so a source change (a
    // different set of shelves) starts again at the first one.
    val feedShelves = remember(state, extraShelves, deviceItems, feedLook, onDevice) {
        if (!feedLook) {
            emptyList()
        } else {
            val own = (state as? UiState.Success)?.data?.shelves.orEmpty()
            val device = if (deviceItems.isEmpty()) {
                emptyList()
            } else {
                listOf(HomeShelf(title = onDevice, items = deviceItems))
            }
            (own + device + extraShelves).filter { it.items.isNotEmpty() }
        }
    }
    var feedIndex by remember(feedShelves.map { it.title }) { mutableIntStateOf(0) }
    // His magnifier is a filter over the rows already on the page: it opens a
    // field in the header row, narrows the chosen shelf as it is typed, and is
    // only offered when there is something to narrow.
    var feedSearching by rememberSaveable { mutableStateOf(false) }
    var feedQuery by rememberSaveable { mutableStateOf("") }
    PullToRefresh(
        refreshing = refreshing,
        onRefresh = onRefresh,
        state = pullState,
        modifier = modifier,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // His grid view uses the app's own card metrics, so a grid of covers
            // here is the same grid the library's Show all page draws.
            val feedGrid = libraryGrid(maxWidth - PAGE_GUTTER * 2)
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = contentPadding,
            ) {
            if (showTitle) {
                if (feedLook) {
                    item(key = "feed:header") {
                        LibraryFeedHeader(
                            title = stringResource(Res.string.library),
                            searching = feedSearching,
                            query = feedQuery,
                            onQueryChange = { feedQuery = it },
                            onSearchOpen = { feedSearching = true },
                            // Clearing the filter is what restores the rows, so the
                            // field's one action both empties it and leaves the
                            // mode: there is nothing left to filter once it is
                            // empty, and a second way out would be a second control
                            // for the same thing.
                            onSearchClear = {
                                feedQuery = ""
                                feedSearching = false
                            },
                            showControls = feedShelves.isNotEmpty(),
                            viewType = feedViewType,
                            onToggleView = {
                                onFeedViewTypeChange(
                                    if (feedViewType == LibraryViewType.GRID) {
                                        LibraryViewType.LIST
                                    } else {
                                        LibraryViewType.GRID
                                    },
                                )
                            },
                            onNewPlaylist = onNewPlaylist,
                        )
                    }
                } else {
                    item {
                        Text(
                            text = stringResource(Res.string.library),
                            style = MaterialTheme.typography.displayLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.padding(horizontal = PAGE_GUTTER, vertical = 8.dp),
                        )
                    }
                }
            }
            val headerContent = header
            // The count tiles and the sideways shelves are the app's page; under
            // his look the chips below do both jobs, so the slot is left empty.
            if (headerContent != null && !feedLook) {
                item(key = "header") { headerContent() }
            }
            if (feedLook) {
                if (feedShelves.isNotEmpty()) {
                    item(key = "feed:chips") {
                        LookChipRow(
                            options = feedShelves.map { it.title },
                            selectedIndex = feedIndex.coerceIn(0, feedShelves.lastIndex),
                            onSelect = { feedIndex = it },
                            modifier = Modifier.padding(
                                start = PAGE_GUTTER,
                                end = PAGE_GUTTER,
                                top = 8.dp,
                                bottom = 2.dp,
                            ),
                        )
                    }
                    val shelf = feedShelves[feedIndex.coerceIn(0, feedShelves.lastIndex)]
                    // The filter is over the rows this page already has: the
                    // chosen shelf, narrowed by what its own titles and second
                    // lines say. Nothing is fetched and nothing else is searched.
                    val query = feedQuery.trim()
                    val rows = if (query.isEmpty()) {
                        shelf.items
                    } else {
                        shelf.items.filter { item ->
                            item.title.contains(query, ignoreCase = true) ||
                                item.subtitle.contains(query, ignoreCase = true)
                        }
                    }
                    // The shelf says what it holds, so an artist's cover is drawn
                    // as a portrait because this is the Artists shelf - never
                    // because a name looks like one.
                    val artists = shelf.kind == ShelfKind.ARTISTS
                    if (rows.isEmpty()) {
                        item(key = "feed:no-matches") {
                            MessageState(stringResource(Res.string.library_no_matches, query))
                        }
                    } else if (feedViewType == LibraryViewType.GRID) {
                        // The same items, in the same order, as covers: the app's
                        // own library grid metrics, so this is the grid the Show
                        // all page draws rather than a second one invented here.
                        rows.chunked(feedGrid.columns).forEachIndexed { rowIndex, chunk ->
                            item(key = "feed:grid:$rowIndex") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = PAGE_GUTTER, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(LIBRARY_GRID_SPACING),
                                ) {
                                    chunk.forEach { item ->
                                        LibraryFeedTile(
                                            item = item,
                                            width = feedGrid.cardWidth,
                                            circular = artists,
                                            onClick = { onShelfItemClick(item) },
                                            onLongPress = { onShelfItemLongPress(item) },
                                        )
                                    }
                                    repeat(feedGrid.columns - chunk.size) {
                                        Spacer(Modifier.width(feedGrid.cardWidth))
                                    }
                                }
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = rows,
                            key = { index, item ->
                                "feed:${shelf.title}:${item.browseId ?: item.videoId ?: item.title}:$index"
                            },
                        ) { _, item ->
                            LibraryFeedRow(
                                item = item,
                                circular = artists,
                                onClick = { onShelfItemClick(item) },
                                onLongPress = { onShelfItemLongPress(item) },
                            )
                        }
                    }
                }
                // Replay stays on the page under this look, below the list: his
                // mockup has no such row, and dropping it would take the year
                // story off the only page that offers it.
                item(key = "replay") { replay() }
            } else {
                item(key = "replay") { replay() }
            }
            if (links.isNotEmpty()) {
                item(key = "links") { LibraryLinkList(links = links, onClick = onShelfItemClick) }
            }
            if (deviceItems.isNotEmpty() && !feedLook) {
                item(key = "shelf:$onDevice") {
                    val onDeviceShelf = HomeShelf(title = onDevice, items = deviceItems)
                    LibraryGridShelf(
                        shelf = onDeviceShelf,
                        onItemClick = onShelfItemClick,
                        onItemLongPress = onShelfItemLongPress,
                        onShowAll = { onShowAll(onDeviceShelf) },
                    )
                }
            }
            if (!feedLook) {
                extraShelves.forEach { shelf ->
                    item(key = "extra:${shelf.title}") {
                        LibraryGridShelf(
                            shelf = shelf,
                            onItemClick = onExtraItemClick,
                            onItemLongPress = onExtraItemLongPress,
                            onShowAll = onExtraShowAll?.let { show -> { show(shelf) } },
                        )
                    }
                }
            }
            if (!signedIn) {
                item(key = "shelf:$PLAYLISTS") {
                    val emptyPlaylists = HomeShelf(PLAYLISTS, emptyList())
                    PlaylistShelf(
                        shelf = emptyPlaylists,
                        onItemClick = onShelfItemClick,
                        onItemLongPress = onShelfItemLongPress,
                        onNewPlaylist = onNewPlaylist,
                        onImportSpotifyPlaylist = onImportSpotifyPlaylist,
                        onShowAll = { onShowAll(emptyPlaylists) },
                    )
                }
                item {
                    MessageState(
                        message = stringResource(Res.string.library_sign_in_description),
                        actionLabel = stringResource(Res.string.sign_in),
                        onAction = onSignIn,
                    )
                }
                return@LazyColumn
            }
            when (state) {
                is UiState.Loading -> librarySkeleton()
                is UiState.Error -> item {
                    MessageState(state.message, actionLabel = stringResource(Res.string.retry), onAction = onRetry)
                }
                is UiState.Success -> {
                    // Under his look the chips above are these shelves, shown one
                    // at a time and in full, so drawing the sideways rows as well
                    // would put the same collections on the page twice.
                    if (feedLook) return@LazyColumn
                    // A fresh account has no Playlists shelf at all, and that
                    // is exactly the account most in need of the button that
                    // makes one — so the row is drawn either way, empty but
                    // for the tile that creates the first playlist.
                    val shelves = state.data.shelves
                    if (shelves.none { it.title == PLAYLISTS }) {
                        item(key = "shelf:$PLAYLISTS") {
                            val emptyPlaylists = HomeShelf(PLAYLISTS, emptyList())
                            PlaylistShelf(
                                shelf = emptyPlaylists,
                                onItemClick = onShelfItemClick,
                                onItemLongPress = onShelfItemLongPress,
                                onNewPlaylist = onNewPlaylist,
                                onImportSpotifyPlaylist = onImportSpotifyPlaylist,
                                onShowAll = { onShowAll(emptyPlaylists) },
                            )
                        }
                    }
                    shelves.forEach { shelf ->
                        item(key = "shelf:${shelf.title}") {
                            if (shelf.title == PLAYLISTS) {
                                val pinnedFirst = shelf.pinnedFirst(pinnedPlaylists)
                                PlaylistShelf(
                                    shelf = pinnedFirst,
                                    onItemClick = onShelfItemClick,
                                    onItemLongPress = onShelfItemLongPress,
                                    onNewPlaylist = onNewPlaylist,
                                    onImportSpotifyPlaylist = onImportSpotifyPlaylist,
                                    onShowAll = { onShowAll(pinnedFirst) },
                                    pinnedPlaylists = pinnedPlaylists,
                                )
                            } else {
                                LibraryGridShelf(
                                    shelf = shelf,
                                    onItemClick = onShelfItemClick,
                                    onItemLongPress = onShelfItemLongPress,
                                    onShowAll = { onShowAll(shelf) },
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

/** One of the Library's folder rows: the page [item] opens, behind [icon]. */
/** [logo], when set, is drawn in place of [icon] — a service's own mark. */
data class LibraryLink(val item: ShelfItem, val icon: ImageVector, val logo: DrawableResource? = null)

/**
 * The folders as a plain list — icon, name, chevron, hairlines between — the
 * way a music app's library has always opened, rather than as cards that all
 * look alike because none of them has artwork.
 */
@Composable
private fun LibraryLinkList(links: List<LibraryLink>, onClick: (ShelfItem) -> Unit) {
    Column(Modifier.padding(top = 4.dp, bottom = 22.dp)) {
        links.forEachIndexed { index, link ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .clickable { onClick(link.item) }
                    .padding(horizontal = PAGE_GUTTER),
            ) {
                if (link.logo != null) {
                    // A mark, not a glyph: white on dark, black on light, with
                    // its cut-outs left clear.
                    Icon(
                        painter = painterResource(link.logo),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(LINK_ICON_SIZE),
                    )
                } else {
                    Icon(
                        imageVector = link.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(LINK_ICON_SIZE),
                    )
                }
                Spacer(Modifier.width(LINK_ICON_GAP))
                Text(
                    text = link.item.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = BocchiIcons.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .6f),
                    modifier = Modifier.size(20.dp),
                )
            }
            if (index < links.lastIndex) {
                HorizontalDivider(
                    modifier = Modifier.padding(start = PAGE_GUTTER + LINK_ICON_SIZE + LINK_ICON_GAP),
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
}

private val LINK_ICON_SIZE = 24.dp
private val LINK_ICON_GAP = 16.dp

/**
 * The one shelf on this page that can be written to: it leads with the tile
 * that creates a playlist, and holding a card gets rename and delete on top of
 * the queue actions every other shelf's menu offers.
 */
@Composable
private fun PlaylistShelf(
    shelf: HomeShelf,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
    onNewPlaylist: () -> Unit,
    onImportSpotifyPlaylist: (() -> Unit)? = null,
    onShowAll: () -> Unit,
    pinnedPlaylists: List<String> = emptyList(),
) {
    val creationCards: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(LIBRARY_GRID_SPACING)) {
            NewShelfCard(
                icon = BocchiIcons.Plus,
                label = stringResource(Res.string.new_playlist),
                subtitle = stringResource(Res.string.saved_to_youtube_music),
                onClick = onNewPlaylist,
            )
            if (onImportSpotifyPlaylist != null) {
                NewShelfCard(
                    icon = BocchiIcons.Download,
                    label = stringResource(Res.string.import_spotify),
                    subtitle = stringResource(Res.string.import_spotify_subtitle),
                    onClick = onImportSpotifyPlaylist,
                    logo = Res.drawable.spotify_logo,
                )
            }
        }
    }

    val hasPlaylists = shelf.items.isNotEmpty()

    LibraryGridShelf(
        shelf = shelf,
        onItemClick = onItemClick,
        onItemLongPress = onItemLongPress,
        onShowAll = onShowAll,
        pinnedPlaylists = pinnedPlaylists,
        leadingCard = if (!hasPlaylists) creationCards else null,
        trailingCard = if (hasPlaylists) creationCards else null,
    )
}

/** A Library shelf's preview row never swipes past this many cards. */
private const val LIBRARY_ROW_MAX_ITEMS = 5

/**
 * A Library shelf: a sideways-scrolling row of [SHELF_CARD_WIDTH] cards, the
 * same as every other shelf, but stopped at [LIBRARY_ROW_MAX_ITEMS] rather
 * than left to run the shelf's whole length — with a "Show all" beside the
 * title whenever there's more than that, opening the rest as a
 * vertically-scrolling grid instead. See [LibraryGridPage].
 *
 * [leadingCard], if given, occupies the first slot and counts against that
 * cap — see [PlaylistShelf].
 */
@Composable
fun LibraryGridShelf(
    shelf: HomeShelf,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
    /** Null on a shelf that has nowhere to send "Show all" — a Mixed shelf with no page of its own. */
    onShowAll: (() -> Unit)?,
    leadingCard: (@Composable () -> Unit)? = null,
    trailingCard: (@Composable () -> Unit)? = null,
    pinnedPlaylists: List<String> = emptyList(),
) {
    val extraCount = (if (leadingCard != null) 1 else 0) + (if (trailingCard != null) 1 else 0)
    val visibleItems = shelf.items.take((LIBRARY_ROW_MAX_ITEMS - extraCount).coerceAtLeast(0))
    val cardKeys = remember(visibleItems) { shelfCardKeys(visibleItems) }
    Column(Modifier.padding(bottom = 26.dp)) {
        SectionHeader(
            title = shelf.title,
            subtitle = shelf.subtitle,
            onShowAll = onShowAll?.takeIf { shelf.items.size + extraCount > LIBRARY_ROW_MAX_ITEMS },
        )
        ShelfRow(
            contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
            horizontalArrangement = Arrangement.spacedBy(LIBRARY_GRID_SPACING),
            flingBehavior = ScrollableDefaults.flingBehavior(),
        ) {
            leadingCard?.let { card -> item(key = "leading") { card() } }
            items(visibleItems.size, key = { cardKeys[it] }) { index ->
                val item = visibleItems[index]
                ShelfCard(
                    item = item,
                    onClick = { onItemClick(item) },
                    onLongPress = { onItemLongPress(item) },
                    isPinned = item.browseId != null && item.browseId in pinnedPlaylists,
                )
            }
            trailingCard?.let { card -> item(key = "trailing") { card() } }
        }
    }
}

/**
 * One key per card in a shelf row, unique however the cards repeat. A lazy row
 * throws on a key it has seen twice, and two cards can share a browse id (a
 * shelf that lists one twice) or, with none, a title. Prefixed so no card's
 * key can be the row's "leading" or "trailing" card's.
 */
internal fun shelfCardKeys(items: List<ShelfItem>): List<String> {
    val seen = HashMap<String, Int>()
    return items.map { item ->
        val base = "card:" + (item.browseId ?: item.videoId ?: item.title)
        val count = (seen[base] ?: 0) + 1
        seen[base] = count
        if (count == 1) base else "$base#$count"
    }
}

/**
 * Everything a Library shelf's "Show all" opens onto — the same cards, at the
 * same [libraryGrid] width, run down the screen instead of stopping at one row.
 */
@Composable
fun LibraryGridPage(
    shelf: HomeShelf,
    gridState: LazyGridState,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    onNewPlaylist: (() -> Unit)? = null,
) {
    // Re-read live rather than trusting [shelf] to already be sorted: this page
    // is opened from a snapshot (see `AppRoute.LibraryShowAll`), and a
    // pin toggled from this page's own long-press menu must move the card
    // immediately rather than waiting for the row underneath to be revisited.
    val pinnedPlaylists by AppUi.host.pinnedPlaylists.collectAsStateWithLifecycle()
    val librarySort by AppUi.host.librarySort.collectAsStateWithLifecycle()
    // Pinning wins over the default order, but an explicit sort is a stronger,
    // more deliberate signal than a pin and is left to reorder the whole grid,
    // pinned cards included.
    val sortedShelf = shelf.pinnedFirst(pinnedPlaylists).sortedForLibrary(librarySort)
    BoxWithConstraints(modifier.fillMaxSize()) {
        val grid = libraryGrid(maxWidth - PAGE_GUTTER * 2)
        LazyVerticalGrid(
            columns = GridCells.Fixed(grid.columns),
            state = gridState,
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(LIBRARY_GRID_SPACING),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier.padding(horizontal = PAGE_GUTTER),
        ) {
            if (onNewPlaylist != null) {
                item(key = "leading") {
                    NewShelfCard(
                        icon = BocchiIcons.Plus,
                        label = stringResource(Res.string.new_playlist),
                        subtitle = stringResource(Res.string.saved_to_youtube_music),
                        onClick = onNewPlaylist,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            items(sortedShelf.items, key = { it.browseId ?: it.title }) { item ->
                ShelfCard(
                    item = item,
                    onClick = { onItemClick(item) },
                    onLongPress = { onItemLongPress(item) },
                    modifier = Modifier.fillMaxWidth(),
                    isPinned = item.browseId != null && item.browseId in pinnedPlaylists,
                )
            }
        }
    }
}

/**
 * Moves whichever of this shelf's cards are in [pinned] to the front, in the
 * order they were pinned, leaving everything else in its existing order behind
 * them.
 *
 * A no-op on any shelf that isn't Playlists: [pinned] only ever holds playlist
 * browse ids, so an album or artist shelf never has a card that matches.
 */
private fun HomeShelf.pinnedFirst(pinned: List<String>): HomeShelf {
    if (pinned.isEmpty()) return this
    val byId = items.filter { it.browseId != null }.associateBy { it.browseId }
    val pinnedItems = pinned.mapNotNull { byId[it] }
    if (pinnedItems.isEmpty()) return this
    val pinnedSet = pinnedItems.toSet()
    return copy(items = pinnedItems + items.filter { it !in pinnedSet })
}

/**
 * A card's title is all a Library shelf carries, so [LibrarySort.DEFAULT] is
 * the only option that isn't alphabetical — everything else sorts on it.
 */
private fun HomeShelf.sortedForLibrary(sort: LibrarySort): HomeShelf = when (sort) {
    LibrarySort.DEFAULT -> this
    LibrarySort.TITLE_ASC -> copy(items = items.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }))
    LibrarySort.TITLE_DESC -> copy(
        items = items.sortedWith(compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.title }),
    )
}

/** The library feed whose cards are the account's own — see [PlaylistShelf]. */
private const val PLAYLISTS = YtMusicRepository.PLAYLISTS_SHELF

/**
 * His Library header: the page's name at the size a page header is, with the
 * page's own controls beside it.
 *
 * The magnifier is a filter over the rows already below it - it opens a field in
 * this row, the way the app's own search field looks, and narrows the chosen
 * shelf as the words are typed. It is drawn only when there is a shelf to
 * narrow. The one action in the field empties it and leaves the mode, which is
 * what restores the whole shelf.
 *
 * The grid/list button is his toggle, and it switches the same shelf between
 * rows and covers; the icon is the arrangement a tap would give you, as the
 * folder pages' own menu does. Nothing here opens another tab or another page.
 */
@Composable
fun LibraryFeedHeader(
    title: String,
    /**
     * A line under the name - the device page's song count. Null draws none, and
     * the header then stays the single line his mockup has.
     */
    subtitle: String? = null,
    searching: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onSearchOpen: () -> Unit,
    onSearchClear: () -> Unit,
    showControls: Boolean,
    viewType: LibraryViewType,
    onToggleView: () -> Unit,
    /** Null on a page with nothing to create - the device's own music, say. */
    onNewPlaylist: (() -> Unit)? = null,
    /** The page's own sort control, drawn between the name and the icons. */
    sortControl: (@Composable () -> Unit)? = null,
    /**
     * The header's own place on the page. The row has no inset of its own: a
     * page whose list already carries the top inset passes nothing here, and a
     * page whose list keeps only the bottom clearance passes the top inset
     * here. One of the two, never both.
     */
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    LaunchedEffect(searching) {
        if (searching) {
            focusRequester.requestFocus()
            keyboard?.show()
        }
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER)
            .heightIn(min = FEED_HEADER_ROW),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (searching) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(FEED_FIELD)
                    .clip(RoundedCornerShape(FEED_FIELD_CORNER))
                    .background(scheme.surfaceVariant)
                    .padding(start = 10.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(6.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(Res.string.library_filter_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onBackground),
                        cursorBrush = SolidColor(scheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(FEED_HEADER_ROW)
                        .clip(CircleShape)
                        .clickable {
                            focusManager.clearFocus()
                            keyboard?.hide()
                            onSearchClear()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(Res.string.clear),
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        } else {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 28.sp),
                    fontWeight = FontWeight.Bold,
                    color = scheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            sortControl?.invoke()
            if (showControls) {
                Box(
                    modifier = Modifier
                        .size(FEED_HEADER_ROW)
                        .clip(CircleShape)
                        .clickable(onClick = onToggleView),
                    contentAlignment = Alignment.Center,
                ) {
                    val grid = viewType == LibraryViewType.GRID
                    Icon(
                        imageVector = if (grid) BocchiIcons.ListView else BocchiIcons.GridView,
                        contentDescription = stringResource(
                            if (grid) Res.string.switch_to_list_view else Res.string.switch_to_grid_view,
                        ),
                        tint = scheme.onBackground,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(FEED_HEADER_ROW)
                        .clip(CircleShape)
                        .clickable(onClick = onSearchOpen),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = stringResource(Res.string.search),
                        tint = scheme.onBackground,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
        if (onNewPlaylist != null) {
            Box(
                modifier = Modifier
                    .size(FEED_HEADER_ROW)
                    .clip(CircleShape)
                    .clickable(onClick = onNewPlaylist),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = BocchiIcons.Plus,
                    contentDescription = stringResource(Res.string.new_playlist),
                    tint = scheme.onBackground,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
    }
}

/**
 * One row of his list: the release's own cover, its name, what it is, and the
 * chevron that says a tap opens it. The chevron is part of the row, not a second
 * control - the whole row is the tap target, and holding it still opens the same
 * menu the cards do.
 */
@Composable
fun LibraryFeedRow(
    item: ShelfItem,
    circular: Boolean,
    /**
     * The playing track, matched by the caller on the id it plays by - the same
     * match its own tap uses, so a filtered or reordered list cannot mark the
     * wrong song. False everywhere a row is not a track.
     */
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val playingLabel = stringResource(Res.string.now_playing)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // A floor, not a height: his row is 64dp, which is what a cover and
            // two lines of text measure. At a large text scale the words grow and
            // the row grows with them instead of cutting the second line.
            .heightIn(min = FEED_ROW)
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .contextClick(onLongPress)
            .padding(horizontal = PAGE_GUTTER),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(FEED_ART)
                .clip(if (circular) CircleShape else RoundedCornerShape(FEED_ART_CORNER))
                .background(scheme.surfaceVariant),
        ) {
            if (item.thumbnailUrl != null) {
                AsyncImage(
                    model = item.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            }
            // The app's own playing glyph, over the cover, exactly where a
            // track row draws it.
            if (isCurrent && isPlaying) {
                SearchPlayingBars(
                    Modifier
                        .align(Alignment.Center)
                        .semantics { contentDescription = playingLabel },
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                fontWeight = FontWeight.SemiBold,
                // The look's accent, the same ink a playing track row uses.
                color = if (isCurrent) scheme.primary else scheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // His second line is "Playlist · 128 songs". A shelf item carries what
            // it is - a playlist, an album, an artist - and no track count, so
            // this is that line as the data has it, and nothing when it has none.
            if (item.subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * One cell of his grid view: the same release as [LibraryFeedRow], drawn as a
 * cover with its name under it. Same item, same order, same tap and the same
 * long-press menu - only the arrangement differs.
 */
@Composable
fun LibraryFeedTile(
    item: ShelfItem,
    width: androidx.compose.ui.unit.Dp,
    circular: Boolean,
    /** The same match as the row's: the id the caller plays by, never a title. */
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val playingLabel = stringResource(Res.string.now_playing)
    Column(
        modifier = Modifier
            .width(width)
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .contextClick(onLongPress),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(if (circular) CircleShape else RoundedCornerShape(FEED_ART_CORNER))
                .background(scheme.surfaceVariant),
        ) {
            if (item.thumbnailUrl != null) {
                AsyncImage(
                    model = item.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            }
            if (isCurrent && isPlaying) {
                SearchPlayingBars(
                    Modifier
                        .align(Alignment.Center)
                        .semantics { contentDescription = playingLabel },
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (isCurrent) scheme.primary else scheme.onBackground,
            // Two lines here rather than the row's one: a cover is narrower than
            // the row's words, and a name cut after one line reads as a different
            // release.
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** His measurements: a 44dp header row, 64dp list rows, 56dp covers on an 8dp corner. */
private val FEED_HEADER_ROW = 44.dp
private val FEED_ROW = 64.dp
private val FEED_ART = 56.dp
private val FEED_ART_CORNER = 8.dp

/** The filter's field in the header row: his box, at the height of the row's controls. */
private val FEED_FIELD = 40.dp
private val FEED_FIELD_CORNER = 12.dp
