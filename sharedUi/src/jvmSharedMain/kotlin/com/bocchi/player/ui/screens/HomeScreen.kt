package com.bocchi.player.ui.screens
import com.bocchi.player.ui.theme.ScreenRadii
import androidx.compose.ui.text.TextStyle
import com.bocchi.player.ui.theme.LocalArtShape
import com.bocchi.player.ui.theme.LocalCardRadius
import com.bocchi.player.ui.theme.LocalHeadingScale
import com.bocchi.player.ui.theme.LocalHeadingTracking
import com.bocchi.player.ui.theme.LocalHeadingWeight
import com.bocchi.player.ui.theme.LocalSectionLabelCaps
import com.bocchi.player.ui.theme.LocalStoriesRow

import com.bocchi.player.ui.components.trackArtSize
import com.bocchi.player.ui.components.contextClick
import com.bocchi.player.ui.AppUi
import com.bocchi.player.sharedui.resources.*
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.DrawableResource
import androidx.compose.foundation.Image
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import com.bocchi.player.ui.components.longPressMenuClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import com.bocchi.player.ui.components.ShelfRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Storage
import com.bocchi.player.ui.icons.BocchiIcons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.transformations
import com.bocchi.player.ui.graphics.artworkBarTrim
import com.bocchi.player.data.model.CARD_ART_PX
import com.bocchi.player.data.model.HOME_SOURCE_LOCAL
import com.bocchi.player.data.model.HOME_SOURCE_MIXED
import com.bocchi.player.data.model.HOME_SOURCE_SPOTIFY
import com.bocchi.player.data.model.HOME_SOURCE_YOUTUBE
import com.bocchi.player.data.model.HomeShelf
import com.bocchi.player.data.model.ROW_ART_PX
import com.bocchi.player.data.model.ShelfItem
import com.bocchi.player.data.model.ShelfLayout
import com.bocchi.player.data.model.Song
import com.bocchi.player.data.model.TopPick
import com.bocchi.player.data.model.TopPickMood
import com.bocchi.player.data.model.UiState
import java.util.Locale
import com.bocchi.player.data.model.artworkAt
import com.bocchi.player.ui.components.MessageState
import com.bocchi.player.ui.components.PAGE_GUTTER
import com.bocchi.player.ui.components.RowMoreButton
import com.bocchi.player.ui.components.PullToRefresh
import com.bocchi.player.ui.components.HOME_CARD_WIDTH
import com.bocchi.player.ui.components.SHELF_CARD_WIDTH
import com.bocchi.player.ui.components.VideoThumbnails
import com.bocchi.player.ui.components.SearchPlayingBars
import com.bocchi.player.ui.components.SignInBanner
import com.bocchi.player.ui.components.feedMoreSkeleton
import com.bocchi.player.ui.components.feedSkeleton
import com.bocchi.player.ui.components.recentlyPlayedSkeleton
import com.bocchi.player.ui.components.thumbnailBorder
import com.bocchi.player.ui.components.trackColumnWidth
import com.bocchi.player.ui.player.MeshGradientBackground
import com.bocchi.player.ui.player.MeshPalette

private const val RECENTS_TITLE = "Recents"
private const val RECENT_TRACKS_PER_COLUMN = 4

private fun List<ShelfItem>.playingItemMatcher(song: Song?): (ShelfItem) -> Boolean {
    song ?: return { false }
    // The card that was played, when the shelf holds it, and only that one —
    // see [com.bocchi.player.data.model.playingRowMatcher], which rows use.
    if (any { it.videoId == song.videoId }) return { it.videoId == song.videoId }
    val byName = firstOrNull { it.videoId != null && it.title == song.title && it.subtitle == song.artist }
        ?: return { false }
    return { it == byName }
}

@OptIn(ExperimentalMaterial3Api::class)
/**
 * One item from the feed, drawn as the post his mockup opens Home with.
 *
 * It carries only what the app actually has: a title, its byline, its artwork
 * and its own running time where the item resolves to a track. There is no
 * play count and no like, comment or save, because none of those exist in this
 * app, and a control that does nothing is worse than a row with one in it.
 */
