package com.bocchi.player.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.bocchi.player.R
import com.bocchi.player.data.model.HomeShelf
import com.bocchi.player.data.model.ShelfItem
import com.bocchi.player.data.model.ShelfKind
import com.bocchi.player.data.model.Song
import com.bocchi.player.data.settings.LibraryViewType
import com.bocchi.player.data.settings.LocalMusicSort
import com.bocchi.player.data.sortedForLibrary
import com.bocchi.player.ui.components.AlphabetIndex
import com.bocchi.player.ui.components.alphabetIndex
import com.bocchi.player.ui.components.LIBRARY_GRID_SPACING
import com.bocchi.player.ui.components.LookChipRow
import com.bocchi.player.ui.components.MessageState
import com.bocchi.player.ui.components.PAGE_GUTTER
import com.bocchi.player.ui.components.SongRow
import com.bocchi.player.ui.components.libraryGrid
import com.bocchi.player.ui.theme.LocalLibraryFeed
import com.bocchi.player.sharedui.resources.Res as SharedRes
import com.bocchi.player.sharedui.resources.library_no_matches

/**
 * The Library tab when the catalogue is the phone's own files.
 *
 * Every song on the device in one list, in the order the sort menu says. The
 * order is the same setting a Local Music folder's top bar writes, so changing
 * it here changes it there: one answer to "how do I like my songs sorted".
 */
@Composable
fun LocalLibraryScreen(
    songs: List<Song>,
    sort: LocalMusicSort,
    onSortChange: (LocalMusicSort) -> Unit,
    listState: LazyListState,
    currentSong: Song?,
    isPlaying: Boolean,
    onSongClick: (List<Song>, Int) -> Unit,
    onSongLongPress: (Song) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    /** What a row's ⋮ does, when it should differ from holding the row. */
    onSongMore: ((Song) -> Unit)? = null,
    /** The way into the folders page: artists, albums, playlists and directories. */
    onOpenFolders: (() -> Unit)? = null,
    /**
     * The device's albums and artists, as the cards the rest of the app draws
     * for a collection. Empty when the tags name nothing worth a shelf, which
     * is what a folder of loose files looks like.
     */
    title: String = "",
    extraShelves: List<HomeShelf> = emptyList(),
    onShelfItemClick: (ShelfItem) -> Unit = {},
    onShelfItemLongPress: (ShelfItem) -> Unit = {},
    /**
     * How his page lays the chosen section out, and the listener's choice of the
     * two. Kept in the same setting the Local Music folder's own menu writes, so
     * the device's music has one answer to "rows or covers" rather than two.
     */
    feedViewType: LibraryViewType = LibraryViewType.LIST,
    onFeedViewTypeChange: (LibraryViewType) -> Unit = {},
) {
    val sorted = remember(songs, sort) { songs.sortedForLibrary(sort) }
    // The look's own page for the device's music. Every other look keeps the
    // header, the shelves and the alphabet strip below exactly as they are.
    if (LocalLibraryFeed.current) {
        LocalLibraryFeed(
            title = title,
            sorted = sorted,
            extraShelves = extraShelves,
            sort = sort,
            onSortChange = onSortChange,
            listState = listState,
            currentSong = currentSong,
            isPlaying = isPlaying,
            onSongClick = onSongClick,
            onSongLongPress = onSongLongPress,
            onShelfItemClick = onShelfItemClick,
            onShelfItemLongPress = onShelfItemLongPress,
            contentPadding = contentPadding,
            viewType = feedViewType,
            onViewTypeChange = onFeedViewTypeChange,
        )
        return
    }
    Column(modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = PAGE_GUTTER,
                    // The chevron sits at the end of the row, so the row has to
                    // end where the gutter does: four pixels short of it cut the
                    // chevron in half.
                    end = PAGE_GUTTER,
                    top = contentPadding.calculateTopPadding() + 2.dp,
                    bottom = 2.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
            if (title.isNotEmpty()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = pluralStringResource(R.plurals.song_count_plural, sorted.size, sorted.size),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            }
            Spacer(Modifier.weight(1f))
            // The count and the order, nothing else: the "Local Music" label
            // that used to sit here took the width the sort control needed, and
            // in Arabic the full order name wrapped letter by letter over four
            // lines and ran into the header above it.
            LocalSortControl(sort = sort, onSortChange = onSortChange)
        }
        // The letters down the edge only make sense while the list runs A to Z,
        // so the strip is built from the same sorted list the rows come from and
        // slides away when the order is a date.
        val (indexLetters, indexStarts) = remember(sorted) { sorted.alphabetIndex() }
        val alphabetical = sort == LocalMusicSort.TITLE_ASC || sort == LocalMusicSort.TITLE_DESC
        val stripShowing = alphabetical && indexLetters.size > 1
        // The shelves above the songs are one row each, so the songs start after them.
        val songOffset = extraShelves.size + if (sorted.isEmpty()) 1 else 0
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
        // The top padding already sits above the header; the list keeps only the
        // bottom clearance for the mini player and tab bar, so no gap is doubled.
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
        ) {
            // The collections first, in the same cards the account's library
            // uses, so this page reads as a library rather than a file dump:
            // a phone's tags do name albums and artists, and until now the only
            // way to see them was to leave the tab for the folders page.
            extraShelves.forEach { shelf ->
                item(key = "shelf:${shelf.title}") {
                    LibraryGridShelf(
                        shelf = shelf,
                        onItemClick = onShelfItemClick,
                        onItemLongPress = onShelfItemLongPress,
                        onShowAll = null,
                    )
                }
            }
            if (sorted.isEmpty()) {
                item(key = "empty") {
                    MessageState(stringResource(R.string.home_local_empty))
                }
            } else {
                itemsIndexed(sorted, key = { _, song -> song.videoId }) { index, song ->
                    // While the letters are showing they take the strip's width
                    // off the end of a song row, so the row's three-dot button
                    // is never underneath the strip. The shelves above keep the
                    // full width: padding the whole list cut their cards short
                    // of the screen edge instead of letting them peek off it.
                    // 26dp of strip plus the 8dp it is inset by, so a row ends
                    // before the gutter rather than under it.
                    Box(Modifier.absolutePadding(right = if (stripShowing) 34.dp else 0.dp)) {
                        SongRow(
                            song = song,
                            onClick = { onSongClick(sorted, index) },
                            onLongPress = { onSongLongPress(song) },
                            onMore = onSongMore?.let { more -> { more(song) } },
                            isCurrent = currentSong?.videoId == song.videoId,
                            isPlaying = isPlaying && currentSong?.videoId == song.videoId,
                        )
                    }
                }
            }
        }
        AlphabetStrip(
            visible = stripShowing,
            // Kept a clear step in from the glass: flush against the edge the
            // pill's own rounded ends were cut off by the screen.
            modifier = Modifier
                // Pinned to the physical right in Arabic too, by instruction:
                // Start is the right edge in RTL, End the left.
                .align(
                    if (LocalLayoutDirection.current == LayoutDirection.Rtl) {
                        Alignment.BottomStart
                    } else {
                        Alignment.BottomEnd
                    },
                )
                .absolutePadding(
                    right = 8.dp,
                    bottom = contentPadding.calculateBottomPadding() + 16.dp,
                ),
            letters = indexLetters,
            songStarts = indexStarts,
            songOffset = songOffset,
            listState = listState,
            songCount = sorted.size,
        )
        }
    }
}

/**
 * The letter strip, with its own slide so it leaves rather than vanishes when
 * the order stops being alphabetical. Kept out of the page's Column scope on
 * purpose: inside that scope the call resolves to the Column's own
 * AnimatedVisibility, which cannot be placed in the Box the strip sits in.
 */
@Composable
private fun AlphabetStrip(
    visible: Boolean,
    modifier: Modifier = Modifier,
    letters: List<String>,
    songStarts: List<Int>,
    songOffset: Int,
    listState: LazyListState,
    songCount: Int = -1,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(170)) + slideInHorizontally(tween(190)) { it / 2 },
        exit = fadeOut(tween(150)) + slideOutHorizontally(tween(170)) { it / 2 },
    ) {
        AlphabetIndex(
            letters = letters,
            songStarts = songStarts,
            songOffset = songOffset,
            listState = listState,
            songCount = songCount,
        )
    }
}

/** The order control this page has always had, lifted out so his header can hold it. */
@Composable
private fun LocalSortControl(sort: LocalMusicSort, onSortChange: (LocalMusicSort) -> Unit) {
    var pickSort by remember { mutableStateOf(false) }
    Box {
        TextButton(
            onClick = { pickSort = true },
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
        ) {
            Icon(
                Icons.Rounded.Sort,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = sort.compactLabel(),
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                Icons.Rounded.ExpandMore,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
        }
        DropdownMenu(expanded = pickSort, onDismissRequest = { pickSort = false }) {
            LocalMusicSort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.localizedLabel()) },
                    onClick = {
                        pickSort = false
                        onSortChange(option)
                    },
                )
            }
        }
    }
}