data class HomePost(
    val title: String,
    val subtitle: String,
    val artworkUrl: String?,
    /** The track's own running time, or null when the item is not a track. */
    val duration: String?,
    val onPlay: () -> Unit,
    val onMore: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: UiState<List<HomeShelf>>,
    listState: LazyListState,
    /** The tapped item and the recommendation shelf it came from. */
    onItemClick: (ShelfItem, String) -> Unit,
    onRetry: () -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    pullState: PullToRefreshState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues,
    /** The page's heading, or null for none — the desktop's pages carry no heading. */
    title: String?,
    signedIn: Boolean = true,
    onSignIn: (() -> Unit)? = null,
    /** Home's catalogue switch, one of [HOME_SOURCE_LOCAL], [HOME_SOURCE_SPOTIFY], [HOME_SOURCE_YOUTUBE]. */
    homeSource: String = HOME_SOURCE_LOCAL,
    onHomeSourceChange: (String) -> Unit = {},
    /**
     * Holding a card rather than tapping it. Every card on the feed answers,
     * whichever kind it is: the caller reads the item the same way it does for
     * a tap, so a track card opens the track menu and a card that points at a
     * collection opens the album / playlist one.
     */
    onItemLongPress: ((ShelfItem) -> Unit)? = null,
    // Explore doesn't page — only Home has a continuation worth following.
    onLoadMore: (() -> Unit)? = null,
    loadingMore: Boolean = false,
    recentlyPlayedLoading: Boolean = false,
    currentSong: Song? = null,
    isPlaying: Boolean = false,
    /**
     * The "Top Picks for You" row above Recents. Null while it has not been
     * built yet, empty when there is nothing to pick from. The row is only
     * drawn by a caller that can act on it, i.e. passes [onTopPickClick].
     */
    topPicks: List<TopPick>? = null,
    topPicksLoading: Boolean = false,
    /** The signed-in account's name, for the personal station's "Name's Station". */
    listenerName: String? = null,
    onTopPickClick: ((TopPick, String) -> Unit)? = null,
    onTopPickLongPress: ((TopPick) -> Unit)? = null,
    /** A Find Your Mood tile, and its name. The shelf is only drawn when this is set. */
    onMoodClick: ((TopPickMood, String) -> Unit)? = null,
    /** Find Your Mood's Show all: every mood and activity. */
    onMoodsShowAll: () -> Unit = {},
    /** Whether the Top Picks and mood artwork may animate — see [LocalArtworkMotion]. */
    artworkMotion: Boolean = true,
    /** The Replay year story's button beside the wordmark, or null for none. See [ReplayYearButton]. */
    replayYear: ReplayYearBadge? = null,
    /**
     * The track to pick up again: Home's banner, above everything else. Null
     * until something has been played, and null again when the last thing
     * played is not in the library on screen.
     */
    continueItem: ShelfItem? = null,
    onContinueClick: ((ShelfItem) -> Unit)? = null,
    /**
     * Home's stories row: circular artwork drawn above the shelves, the way a
     * social feed opens. Empty draws nothing, and a look that does not ask for
     * the row never sees it - see [LocalStoriesRow].
     */
    stories: List<ShelfItem> = emptyList(),
    /** A tapped circle. Null means the row is not drawn at all. */
    onStoryClick: ((ShelfItem) -> Unit)? = null,
    /**
     * The feed's first post, under the stories and above the shelves. Null
     * draws none, which is what a Home with nothing in it gets.
     */
    post: HomePost? = null,
    /**
     * The look's own token gradient, handed down because this module sees the
     * colour scheme and not the look behind it. Empty falls back to the card
     * colour, so a look that names no gradient still draws the block.
     */
    lookGradient: List<Color> = emptyList(),
) {
    // Read here, in the composable, and passed down as a plain Boolean: the
    // LazyColumn's content lambda is a LazyListScope, not a composable scope, and
    // a composition local read inside it does not compile.
    val storiesRow = LocalStoriesRow.current
    // Top Picks' pictures and motion wait for the feed — see LocalArtworkImages.
    val feedReady = state !is UiState.Loading
    CompositionLocalProvider(
        LocalArtworkMotion provides (artworkMotion && feedReady),
        LocalArtworkImages provides feedReady,
    ) {
    // The loops also hold still while the feed is being scrolled — see
    // LocalArtworkScrolling for why that is asked rather than provided.
    PausedWhileScrolling(listState) {

    PullToRefresh(
        refreshing = refreshing,
        onRefresh = onRefresh,
        state = pullState,
        modifier = modifier,
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            // The feed look starts its heading under the bar like every other
            // page's, because the bar carries the name. Every other look keeps
            // the heading lifted into the band the way the app has always drawn
            // it, so an update does not move Home's first row for a listener who
            // never asked for the new look.
            contentPadding = if (title != null && !storiesRow) {
                PaddingValues(
                    top = (contentPadding.calculateTopPadding() - HOME_TITLE_LIFT).coerceAtLeast(0.dp),
                    bottom = contentPadding.calculateBottomPadding(),
                )
            } else {
                contentPadding
            },
        ) {
            // His feed leads with the circles and the post, and every other look
            // keeps the app's own order: the heading carries the Replay pill and
            // a track already in progress comes before anything else. One
            // condition decides the whole order, so no page is ever half of each.
            if (title != null) {
                if (storiesRow) {
                    item(key = "source-line") {
                        HomeSourceLine(
                            homeSource = homeSource,
                            onHomeSourceChange = onHomeSourceChange,
                            modifier = Modifier.padding(horizontal = PAGE_GUTTER, vertical = 4.dp),
                        )
                    }
                } else {
                    item(key = "title") { HomeTitle(title, homeSource, onHomeSourceChange, replayYear) }
                }
            }
            // The banner is for the services. Local needs no account, so asking
            // for one above the listener's own files would be noise. It stays
            // above the circles either way: it is the state the page is in, not
            // something to scroll to.
            if (!signedIn && onSignIn != null && homeSource != HOME_SOURCE_LOCAL) {
                item(key = "sign-in") {
                    // Read in this item, so a scroll starting or ending
                    // recomposes the banner alone.
                    SignInBanner(
                        onSignIn = onSignIn,
                        modifier = Modifier.padding(bottom = 8.dp),
                        motion = LocalArtworkMotion.current && !listState.isScrollInProgress,
                    )
                }
            }
            if (!storiesRow && continueItem != null && onContinueClick != null) {
                item(key = "continue-listening") {
                    ContinueListeningBanner(item = continueItem, onClick = onContinueClick)
                }
            }
            if (stories.isNotEmpty() && onStoryClick != null && storiesRow) {
                item(key = "stories") {
                    StoriesRow(stories = stories, onStoryClick = onStoryClick, ring = lookGradient)
                }
            }
            // His order: the bar, the circles, then the post. The post sits
            // outside the stories' condition, so a Home with no stories still
            // opens on the block his mockup opens on.
            if (post != null) {
                item(key = "feed-post") { HomeFeedPost(post = post, gradient = lookGradient) }
            }
            if (storiesRow) {
                // Directly under the post, with the actions they had above it:
                // the track to pick up again, then the seasonal pill.
                if (continueItem != null && onContinueClick != null) {
                    item(key = "continue-listening") {
                        ContinueListeningBanner(item = continueItem, onClick = onContinueClick)
                    }
                }
                if (replayYear != null) {
                    item(key = "replay") {
                        ReplayPill(
                            replayYear = replayYear,
                            modifier = Modifier
                                .padding(horizontal = PAGE_GUTTER)
                                .padding(top = 8.dp),
                        )
                    }
                }
            }
            if (onTopPickClick != null) {
                when {
                    !topPicks.isNullOrEmpty() -> item(key = "top-picks") {
                        TopPicksShelf(
                            picks = topPicks,
                            listenerName = listenerName,
                            onClick = onTopPickClick,
                            onLongPress = onTopPickLongPress,
                        )
                    }
                    topPicks == null && topPicksLoading -> topPicksSkeleton()
                }
            }
            when (state) {
                is UiState.Loading -> {
                    if (recentlyPlayedLoading) {
                        recentlyPlayedSkeleton()
                    }
                    feedSkeleton()
                }
                is UiState.Error -> item {
                    MessageState(state.message, actionLabel = stringResource(Res.string.retry), onAction = onRetry)
                }
                is UiState.Success -> {
                    if (recentlyPlayedLoading) {
                        recentlyPlayedSkeleton()
                    }
                    itemsIndexedShelves(
                        shelves = state.data,
                        onMoodClick = onMoodClick,
                        onMoodsShowAll = onMoodsShowAll,
                        onItemClick = onItemClick,
                        onItemLongPress = onItemLongPress,
                        currentSong = currentSong,
                        isPlaying = isPlaying,
                    )
                    if (loadingMore) feedMoreSkeleton()
                }
            }
            // The year story belongs at the end of the feed, as a card that
            // says what it is, not as a looping pill beside the account icon
            // where it read as a leftover dev control.
        }
    }

    }
    }

    if (onLoadMore != null && state is UiState.Success) {
        val loadMore by rememberUpdatedState(onLoadMore)
        // Re-checked on every layout change, rather than on the rising edge of
        // "the tail is in view". A page that appends only a shelf or two leaves
        // the list still near its end, so an edge-triggered effect would never
        // fire a second time: the feed dead-ended at the bottom with no
        // skeleton and no request in flight to explain it. Restarting on
        // [loadingMore] re-checks the moment a page settles, so the next one is
        // asked for while the tail is still on screen to show it loading.
        LaunchedEffect(listState, loadingMore) {
            snapshotFlow {
                val layout = listState.layoutInfo
                (layout.visibleItemsInfo.lastOrNull()?.index ?: -1) to layout.totalItemsCount
            }.collect { (lastVisible, total) ->
                if (!loadingMore && total > 0 && lastVisible >= total - 3) loadMore()
            }
        }
    }
}

/** Recents mirrors the artist page's top-tracks pager; other shelves use square cards. */
private fun androidx.compose.foundation.lazy.LazyListScope.itemsIndexedShelves(
    shelves: List<HomeShelf>,
    onItemClick: (ShelfItem, String) -> Unit,
    onItemLongPress: ((ShelfItem) -> Unit)?,
    currentSong: Song?,
    isPlaying: Boolean,
    onMoodClick: ((TopPickMood, String) -> Unit)? = null,
    onMoodsShowAll: () -> Unit = {},
) {
    // A shelf with one item is not a shelf: it reads as a mistake and eats a
    // whole band of the feed to show a single cover. Two is the minimum, and a
    // two-item shelf is drawn as a fixed two-up row rather than a row with a
    // gap where the rest of the cards would be.
    shelves.filter { it.items.size >= 2 }.forEachIndexed { index, shelf ->
        // Find Your Mood follows the lead shelf, as on Apple Music's Home.
        if (index == 1 && onMoodClick != null) {
            item(key = "find-your-mood") { FindYourMoodShelf(onMoodClick, onMoodsShowAll) }
        }
        item(key = shelf.title + index) {
            val openItem: (ShelfItem) -> Unit = { item -> onItemClick(item, shelf.title) }
            // Listen again and Quick picks are lists on the web player, as
            // Recents is here: one pager for all three.
            if (shelf.layout == ShelfLayout.GRID) {
                ShortcutGrid(shelf = shelf, onItemClick = openItem, onItemLongPress = onItemLongPress)
            } else if (shelf.layout == ShelfLayout.CIRCLES) {
                CircleShelf(shelf = shelf, onItemClick = openItem, onItemLongPress = onItemLongPress)
            } else if (shelf.layout == ShelfLayout.LIST ||
                (index == 0 && shelf.title.equals(RECENTS_TITLE, ignoreCase = true))
            ) {
                RecentShelf(
                    shelf = shelf,
                    onItemClick = openItem,
                    onItemLongPress = onItemLongPress,
                    currentSong = currentSong,
                    isPlaying = isPlaying,
                )
            } else {
                Shelf(
                    shelf = shelf,
                    onItemClick = openItem,
                    onItemLongPress = onItemLongPress,
                    currentSong = currentSong,
                    isPlaying = isPlaying,
                )
            }
        }
    }
}