/**
 * One section of the device's library as his page shows it: the tags' own
 * collections, and the songs themselves.
 *
 * [isSongs] is what tells the rows apart, because a song is played where a
 * collection is opened. It is never inferred from a name.
 */
private class LocalFeedSection(
    val title: String,
    val kind: ShelfKind?,
    val items: List<ShelfItem>,
    val isSongs: Boolean,
)

/**
 * His Library on the device's own music.
 *
 * The same page as the account's, over the sections this one really has: the
 * albums and artists the files' tags name, in the order the page draws them,
 * then the songs. The chosen section is drawn whole - his rows, or covers with
 * the name beneath - and the filter narrows that section as it is typed. The
 * sort, the count and the empty state are the page's own; the sort still
 * decides the songs' order because the rows come from the same sorted list.
 */
@Composable
private fun LocalLibraryFeed(
    title: String,
    sorted: List<Song>,
    extraShelves: List<HomeShelf>,
    sort: LocalMusicSort,
    onSortChange: (LocalMusicSort) -> Unit,
    listState: LazyListState,
    currentSong: Song?,
    isPlaying: Boolean,
    onSongClick: (List<Song>, Int) -> Unit,
    onSongLongPress: (Song) -> Unit,
    onShelfItemClick: (ShelfItem) -> Unit,
    onShelfItemLongPress: (ShelfItem) -> Unit,
    contentPadding: PaddingValues,
    viewType: LibraryViewType,
    onViewTypeChange: (LibraryViewType) -> Unit,
) {
    // A song is drawn by the same row a collection is, so it is given the three
    // things that row shows: what it is called, who it is by, and its cover.
    val songItems = remember(sorted) {
        sorted.map { song ->
            ShelfItem(
                title = song.title,
                subtitle = song.artist,
                thumbnailUrl = song.thumbnailUrl,
                videoId = song.videoId,
                browseId = null,
            )
        }
    }
    val songsLabel = stringResource(R.string.songs)
    val sections = remember(extraShelves, songItems, songsLabel) {
        extraShelves.map { shelf ->
            LocalFeedSection(title = shelf.title, kind = shelf.kind, items = shelf.items, isSongs = false)
        } + LocalFeedSection(title = songsLabel, kind = null, items = songItems, isSongs = true)
    }
    var index by remember(sections.map { it.title }) { mutableIntStateOf(0) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }

    val section = sections.getOrNull(index.coerceIn(0, sections.lastIndex))
    val trimmed = query.trim()
    val rows = when {
        section == null -> emptyList()
        trimmed.isEmpty() -> section.items
        else -> section.items.filter { item ->
            item.title.contains(trimmed, ignoreCase = true) ||
                item.subtitle.contains(trimmed, ignoreCase = true)
        }
    }
    val artists = section?.kind == ShelfKind.ARTISTS
    // The playing track, matched on the id the tap plays by, so a filtered or
    // re-sorted list still marks the song that is actually playing.
    val isCurrent: (ShelfItem) -> Boolean = { item ->
        val playing = currentSong
        playing != null && item.videoId != null && item.videoId == playing.videoId
    }
    val onRowClick: (ShelfItem) -> Unit = if (section?.isSongs == true) {
        { item ->
            val at = sorted.indexOfFirst { it.videoId == item.videoId }
            onSongClick(sorted, at.coerceAtLeast(0))
        }
    } else {
        onShelfItemClick
    }
    val onRowLongPress: (ShelfItem) -> Unit = if (section?.isSongs == true) {
        { item -> sorted.firstOrNull { it.videoId == item.videoId }?.let(onSongLongPress) }
    } else {
        onShelfItemLongPress
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The app's own library grid metrics, so covers here are the grid the
        // Show all page draws rather than a second one.
        val grid = libraryGrid(maxWidth - PAGE_GUTTER * 2)
        Box(Modifier.fillMaxSize()) {
            // The top inset is on the header below, not on the list: this page
            // draws its own band clearance in the classic branch too, and the
            // list keeps only the bottom clearance for the mini player and the
            // tab bar. The account page's feed carries the whole inset in its
            // list instead, so its header takes none - one of the two, never
            // both, or the header ends up a band's height too low.
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
            ) {
                item(key = "feed:header") {
                    LibraryFeedHeader(
                        modifier = Modifier.padding(top = contentPadding.calculateTopPadding()),
                        title = title,
                        subtitle = pluralStringResource(R.plurals.song_count_plural, sorted.size, sorted.size),
                        searching = searching,
                        query = query,
                        onQueryChange = { query = it },
                        onSearchOpen = { searching = true },
                        onSearchClear = {
                            query = ""
                            searching = false
                        },
                        // Nothing to narrow and nothing to switch while the
                        // device holds no music.
                        showControls = sorted.isNotEmpty() || extraShelves.any { it.items.isNotEmpty() },
                        viewType = viewType,
                        onToggleView = {
                            onViewTypeChange(
                                if (viewType == LibraryViewType.GRID) {
                                    LibraryViewType.LIST
                                } else {
                                    LibraryViewType.GRID
                                },
                            )
                        },
                        sortControl = { LocalSortControl(sort = sort, onSortChange = onSortChange) },
                    )
                }
                // One section needs no chip: there would be nothing to switch to.
                if (sections.size > 1) {
                    item(key = "feed:chips") {
                        LookChipRow(
                            options = sections.map { it.title },
                            selectedIndex = index.coerceIn(0, sections.lastIndex),
                            onSelect = { index = it },
                            modifier = Modifier.padding(
                                start = PAGE_GUTTER,
                                end = PAGE_GUTTER,
                                top = 8.dp,
                                bottom = 2.dp,
                            ),
                        )
                    }
                }
                if (rows.isEmpty()) {
                    // No music at all is the page's own empty state; a filter
                    // that found nothing says so with the words that were typed.
                    item(key = "feed:empty") {
                        MessageState(
                            if (sorted.isEmpty() && extraShelves.all { it.items.isEmpty() }) {
                                stringResource(R.string.home_local_empty)
                            } else {
                                org.jetbrains.compose.resources.stringResource(
                                    SharedRes.string.library_no_matches,
                                    trimmed,
                                )
                            },
                        )
                    }
                } else if (viewType == LibraryViewType.GRID) {
                    rows.chunked(grid.columns).forEachIndexed { rowIndex, chunk ->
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
                                        width = grid.cardWidth,
                                        circular = artists,
                                        isCurrent = isCurrent(item),
                                        isPlaying = isPlaying && isCurrent(item),
                                        onClick = { onRowClick(item) },
                                        onLongPress = { onRowLongPress(item) },
                                    )
                                }
                                repeat(grid.columns - chunk.size) {
                                    Spacer(Modifier.width(grid.cardWidth))
                                }
                            }
                        }
                    }
                } else {
                    itemsIndexed(
                        items = rows,
                        key = { at, item ->
                            "feed:${section?.title}:${item.browseId ?: item.videoId ?: item.title}:$at"
                        },
                    ) { _, item ->
                        LibraryFeedRow(
                            item = item,
                            circular = artists,
                            isCurrent = isCurrent(item),
                            isPlaying = isPlaying && isCurrent(item),
                            onClick = { onRowClick(item) },
                            onLongPress = { onRowLongPress(item) },
                        )
                    }
                }
            }
            // The letters still index the songs, and only while they are what
            // is on screen, in the order they index: the strip is built from the
            // sorted list, so a filter or a grid would send it to the wrong row.
            val (indexLetters, indexStarts) = remember(sorted) { sorted.alphabetIndex() }
            val alphabetical = sort == LocalMusicSort.TITLE_ASC || sort == LocalMusicSort.TITLE_DESC
            val stripShowing = alphabetical && indexLetters.size > 1 &&
                section?.isSongs == true && viewType == LibraryViewType.LIST && trimmed.isEmpty()
            AlphabetStrip(
                visible = stripShowing,
                modifier = Modifier
                    .align(
                        if (LocalLayoutDirection.current == LayoutDirection.Rtl) {
                            Alignment.BottomStart
                        } else {
                            Alignment.BottomEnd
                        },
                    )
                    .absolutePadding(
                        right = 8.dp,
                        bottom = contentPadding.calculateBottomPadding() + 16.dp,
                    ),
                letters = indexLetters,
                songStarts = indexStarts,
                // The header, and the chips when there is more than one section,
                // sit above the first song.
                songOffset = if (sections.size > 1) 2 else 1,
                listState = listState,
                songCount = sorted.size,
            )
        }
    }
}