/** The same four-rows-per-page treatment used by an artist's Top songs. */
@Composable
private fun RecentShelf(
    shelf: HomeShelf,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: ((ShelfItem) -> Unit)?,
    currentSong: Song?,
    isPlaying: Boolean,
) {
    Column(Modifier.padding(bottom = 24.dp)) {
        SectionHeader(title = shelf.title, subtitle = shelf.subtitle)
        val isCurrentItem = shelf.items.playingItemMatcher(currentSong)
        BoxWithConstraints {
            // One column fills the page. The grid width left a sliver of the
            // next column's artwork at the edge, which reads as a layout
            // overflow rather than as a page waiting to be swiped to.
            val columnWidth = maxWidth - PAGE_GUTTER * 2
            ShelfRow(
                contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
                horizontalArrangement = Arrangement.spacedBy(PAGE_GUTTER),
            ) {
                items(shelf.items.chunked(RECENT_TRACKS_PER_COLUMN)) { column ->
                    Column(Modifier.width(columnWidth)) {
                        column.forEach { item ->
                            RecentTrackRow(
                                item = item,
                                onClick = { onItemClick(item) },
                                onLongPress = onItemLongPress?.let { { it(item) } },
                                isCurrent = isCurrentItem(item),
                                isPlaying = isCurrentItem(item) && isPlaying,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentTrackRow(
    item: ShelfItem,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)?,
    isCurrent: Boolean,
    isPlaying: Boolean,
) {
    CompactTrackRow(
        title = item.title,
        subtitle = item.subtitle,
        thumbnailUrl = item.thumbnailUrl,
        onClick = onClick,
        onLongPress = onLongPress,
        isCurrent = isCurrent,
        isPlaying = isPlaying,
        isVideo = item.isVideo,
    )
}

/**
 * One row of Recents' four-to-a-column pager. Public so the desktop artist page
 * can list its top songs the same way.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CompactTrackRow(
    title: String,
    subtitle: String,
    thumbnailUrl: String?,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)?,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    /** A music video: its thumbnail at 16:9 rather than squared off. */
    isVideo: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .contextClick(onLongPress)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.trackArtSize(48.dp, isVideo)) {
            AsyncImage(
                model = thumbnailUrl.artworkAt(ROW_ART_PX),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(ScreenRadii.Artwork))
                    .thumbnailBorder(RoundedCornerShape(ScreenRadii.Artwork))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
            if (isCurrent && isPlaying) SearchPlayingBars(Modifier.align(Alignment.Center))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onLongPress != null) {
            RowMoreButton(onClick = onLongPress)
        }
    }
}

/**
 * Home's heading: the Replay pill, and the subtitle line with the source
 * picker. The name itself is in the bar now, in the row every tab shares, so
 * drawing it here as well would put two of them in the same band.
 *
 * The pill's size comes from the display scale rather than a fixed dp, so it
 * keeps its proportion under the system font scale.
 *
 * [title] is no longer drawn: it stays because the caller uses it as the switch
 * for whether the page has a heading at all.
 */
@Composable
private fun HomeTitle(
    title: String,
    homeSource: String = HOME_SOURCE_LOCAL,
    onHomeSourceChange: (String) -> Unit = {},
    replayYear: ReplayYearBadge? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.padding(horizontal = PAGE_GUTTER, vertical = 4.dp)) {
        // The Replay pill keeps the line the wordmark used to hold, and the
        // source name sits below it. A look whose feed leads with the circles
        // draws the two apart instead, so that its own content comes first -
        // see the order the feed is built in.
        if (replayYear != null) ReplayPill(replayYear)
        HomeSourceLine(homeSource = homeSource, onHomeSourceChange = onHomeSourceChange)
    }
}

/**
 * The seasonal Replay pill on its own, so a feed can put it under its post the
 * way his page puts its own content first, while every other look keeps it in
 * the heading where it has always been.
 */
@Composable
private fun ReplayPill(replayYear: ReplayYearBadge, modifier: Modifier = Modifier) {
    val style = MaterialTheme.typography.displayLarge
    val density = LocalDensity.current
    val logoHeight = with(density) { (style.fontSize * LOGO_TO_FONT).toDp() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            // The account circle floats at the bar's trailing end, over this
            // same band. Reserve its width so the year pill never runs
            // underneath it, in either direction, since it is the layout's end,
            // not the reader's.
            .padding(end = AVATAR_ROOM),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ReplayYearButton(replayYear, height = logoHeight * 1.1f)
    }
}

/**
 * Which catalogue Home is reading, and the way to change it: the name is the
 * picker, and one tap opens the four sources. Its own composable because the
 * feed puts it above the circles while the pill below them.
 */
@Composable
private fun HomeSourceLine(
    homeSource: String,
    onHomeSourceChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var pickSource by remember { mutableStateOf(false) }
    val sourceLabel = when (homeSource) {
        HOME_SOURCE_SPOTIFY -> stringResource(Res.string.home_source_spotify)
        HOME_SOURCE_YOUTUBE -> stringResource(Res.string.home_source_youtube)
        HOME_SOURCE_MIXED -> stringResource(Res.string.home_source_mixed)
        else -> stringResource(Res.string.home_source_local)
    }
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(LocalCardRadius.current))
                .clickable { pickSource = true }
                .padding(top = 4.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The switch and nothing else: his page has no line between the bar
            // and the circles, and a greeting above them pushed the post down by
            // a whole row. The source name still says which catalogue is in
            // force and is still the way to change it.
            Text(
                text = sourceLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false,
            )
            Icon(
                imageVector = Icons.Rounded.ArrowDropDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        }
        DropdownMenu(expanded = pickSource, onDismissRequest = { pickSource = false }) {
            SourceMenuItem(stringResource(Res.string.home_source_local), homeSource == HOME_SOURCE_LOCAL) {
                pickSource = false
                onHomeSourceChange(HOME_SOURCE_LOCAL)
            }
            SourceMenuItem(stringResource(Res.string.home_source_spotify), homeSource == HOME_SOURCE_SPOTIFY) {
                pickSource = false
                onHomeSourceChange(HOME_SOURCE_SPOTIFY)
            }
            SourceMenuItem(stringResource(Res.string.home_source_youtube), homeSource == HOME_SOURCE_YOUTUBE) {
                pickSource = false
                onHomeSourceChange(HOME_SOURCE_YOUTUBE)
            }
            SourceMenuItem(stringResource(Res.string.home_source_mixed), homeSource == HOME_SOURCE_MIXED) {
                pickSource = false
                onHomeSourceChange(HOME_SOURCE_MIXED)
            }
        }
    }
}

/**
 * One line of heading text that shrinks until it fits its width, instead of
 * wrapping mid-word when a neighbour or a large system font leaves it too little.
 */
@Composable
private fun OneLineTitle(
    text: String,
    style: androidx.compose.ui.text.TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    var scale by remember(text, style.fontSize) { mutableStateOf(1f) }
    Text(
        text = text,
        style = style.copy(fontSize = style.fontSize * scale),
        color = color,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        onTextLayout = { result -> if (result.didOverflowWidth && scale > 0.5f) scale *= 0.92f },
        modifier = modifier,
    )
}

/**
 * Home's "continue listening" banner: the last thing played, at full width.
 *
 * Artwork on the left at the size of a list row's, the words beside it, and a
 * play disc on the right, so the whole card is the tap target and the eye has
 * one obvious thing to press.
 */
@Composable
private fun ContinueListeningBanner(item: ShelfItem, onClick: (ShelfItem) -> Unit) {
    val context = LocalPlatformContext.current
    // Video thumbnails carry their own letterbox bars inside the frame; a crop
    // alone keeps them, so the bars are trimmed before the square crop is drawn.
    val trim = remember { artworkBarTrim() }
    Column(Modifier.fillMaxWidth().padding(horizontal = PAGE_GUTTER).padding(bottom = 12.dp)) {
        // His crop sets the section label in spaced caps. Caps and tracking are
        // Latin habits: Arabic keeps its own case and its joined letters, so the
        // label is left exactly as written there.
        val continueLabel = stringResource(Res.string.home_continue_title)
        val continueArabic = remember(continueLabel) { continueLabel.any { it in '\u0600'..'\u06FF' } }
        val labelCaps = LocalSectionLabelCaps.current
        Text(
            text = if (continueArabic || !labelCaps) continueLabel else continueLabel.uppercase(),
            style = MaterialTheme.typography.titleSmall.copy(
                letterSpacing = if (continueArabic || !labelCaps) 0.sp else 1.8.sp,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(ScreenRadii.Tile))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable { onClick(item) }
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Square, and cropped to fill it: the same corner radius the card
            // uses, one step smaller, so the two read as one shape.
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(item.thumbnailUrl.artworkAt(CARD_ART_PX))
                    .apply { trim?.let { transformations(it) } }
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(56.dp)
                    .clip(LocalArtShape.current)
                    .thumbnailBorder(LocalArtShape.current)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = item.subtitle.orEmpty()
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            // Centred against the cover, not stretched by the text block, so
            // the disc keeps its circle at any font size.
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(Res.string.play),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

/**
 * Home's source picker: the phone's own files, Spotify, or YouTube Music.
 *
 * A dropdown at the very top of the page rather than a row of pills, because
 * the choice changes what the whole app is: it belongs above the wordmark, and
 * it should read as one value you change, not three buttons competing with the
 * feed below them.
 */
@Composable
private fun HomeSourceSwitch(
    current: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    val label = when (current) {
        HOME_SOURCE_SPOTIFY -> stringResource(Res.string.home_source_spotify)
        HOME_SOURCE_YOUTUBE -> stringResource(Res.string.home_source_youtube)
        HOME_SOURCE_MIXED -> stringResource(Res.string.home_source_mixed)
        else -> stringResource(Res.string.home_source_local)
    }
    Box(modifier) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f))
                .clickable { open = true }
                .padding(start = 14.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Icon(
                imageVector = Icons.Rounded.ArrowDropDown,
                contentDescription = stringResource(Res.string.home_source_change),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SourceMenuItem(stringResource(Res.string.home_source_local), current == HOME_SOURCE_LOCAL) {
                open = false
                onSelect(HOME_SOURCE_LOCAL)
            }
            SourceMenuItem(stringResource(Res.string.home_source_spotify), current == HOME_SOURCE_SPOTIFY) {
                open = false
                onSelect(HOME_SOURCE_SPOTIFY)
            }
            SourceMenuItem(stringResource(Res.string.home_source_youtube), current == HOME_SOURCE_YOUTUBE) {
                open = false
                onSelect(HOME_SOURCE_YOUTUBE)
            }
        }
    }
}

@Composable
private fun SourceMenuItem(label: String, selected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        },
        onClick = onClick,
    )
}

/** Room kept clear at the header's trailing end for the top bar's account circle. */
private val AVATAR_ROOM = 52.dp

/** The wordmark's height against the heading's font size. */
private const val LOGO_TO_FONT = 0.9f

/** How far the heading lifts the app's own Home into the band, for every look but his. */
private val HOME_TITLE_LIFT = 52.dp

/**
 * The one heading style, wherever a heading is drawn.
 *
 * A heading is not a card title, so it does not borrow one of the type scale's
 * roles: it is set at 22sp, at the theme's heading weight and tracking, and it
 * scales with [LocalHeadingScale], which is how a theme makes its headings its
 * own without every call site knowing. Takes the text because the tracking has
 * to go for Arabic, where it breaks the joins between letters and a heading
 * that cannot be read is not a heading.
 */
@Composable
internal fun sectionHeaderTitleStyle(text: String): TextStyle {
    val headingScale = LocalHeadingScale.current
    val headingWeight = LocalHeadingWeight.current
    val tracking = LocalHeadingTracking.current
    return MaterialTheme.typography.headlineSmall.copy(
        fontSize = (22f * headingScale).sp,
        fontWeight = headingWeight,
        letterSpacing = if (usesArabicScript(text)) 0.sp else tracking.sp,
    )
}

/**
 * Shared by the home feed, Explore, Library and Search so headings line up
 * across tabs. Search's "Recent searches" uses [sectionHeaderTitleStyle] on its
 * own row instead, because its trailing control is Clear rather than Show all.
 *
 * [onShowAll] is set on Library, whose rows stop at five cards rather than
 * running the shelf's whole length (see [LibraryGridShelf]), and on Explore's
 * mixes section. Home never passes it.
 */
@Composable
fun SectionHeader(title: String, subtitle: String = "", onShowAll: (() -> Unit)? = null) {
    val displayTitle = localizeShelfTitle(title)
    val displaySubtitle = localizeShelfSubtitle(subtitle)
    Row(
        modifier = Modifier
            .padding(horizontal = PAGE_GUTTER, vertical = 10.dp)
            .fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = displayTitle,
                style = sectionHeaderTitleStyle(displayTitle),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (displaySubtitle.isNotBlank()) {
                Text(
                    text = displaySubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onShowAll != null) {
            Text(
                text = stringResource(Res.string.show_all),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clickable(onClick = onShowAll)
                    .padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
            )
        }
    }
}
@Composable
internal fun localizeShelfTitle(title: String): String {
    val trimmed = title.trim()
    return when {
        trimmed.equals("Recents", ignoreCase = true) ||
            trimmed.equals("Recently played", ignoreCase = true) ||
            trimmed.equals("Gần đây", ignoreCase = true) ||
            trimmed.equals("最近", ignoreCase = true) ->
            stringResource(Res.string.shelf_recents)
        trimmed.equals("Playlists", ignoreCase = true) ||
            trimmed.equals("Danh sách phát", ignoreCase = true) ||
            trimmed.equals("再生リスト", ignoreCase = true) ->
            stringResource(Res.string.playlists)
        trimmed.equals("Albums", ignoreCase = true) ||
            trimmed.equals("Album", ignoreCase = true) ||
            trimmed.equals("アルバム", ignoreCase = true) ->
            stringResource(Res.string.albums)
        trimmed.equals("Artists", ignoreCase = true) ||
            trimmed.equals("Nghệ sĩ", ignoreCase = true) ||
            trimmed.equals("アーティスト", ignoreCase = true) ->
            stringResource(Res.string.artists)
        trimmed.equals("Subscriptions", ignoreCase = true) ||
            trimmed.equals("Đã đăng ký", ignoreCase = true) ||
            trimmed.equals("登録チャンネル", ignoreCase = true) ->
            stringResource(Res.string.subscriptions)
        trimmed.equals("Trending community playlists", ignoreCase = true) ||
            trimmed.equals("Danh sách phát cộng đồng thịnh hành", ignoreCase = true) ||
            trimmed.equals("Danh sách phát thịnh hành trong cộng đồng người dùng", ignoreCase = true) ||
            trimmed.equals("急上昇のコミュニティ再生リスト", ignoreCase = true) ->
            stringResource(Res.string.shelf_trending_community_playlists)
        trimmed.equals("Featured playlists for you", ignoreCase = true) ||
            trimmed.equals("Danh sách phát đề xuất cho bạn", ignoreCase = true) ||
            trimmed.equals("Danh sách phát nổi bật dành cho bạn", ignoreCase = true) ||
            trimmed.equals("おすすめの再生リスト", ignoreCase = true) ->
            stringResource(Res.string.shelf_featured_playlists_for_you)
        trimmed.equals("Quick picks", ignoreCase = true) ||
            trimmed.equals("Lựa chọn nhanh", ignoreCase = true) ||
            trimmed.equals("Chọn nhanh đài phát", ignoreCase = true) ||
            trimmed.equals("クイック ミックス", ignoreCase = true) ->
            stringResource(Res.string.shelf_quick_picks)
        trimmed.equals("Listen again", ignoreCase = true) ||
            trimmed.equals("Nghe lại", ignoreCase = true) ||
            trimmed.equals("もう一度聴く", ignoreCase = true) ->
            stringResource(Res.string.shelf_listen_again)
        trimmed.equals("Mixed for you", ignoreCase = true) ||
            trimmed.equals("Dành riêng cho bạn", ignoreCase = true) ||
            trimmed.equals("ミックス", ignoreCase = true) ->
            stringResource(Res.string.shelf_mixed_for_you)
        trimmed.startsWith("Similar to", ignoreCase = true) -> {
            val rest = trimmed.substring(10).trim()
            stringResource(Res.string.shelf_similar_to, rest)
        }
        trimmed.startsWith("Tương tự như", ignoreCase = true) -> {
            val rest = trimmed.substring(12).trim()
            stringResource(Res.string.shelf_similar_to, rest)
        }
        trimmed.equals("Forgotten favorites", ignoreCase = true) ||
            trimmed.equals("Giai điệu quen thuộc", ignoreCase = true) ||
            trimmed.equals("よく聴いたお気に入りの曲", ignoreCase = true) ->
            stringResource(Res.string.shelf_forgotten_favorites)
        trimmed.equals("Recommended music videos", ignoreCase = true) ||
            trimmed.equals("Video âm nhạc đề xuất", ignoreCase = true) ||
            trimmed.equals("おすすめのミュージック ビデオ", ignoreCase = true) ->
            stringResource(Res.string.shelf_recommended_music_videos)
        trimmed.equals("From your library", ignoreCase = true) ||
            trimmed.equals("Từ thư viện của bạn", ignoreCase = true) ||
            trimmed.equals("ライブラリから", ignoreCase = true) ->
            stringResource(Res.string.shelf_from_your_library)
        trimmed.equals("Charts", ignoreCase = true) ||
            trimmed.equals("Bảng xếp hạng", ignoreCase = true) ||
            trimmed.equals("チャート", ignoreCase = true) ->
            stringResource(Res.string.shelf_charts)
        trimmed.equals("New releases", ignoreCase = true) ||
            trimmed.equals("Bản phát hành mới", ignoreCase = true) ||
            trimmed.equals("最新リリース", ignoreCase = true) ->
            stringResource(Res.string.shelf_new_releases)
        trimmed.equals("Top music videos", ignoreCase = true) ||
            trimmed.equals("Video âm nhạc hàng đầu", ignoreCase = true) ||
            trimmed.equals("人気のミュージック ビデオ", ignoreCase = true) ->
            stringResource(Res.string.shelf_top_music_videos)
        trimmed.equals("For you", ignoreCase = true) ||
            trimmed.equals("Dành cho bạn", ignoreCase = true) ||
            trimmed.equals("あなたへのおすすめ", ignoreCase = true) ->
            stringResource(Res.string.shelf_for_you)
        trimmed.equals("Hits today", ignoreCase = true) ||
            trimmed.equals("Today's Hits", ignoreCase = true) ||
            trimmed.equals("Bản hit hôm nay", ignoreCase = true) ||
            trimmed.equals("今日のヒット曲", ignoreCase = true) ->
            stringResource(Res.string.shelf_hits_today)
        trimmed.equals("Artists on the rise", ignoreCase = true) ||
            trimmed.equals("Nghệ sĩ đang lên", ignoreCase = true) ->
            stringResource(Res.string.shelf_artists_on_the_rise)
        trimmed.equals("Concerts", ignoreCase = true) ||
            trimmed.equals("Buổi hòa nhạc", ignoreCase = true) ||
            trimmed.equals("コンサート", ignoreCase = true) ->
            stringResource(Res.string.shelf_concerts)
        trimmed.startsWith("Shorts", ignoreCase = true) ||
            trimmed.equals("Shorts nổi bật", ignoreCase = true) ||
            trimmed.equals("ショート", ignoreCase = true) ->
            stringResource(Res.string.shelf_shorts)
        trimmed.equals("Trending", ignoreCase = true) ||
            trimmed.equals("Thịnh hành", ignoreCase = true) ||
            trimmed.equals("急上昇", ignoreCase = true) ->
            stringResource(Res.string.shelf_trending)
        trimmed.equals("Made for you", ignoreCase = true) ->
            stringResource(Res.string.shelf_made_for_you)
        trimmed.equals("Your top mixes", ignoreCase = true) ->
            stringResource(Res.string.shelf_your_top_mixes)
        trimmed.equals("Jump back in", ignoreCase = true) ->
            stringResource(Res.string.shelf_jump_back_in)
        trimmed.equals("Uniquely yours", ignoreCase = true) ->
            stringResource(Res.string.shelf_uniquely_yours)
        trimmed.equals("Best of artists", ignoreCase = true) ->
            stringResource(Res.string.shelf_best_of_artists)
        trimmed.equals("Popular new releases", ignoreCase = true) ->
            stringResource(Res.string.shelf_popular_new_releases)
        trimmed.equals("Your favourite artists", ignoreCase = true) ||
            trimmed.equals("Your favorite artists", ignoreCase = true) ->
            stringResource(Res.string.shelf_your_favorite_artists)
        trimmed.equals("Recent rotation", ignoreCase = true) ->
            stringResource(Res.string.shelf_recent_rotation)
        trimmed.equals("Your playlists", ignoreCase = true) ->
            stringResource(Res.string.shelf_your_playlists)
        trimmed.equals("Recommended for today", ignoreCase = true) ->
            stringResource(Res.string.shelf_recommended_for_today)
        else -> title
    }
}
@Composable
internal fun localizeShelfSubtitle(subtitle: String): String {
    val trimmed = subtitle.trim()
    return when {
        trimmed.equals("TOP TUNES RIGHT NOW", ignoreCase = true) ||
            trimmed.equals("Top tunes right now", ignoreCase = true) ||
            trimmed.equals("Giai điệu hàng đầu hiện nay", ignoreCase = true) ||
            trimmed.equals("注目の曲", ignoreCase = true) ->
            stringResource(Res.string.shelf_top_tunes_right_now)
        trimmed.equals("From the community", ignoreCase = true) ||
            trimmed.equals("Từ cộng đồng", ignoreCase = true) ||
            trimmed.equals("コミュニティより", ignoreCase = true) ->
            stringResource(Res.string.shelf_from_the_community)
        trimmed.equals("YouTube Charts", ignoreCase = true) ||
            trimmed.equals("Bảng xếp hạng YouTube", ignoreCase = true) ||
            trimmed.equals("YouTube チャート", ignoreCase = true) ->
            stringResource(Res.string.shelf_youtube_charts)
        else -> subtitle
    }
}

@Composable
internal fun localizeCardSubtitle(subtitle: String): String {
    if (subtitle.isBlank()) return subtitle
    val delimiter = " • "
    val parts = subtitle.split(delimiter)
    val songLabel = stringResource(Res.string.shelf_song_item)
    val singleLabel = stringResource(Res.string.shelf_single)
    val chartLabel = stringResource(Res.string.shelf_chart)
    val playlistLabel = stringResource(Res.string.playlist)
    val localizedParts = parts.map { part ->
        val trimmed = part.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        when {
            trimmed.equals("Song", ignoreCase = true) || trimmed.equals("Titre", ignoreCase = true) ||
                trimmed.equals("Bài hát", ignoreCase = true) || trimmed.equals("曲", ignoreCase = true) -> songLabel
            trimmed.equals("Single", ignoreCase = true) || trimmed.equals("Đĩa đơn", ignoreCase = true) ||
                trimmed.equals("シングル", ignoreCase = true) -> singleLabel
            trimmed.equals("Chart", ignoreCase = true) || trimmed.equals("Bảng xếp hạng", ignoreCase = true) ||
                trimmed.equals("チャート", ignoreCase = true) -> chartLabel
            trimmed.equals("Playlist", ignoreCase = true) || trimmed.equals("Danh sách phát", ignoreCase = true) ||
                trimmed.equals("再生リスト", ignoreCase = true) -> playlistLabel
            lower.endsWith(" views") || lower.endsWith(" view") || lower.endsWith(" lượt xem") ||
                lower.endsWith(" 回視聴") || lower.endsWith("回視聴") -> {
                val count = trimmed.substringBeforeLast(' ', "").trim()
                if (count.any { it.isDigit() }) stringResource(Res.string.card_views_format, count) else part
            }
            lower.endsWith(" plays") || lower.endsWith(" play") || lower.endsWith(" lượt phát") ||
                lower.endsWith(" 回再生") || lower.endsWith("回再生") -> {
                val count = trimmed.substringBeforeLast(' ', "").trim()
                if (count.any { it.isDigit() }) stringResource(Res.string.card_plays_format, count) else part
            }
            lower.endsWith(" songs") || lower.endsWith(" song") || lower.endsWith(" bài hát") ||
                lower.endsWith(" 曲") || lower.endsWith("曲") -> {
                val count = trimmed.substringBeforeLast(' ', "").trim()
                if (count.any { it.isDigit() }) stringResource(Res.string.card_songs_format, count) else part
            }
            else -> part
        }
    }
    return localizedParts.joinToString(delimiter)
}

/**
 * [leadingCard] rides at the head of the row, ahead of the content — the
 * Library tab's "New playlist" tile, which belongs among the playlists rather
 * than in a bar somewhere above them. [onItemLongPress] opens the album /
 * playlist menu, and is null only where a card points at something with no
 * track list behind it to act on.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Shelf(
    shelf: HomeShelf,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: ((ShelfItem) -> Unit)? = null,
    leadingCard: (@Composable () -> Unit)? = null,
    currentSong: Song? = null,
    isPlaying: Boolean = false,
) {
    Column(Modifier.padding(bottom = 24.dp)) {
        SectionHeader(shelf.title, shelf.subtitle)
        val isCurrentItem = shelf.items.playingItemMatcher(currentSong)
        BoxWithConstraints {
        // Two cards split the row between them, so a short shelf fills its band
        // instead of leaving a third of the width empty.
        val twoUp = shelf.items.size == 2 &&
            shelf.layout != ShelfLayout.LIST && shelf.layout != ShelfLayout.CIRCLES
        val cardWidth = if (twoUp) (maxWidth - PAGE_GUTTER * 2 - 12.dp) / 2 else HOME_CARD_WIDTH
        ShelfRow(
            contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            leadingCard?.let { card -> item(key = "leading") { card() } }
            items(shelf.items) { item ->
                if (shelf.layout == ShelfLayout.VIDEO) {
                    VideoShelfCard(
                        item = item,
                        onClick = { onItemClick(item) },
                        onLongPress = onItemLongPress?.let { { it(item) } },
                        isCurrent = isCurrentItem(item),
                        isPlaying = isCurrentItem(item) && isPlaying,
                    )
                } else {
                    ShelfCard(
                        item = item,
                        onClick = { onItemClick(item) },
                        onLongPress = onItemLongPress?.let { { it(item) } },
                        isCurrent = isCurrentItem(item),
                        isPlaying = isCurrentItem(item) && isPlaying,
                        // Home shows three cards across rather than two and a
                        // sliver; the library pages keep the wider card.
                        modifier = Modifier.width(cardWidth),
                    )
                }
            }
        }
        }
    }
}

/**
 * A music video, as the web player lays one out: the thumbnail at its own
 * 16:9 rather than cropped into a square, the title and credit under it. About
 * as tall as the square cards, so a video shelf sits in the feed's rhythm.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoShelfCard(
    item: ShelfItem,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null,
    modifier: Modifier = Modifier.width(VIDEO_CARD_WIDTH),
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    titleColor: Color = MaterialTheme.colorScheme.onBackground,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    placeholderColor: Color = MaterialTheme.colorScheme.surfaceVariant,
) {
    Column(
        modifier = modifier
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .contextClick(onLongPress),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(VIDEO_ASPECT)
                .clip(LocalArtShape.current)
                .thumbnailBorder(LocalArtShape.current)
                .background(placeholderColor),
        ) {
            AsyncImage(
                // Video stills are not resizable googleusercontent art; the
                // largest the row listed is already about card size.
                model = item.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (isCurrent && isPlaying) SearchPlayingBars(Modifier.align(Alignment.Center))
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleMedium,
            color = titleColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = localizeCardSubtitle(item.subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = subtitleColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A music video's frame, or a square one when the listener asked for that — see [VideoThumbnails]. */
val VIDEO_ASPECT: Float get() = if (VideoThumbnails.square) 1f else 16f / 9f

/** Wide enough that a 16:9 card stands about as tall as a square [SHELF_CARD_WIDTH] one. */
val VIDEO_CARD_WIDTH: Dp get() = if (VideoThumbnails.square) SHELF_CARD_WIDTH else 248.dp

/**
 * A card that isn't a thing yet — the dashed "New playlist" tile at the head
 * of the Library's playlist row, sized to sit in line with the covers beside
 * it rather than as a button bolted above them.
 */
@Composable
fun NewShelfCard(
    icon: ImageVector,
    label: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier.width(SHELF_CARD_WIDTH),
    /** A full-colour mark drawn in place of [icon], for a card that stands for a brand. */
    logo: DrawableResource? = null,
) {
    Column(
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(LocalCardRadius.current))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (logo != null) {
                // The mark is a disc with the bars cut out, so tinting it
                // leaves the bars clear: white on dark, black on light.
                Icon(
                    painter = painterResource(logo),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(44.dp),
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(34.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * A device-folder card: mesh gradient in the folder's colours with its glyph
 * on top. One composable for local music, WebDAV and SMB rather than three
 * copies of the same box.
 */
@Composable
private fun ServiceCard(colors: List<Color>, trackKey: String, icon: ImageVector) {
    val palette = remember { MeshPalette(colors) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(LocalCardRadius.current)),
        contentAlignment = Alignment.Center,
    ) {
        MeshGradientBackground(
            palette = palette,
            trackKey = trackKey,
            continuous = true,
            blurRadius = 24.dp,
        )
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(40.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ShelfCard(
    item: ShelfItem,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null,
    modifier: Modifier = Modifier.width(SHELF_CARD_WIDTH),
    /** Set on a Library playlist card that's in [AppSettings.pinnedPlaylists][com.bocchi.player.data.settings.AppSettings.pinnedPlaylists]. */
    isPinned: Boolean = false,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
) {
    Column(
        modifier = modifier
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .contextClick(onLongPress),
    ) {
        when (item.browseId) {
            "local:downloads" -> {
                val palette = remember { MeshPalette(listOf(Color(0xFF1E3C72), Color(0xFF2A5298))) }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(LocalCardRadius.current)),
                    contentAlignment = Alignment.Center,
                ) {
                    MeshGradientBackground(
                        palette = palette,
                        trackKey = "local:downloads",
                        continuous = true,
                        blurRadius = 24.dp,
                    )
                    Icon(
                        imageVector = BocchiIcons.Download,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(40.dp),
                    )
                }
            }
            "local:all" -> ServiceCard(
                colors = listOf(Color(0xFF134E5E), Color(0xFF71B280)),
                trackKey = "local:all",
                icon = Icons.Rounded.LibraryMusic,
            )
            "local:cache" -> ServiceCard(
                colors = listOf(Color(0xFF42275A), Color(0xFF734B6D)),
                trackKey = "local:cache",
                icon = Icons.Rounded.Cached,
            )
            "local:webdav" -> ServiceCard(
                colors = listOf(Color(0xFF3A1C71), Color(0xFFD76D77)),
                trackKey = "local:webdav",
                icon = Icons.Rounded.Folder,
            )
            "local:smb" -> ServiceCard(
                colors = listOf(Color(0xFF0F2027), Color(0xFF2C5364)),
                trackKey = "local:smb",
                icon = Icons.Rounded.Storage,
            )
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(LocalArtShape.current)
                        .thumbnailBorder(LocalArtShape.current)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    AsyncImage(
                        model = item.thumbnailUrl.artworkAt(CARD_ART_PX),
                        contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (isCurrent && isPlaying) SearchPlayingBars(Modifier.align(Alignment.Center))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isPinned) {
                Icon(
                    imageVector = BocchiIcons.Pin,
                    contentDescription = stringResource(Res.string.pinned),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(4.dp))
            }
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        val displaySubtitle = localizeCardSubtitle(item.subtitle)
        Text(
            text = displaySubtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The quick-access block at the head of a feed: tiles two to a row, a small cover beside the name. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShortcutGrid(
    shelf: HomeShelf,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: ((ShelfItem) -> Unit)?,
) {
    Column(Modifier.padding(horizontal = PAGE_GUTTER).padding(bottom = 24.dp)) {
        shelf.items.chunked(2).forEach { pair ->
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pair.forEach { item ->
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(56.dp)
                            .clip(RoundedCornerShape(ScreenRadii.Artwork))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .longPressMenuClickable(
                                onClick = { onItemClick(item) },
                                onLongClick = onItemLongPress?.let { { it(item) } },
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AsyncImage(
                            model = item.thumbnailUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(56.dp).background(MaterialTheme.colorScheme.surface),
                        )
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                        )
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** A row of round artist cards, the name centred under each. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CircleShelf(
    shelf: HomeShelf,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: ((ShelfItem) -> Unit)?,
) {
    Column(Modifier.padding(bottom = 24.dp)) {
        SectionHeader(shelf.title, shelf.subtitle)
        ShelfRow(
            contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(shelf.items) { item ->
                Column(
                    modifier = Modifier
                        .width(120.dp)
                        .longPressMenuClickable(
                            onClick = { onItemClick(item) },
                            onLongClick = onItemLongPress?.let { { it(item) } },
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AsyncImage(
                        model = item.thumbnailUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(120.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
        }
    }
}

/**
 * Whether [text] is written in Arabic letters.
 *
 * Section headings take the theme's letter spacing, and Arabic cannot: tracking
 * separates the letters of a word from each other, so a heading set with it is
 * a heading nobody can read. The check is on the text rather than on the app
 * language, because the letters are what matter, not the locale.
 */
private fun usesArabicScript(text: String): Boolean = text.any { it in '\u0600'..'\u06FF' }

/**
 * Home's stories row.
 *
 * The circles are the listener's own top artists, handed in by the phone from
 * the same summary the Replay and Profile pages read - so the row is a picture
 * of what this device has actually played, and it is absent until that read has
 * landed rather than filled with placeholders.
 */
@Composable
private fun StoriesRow(
    stories: List<ShelfItem>,
    onStoryClick: (ShelfItem) -> Unit,
    ring: List<Color>,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.padding(bottom = 8.dp),
    ) {
        items(stories) { story ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(STORIES_RING)
                    .clip(RoundedCornerShape(ScreenRadii.Card))
                    .clickable { onStoryClick(story) },
            ) {
                // His ring: the circle is the ring, with the page's own colour
                // punched out of it and the artwork inside that. A look with a
                // gradient rings in it; one without rings in its card colour.
                Box(
                    modifier = Modifier
                        .size(STORIES_RING)
                        .clip(CircleShape)
                        .background(
                            if (ring.size >= 2) {
                                Brush.linearGradient(ring)
                            } else {
                                Brush.linearGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.surfaceVariant,
                                        MaterialTheme.colorScheme.surfaceVariant,
                                    ),
                                )
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(STORIES_GAP)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.background),
                    )
                    Box(
                        modifier = Modifier
                            .size(STORIES_ART)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        AsyncImage(
                            model = story.thumbnailUrl.artworkAt(STORIES_ART_PX),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize(),
                        )
                    }
                }
                Spacer(Modifier.height(5.dp))
                Text(
                    text = story.title,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** How big one circle in Home's stories row is, and how wide its column is. */
private val STORIES_RING = 68.dp
private val STORIES_GAP = 62.dp
private val STORIES_ART = 56.dp
private const val STORIES_ART_PX = 160

/** His post, in the numbers his mockup draws it with. */
private val POST_BYLINE_ROW = 44.dp
private val POST_AVATAR = 32.dp
private const val POST_AVATAR_PX = 96
private val POST_ACTION = 44.dp
private val POST_ART = 340.dp
private val POST_BLEED = 6.dp
private val POST_DISC = 300.dp
private val POST_GLOW = 340.dp
private val POST_LABEL = 110.dp

/** His record sits 17dp in from the frame's end, not in the middle of it. */
private val POST_RECORD_END = 17.dp

private val POST_CHIP = 16.dp

/** A record is black. His own mockup draws this one at #111. */
private val RecordInk = Color(0xFF111111)

/**
 * The feed's post, in the shape his mockup gives it: a byline, the artwork as
 * the label of a record inside a full-width frame, the running time on the
 * frame, one action row, and the caption under it.
 *
 * The frame's backdrop is the look's own gradient and the glow around the
 * record is the same gradient's far stop, so the block is this block in all
 * eight of his themes and only the colours move. The record is black in every
 * one of them, because a record is black.
 */
@Composable
private fun HomeFeedPost(post: HomePost, gradient: List<Color>, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val accent = gradient.lastOrNull() ?: scheme.primary
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PAGE_GUTTER)
                // A floor, not a height. His row is 44dp, which is what two lines
                // of byline measure at the default text size - so at 1.3 the fixed
                // height cut the artist off the bottom of its own row instead of
                // letting the row grow with the words in it. A minimum keeps his
                // measurement where it still fits and stops the row clipping
                // where it does not.
                .heightIn(min = POST_BYLINE_ROW),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(POST_AVATAR)
                    .clip(CircleShape)
                    .background(scheme.surfaceVariant),
            ) {
                AsyncImage(
                    model = post.artworkUrl.artworkAt(POST_AVATAR_PX),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = post.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = post.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .size(POST_ACTION)
                    .clip(CircleShape)
                    .clickable(onClick = post.onMore),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(Res.string.more),
                    tint = scheme.onBackground,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = POST_BLEED)
                .height(POST_ART)
                // His frame is a hard-edged picture on a flat page, so it needs
                // no edge of its own. A look that paints its page with the same
                // two stops the frame uses loses the block entirely without one,
                // so it carries the look's own hairline.
                .border(1.dp, scheme.outline)
                .clickable(onClick = post.onPlay),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(Brush.linearGradient(gradient.ifEmpty { listOf(scheme.surfaceVariant, scheme.surfaceVariant) })),
            )
            // The halo, placed by the record's centre rather than by the
            // record's margin: it is 40dp wider than the record, so both share
            // one end line and the record keeps its own edge. Nothing here is
            // nudged by a raw offset, so it mirrors in Arabic with the rest.
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(POST_GLOW)
                    .background(Brush.radialGradient(listOf(accent.copy(alpha = 0.40f), Color.Transparent))),
            )
            // The record, anchored to the frame's end at 17dp. The end padding
            // is on the record itself, so 17dp is measured to the edge of the
            // 300dp disc and not to anything drawn around it.
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = POST_RECORD_END)
                    .size(POST_DISC)
                    .clip(CircleShape)
                    .background(RecordInk),
                contentAlignment = Alignment.Center,
            ) {
                // The grooves, three hairlines at a few percent of white.
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(10.dp)
                        .clip(CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.06f), CircleShape),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(34.dp)
                        .clip(CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(58.dp)
                        .clip(CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape),
                )
                // The label is the real artwork, where his mockup draws the
                // record's own bands: the one place the post shows what it is.
                Box(
                    modifier = Modifier
                        .size(POST_LABEL)
                        .clip(CircleShape)
                        .background(scheme.surfaceVariant),
                ) {
                    AsyncImage(
                        model = post.artworkUrl.artworkAt(CARD_ART_PX),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
            if (post.duration != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(POST_CHIP))
                        .background(scheme.surface.copy(alpha = 0.85f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = post.duration,
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurface,
                    )
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PAGE_GUTTER)
                .height(POST_BYLINE_ROW),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(POST_ACTION)
                    .clip(CircleShape)
                    .clickable(onClick = post.onPlay),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(Res.string.play),
                    tint = scheme.onBackground,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(post.subtitle) }
                append("  ")
                append(post.title)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onBackground,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PAGE_GUTTER)
                .padding(bottom = 16.dp),
        )
    }
}
