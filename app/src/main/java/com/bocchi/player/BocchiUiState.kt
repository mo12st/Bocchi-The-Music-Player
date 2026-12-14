package com.bocchi.player

import android.content.Context
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.State
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ClipboardManager
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import com.bocchi.player.auth.GoogleAccountSession
import com.bocchi.player.auth.WebSessionMode
import com.bocchi.player.data.AppUpdateChecker
import com.bocchi.player.data.AppUpdateChecker.UpdateInfo
import com.bocchi.player.data.OfflinePlaylist
import com.bocchi.player.data.OfflinePlaylists
import com.bocchi.player.data.listentogether.JamInviteLink
import com.bocchi.player.data.listentogether.ListenTogether
import com.bocchi.player.data.listentogether.ParsedJamInvite
import com.bocchi.player.data.listentogether.ServerConnectionState
import com.bocchi.player.data.lyrics.LyricLine
import com.bocchi.player.data.lyrics.LyricsSource
import com.bocchi.player.data.model.Account
import com.bocchi.player.data.model.DetailPage
import com.bocchi.player.data.model.HomeShelf
import com.bocchi.player.data.model.KeyedMix
import com.bocchi.player.data.model.LibraryPage
import com.bocchi.player.data.model.LibraryState
import com.bocchi.player.data.model.LikeStatus
import com.bocchi.player.data.model.MoodGenre
import com.bocchi.player.data.model.MoodGenreSection
import com.bocchi.player.data.model.SearchFilter
import com.bocchi.player.data.model.SearchHistoryEntity
import com.bocchi.player.data.model.SearchResult
import com.bocchi.player.data.model.ShelfItem
import com.bocchi.player.data.model.Song
import com.bocchi.player.data.model.TopPick
import com.bocchi.player.data.model.TopPickMood
import com.bocchi.player.data.model.UiState
import com.bocchi.player.data.model.UserPlaylist
import com.bocchi.player.data.settings.AudioQuality
import com.bocchi.player.data.settings.BitPerfectMode
import com.bocchi.player.data.settings.LibrarySort
import com.bocchi.player.data.settings.LibraryViewType
import com.bocchi.player.data.settings.LocalMusicSort
import com.bocchi.player.data.settings.MiniPlayerTap
import com.bocchi.player.data.settings.SongSort
import com.bocchi.player.data.sources.SourceConfig
import com.bocchi.player.data.sources.SourceRegistry
import com.bocchi.player.data.sources.SourceRegistry.DownloadExclusion
import com.bocchi.player.data.spotify.LocalPlaylist
import com.bocchi.player.download.SavedCollection
import com.bocchi.player.playback.LinkRequest
import com.bocchi.player.playback.PlayerState
import com.bocchi.player.playback.QueueScreenUndo
import com.bocchi.player.playback.QueueSource
import com.bocchi.player.playback.QueueUndoNotice
import com.bocchi.player.ui.LyricsProviderState
import com.bocchi.player.ui.MainViewModel
import com.bocchi.player.ui.SearchSource
import com.bocchi.player.ui.components.BottomTab
import com.bocchi.player.ui.components.BrowseTarget
import com.bocchi.player.ui.components.HeldItem
import com.bocchi.player.ui.components.QueueActionNotice
import com.bocchi.player.ui.components.backdrop.backdrops.LayerBackdrop
import com.bocchi.player.ui.components.backdrop.backdrops.SnapshotBackdrop
import com.bocchi.player.ui.components.floatingtabbar.FloatingTabBarScrollConnection
import com.bocchi.player.ui.navigation.AppNavigator
import com.bocchi.player.ui.navigation.AppRoute
import com.bocchi.player.ui.navigation.RouteEntry
import com.bocchi.player.ui.player.PlayerDock
import com.bocchi.player.ui.player.PlayerSheetMotion
import com.bocchi.player.ui.replay.ReplayStoryPage
import com.bocchi.player.ui.screens.DiscordDialog
import com.bocchi.player.ui.screens.DriveBackupAlerts
import com.bocchi.player.ui.screens.LocalFolderState
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope

/**
 * The screen state a page needs, handed over as one object instead of as
 * forty arguments.
 *
 * Every field is a `val`: this is a snapshot taken where it is constructed, in
 * [BocchiApp][com.bocchi.player.MainActivity], once per composition, from the
 * values that composition already holds. A page reads the snapshot; it does not
 * write back through it. Anything a page has to change still travels as a
 * callback, exactly as it did when it was an argument.
 *
 * Types here are read off the declarations in [MainActivity]'s state block, off
 * the property each read delegates to, or off the block that builds the value.
 * Fields whose type could not be read from source are not in this class yet,
 * deliberately: a wrong type is worse than an absent field.
 */
@OptIn(
    ExperimentalHazeMaterialsApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalLayoutApi::class,
    UnstableApi::class,
)
class BocchiUiState(
    val context: Context,
    val clipboard: ClipboardManager,
    val hazeState: HazeState,
    val glassActive: Boolean,
    val reduceDynamicBlur: Boolean,
    val progressiveBlur: Boolean,
    val glassSamplesBackdrop: Boolean,
    val navBarScroll: FloatingTabBarScrollConnection,
    val miniPlayerTap: MiniPlayerTap,
    val selectedTab: Int,
    val showNowPlaying: Boolean,
    val appForeground: Boolean,
    val artworkMotion: Boolean,
    val playerDock: PlayerDock,
    val playerSheetScope: CoroutineScope,
    val playerSheetMotion: PlayerSheetMotion,
    val coveredByPlayer: Boolean,
    val reducePlayerMotion: Boolean,
    val activeDock: PlayerDock,
    val dismissPlayer: () -> Unit,
    val openPlayerRequested: Boolean,
    val webSession: WebSessionMode?,
    val replayLandingPage: ReplayStoryPage,
    val replayStory: ReplayStoryPage?,
    val showReplayShare: Boolean,
    val replaySharePage: ReplayStoryPage?,
    val yearStoryOpen: Boolean,
    val showSpotifyCanvasAuth: Boolean,
    val editingSource: SourceConfig?,
    val choosingSourceQuality: SourceConfig?,
    val confirmJioSaavn: Boolean,
    val confirmBitPerfect: BitPerfectMode?,
    val confirmFixedVolume: Boolean,
    val driveAlerts: DriveBackupAlerts,
    val blockedAddonSong: com.bocchi.player.data.model.Song?,
    val addonLeftOutOfDownload: Pair<String, SourceRegistry.DownloadExclusion>,
    val editingPartyServer: Boolean,
    val editingSignatureApi: Boolean,
    val librarySortMenuOpen: Boolean,
    val showLyricsSources: Boolean,
    val showAppLanguage: Boolean,
    val showTranslationLanguage: Boolean,
    val showAccountSelector: Boolean,
    val showListenBrainzLogin: Boolean,
    val showLastfmLogin: Boolean,
    val showWebDavEditor: Boolean,
    val showSmbEditor: Boolean,
    val showDiscordLogin: Boolean,
    val showSpotifyLogin: Boolean,
    val discordDialog: DiscordDialog?,
    val songActions: Song?,
    val showLyricsOffset: Boolean,
    val menuFromPlayer: Boolean,
    val menuFromQueue: Boolean,
    val menuFromHistory: Boolean,
    val songMenuOrigin: HeldItem?,
    val songMenuAnchor: Rect?,
    val playerBackdrop: SnapshotBackdrop,
    val playerLiveCanvas: Boolean,
    val pageBackdrop: SnapshotBackdrop,
    val openSongMenu: (Song) -> Unit,
    val linksLoading: Boolean,
    val playlistTarget: Song?,
    val albumPlaylistTarget: BrowseTarget?,
    val queuePlaylistSongs: List<Song>?,
    val queuePlaylistCompletion: CompletableDeferred<Boolean>?,
    val creatingPlaylist: Boolean,
    val offlinePlaylistTarget: Song?,
    val creatingOfflinePlaylist: Boolean,
    val showSpotifyImportDialog: Boolean,
    val browseActions: BrowseTarget?,
    val browseMenuOrigin: HeldItem?,
    val browseMenuAnchor: Rect?,
    val browseRenameInSheet: Boolean,
    val reorderTarget: UserPlaylist?,
    val reorderEntries: UiState<List<Song>>,
    val reorderSaving: Boolean,
    val openBrowseMenu: (BrowseTarget) -> Unit,
    val autoplay: Boolean,
    val partyState: ListenTogether.State,
    val autoplayEnabled: Boolean,
    val partyServerStatus: ServerConnectionState,
    val listenBrainzToken: String,
    val searchFocusRequested: Boolean,
    val searchFieldFocus: FocusRequester,
    val playRequestGeneration: Int,
    val activeRadioSeed: Pair<String, String>?,
    val onboardingComplete: Boolean,
    val onboardingShown: MutableTransitionState<Boolean>,
    val onboardingVisible: Boolean,
    val navigator: AppNavigator,
    val detailStack: List<DetailPage>,
    val artistShelfRoute: AppRoute.ArtistShelf?,
    val topDetail: DetailPage?,
    val detail: DetailPage?,
    val homeState: UiState<List<HomeShelf>>,
    val hideRecents: Boolean,
    val hideHomeVideos: Boolean,
    val hideTopPicks: Boolean,
    val hideHomeMoods: Boolean,
    val homeLoadingMore: Boolean,
    val homeRecentlyPlayedLoading: Boolean,
    val topPicks: List<TopPick>?,
    val topPicksLoading: Boolean,
    val updateDialogShown: Boolean,
    val showUpdateDialog: Boolean,
    val updateAvailable: AppUpdateChecker.UpdateInfo?,
    val updateNotice: AppUpdateChecker.UpdateInfo?,
    val query: String,
    val results: UiState<List<SearchResult>>?,
    val exploreState: UiState<List<MoodGenreSection>>,
    val mixesState: UiState<List<KeyedMix>>,
    val selectedMoodGenre: MoodGenre?,
    val moodGenreShelves: UiState<List<HomeShelf>>,
    val libraryState: UiState<LibraryPage>,
    val filter: SearchFilter,
    val searchSource: SearchSource,
    val libraryResults: UiState<List<Song>>?,
    val spotifySearchHits: UiState<com.bocchi.player.data.spotify.SpotifySearchResults>?,
    val addonResults: UiState<List<Song>>?,
    val addonCeiling: AudioQuality,
    val signedIn: Boolean,
    val homeSource: String,
    val incomingJamInvite: ParsedJamInvite?,
    val activeJamInviteCode: String?,
    val activeJamInviteServer: String?,
    val account: Account?,
    val selectedChannelName: String?,
    val googleAccounts: List<GoogleAccountSession>,
    val activeAccountId: String?,
    val activeProfileId: String?,
    val historyState: UiState<List<Song>>,
    val lyrics: List<LyricLine>?,
    val lyricsSource: LyricsSource?,
    val lyricsChecked: Boolean,
    val lyricsProviderStates: Map<LyricsSource, LyricsProviderState>,
    val searchHistory: List<SearchHistoryEntity>,
    val searchSuggestions: List<String>,
    val searchLoadingMore: Boolean,
    val searchScrollReset: Int,
    val releaseLibrary: Map<String, LibraryState>,
    val isLocalDetail: Boolean,
    val isReleaseDetail: Boolean,
    val detailSongSorts: Map<String, SongSort>,
    val songSortMenuOpen: Boolean,
    val downloadedMusicSort: LocalMusicSort,
    val localMusicSort: LocalMusicSort,
    val downloadedMusicViewType: LibraryViewType,
    val localMusicViewType: LibraryViewType,
    val folderSortOf: (String) -> LocalMusicSort,
    val folderViewTypeOf: (String) -> LibraryViewType,
    val folderMenuOpen: Boolean,
    val detailSearching: Boolean,
    val likeStatuses: Map<String, LikeStatus>,
    val offlineLiked: Set<String>,
    val offlinePlaylists: List<OfflinePlaylist>,
    val likeStatusOf: (Song) -> LikeStatus,
    val toggleLikeOf: (Song) -> Unit,
    val pinnedToOriginal: Set<String>,
    val playlists: List<UserPlaylist>,
    val playlistsLoading: Boolean,
    val savedDownloads: Map<String, String>,
    val localMusicFolderUri: String,
    val filterNonMusicAudio: Boolean,
    val webdavUrl: String,
    val smbHost: String,
    val librarySort: LibrarySort,
    val savedCollections: Map<String, SavedCollection>,
    val localPlaylistItems: Boolean,
    val downloadIdFor: (String?) -> String?,
    val controller: MediaController,
    val player: PlayerState,
    val queueUndo: QueueUndoNotice?,
    val awaitingPartyStart: Boolean,
    val playPauseBusy: Boolean,
    val queueNotice: QueueActionNotice?,
    val queueNoticeId: Int,
    val queueUndoNotice: QueueActionNotice?,
    val showQueueNotice: (String) -> Unit,
    val hostOnlyMessage: String,
    val showHostOnlyNotice: () -> Unit,
    val refusedByHost: () -> Boolean,
    val togglePlayPause: () -> Unit,
    val shuffleEnabled: Boolean,
    val versionContext: Context,
    val missingVersions: SnapshotStateList<String>,
    val convertedFromVideo: Song?,
    val convertedAudioId: String?,
    val switchingAudioVersion: Boolean,
    val keepVideoId: String?,
    val convertedFromAudio: Song?,
    val convertedVideoId: String?,
    val optimisticVersionSong: Song?,
    val syncedLyricsEnabled: Boolean,
    val lyricsSources: Set<LyricsSource>,
    val lyricsSourceOrder: List<LyricsSource>,
    val prioritizeSyllableSync: Boolean,
    val homeListState: LazyListState,
    val exploreListState: LazyListState,
    val moodGenreListState: LazyListState,
    val libraryListState: LazyListState,
    val historyListState: LazyListState,
    val libraryShowAllGridState: LazyGridState,
    val moodsGridState: LazyGridState,
    val searchListState: LazyListState,
    val mixesListState: LazyListState,
    val profileListState: LazyListState,
    val currentListState: LazyListState,
    val homePull: PullToRefreshState,
    val explorePull: PullToRefreshState,
    val libraryPull: PullToRefreshState,
    val mixesPull: PullToRefreshState,
    val refreshing: Set<MainViewModel.Feed>,
    val currentPull: PullToRefreshState,
    val scrolled: Boolean,
    val replayEntryId: Boolean,
    val replayListState: LazyListState,
    val replayScrolled: Boolean,
    val detailListStates: MutableMap<String, LazyListState>,
    val localFolderStates: MutableMap<String, LocalFolderState>,
    val pageStates: SaveableStateHolder,
    val pageKeysSeen: MutableSet<String>,
    val detailTitleDrop: Float,
    val detailScrolled: Boolean,
    val homeLabel: String,
    val playLabel: String,
    val libraryLabel: String,
    val radioLabel: String,
    val searchLabel: String,
    val discoverLabel: String,
    val profileLabel: String,
    val historyLabel: String,
    val replayLabel: String,
    val queueLabel: String,
    val sharedLinkLabel: String,
    val openedFileLabel: String,
    val scope: CoroutineScope,
    val play: (List<Song>, Int) -> Unit,
    val playRadio: (Song, QueueSource) -> Unit,
    val startRadio: (Song) -> Unit,
    val openTopPick: (TopPick, String) -> Unit,
    val playMood: (TopPickMood, String) -> Unit,
    val addToQueue: (Song) -> Unit,
    val playNext: (Song) -> Unit,
    val onSongSwipe: (Song) -> Unit,
    val queueSongs: (List<Song>, Boolean) -> Unit,
    val addSongsToQueue: (List<Song>) -> Unit,
    val playSongsNext: (List<Song>) -> Unit,
    val linkRequest: LinkRequest?,
    val onBrowseLongPress: (ShelfItem) -> Unit,
    val shelfSong: (ShelfItem) -> Song?,
    val livePlayerBackdrop: LayerBackdrop,
    val auditScreen: String?,
    val topEntry: RouteEntry?,
    val visibleEntry: RouteEntry?,
    val detailActiveShelf: HomeShelf?,
    val route: AppRoute?,
    val visibleHomeState: UiState<List<HomeShelf>>,
    val songSort: SongSort,
    val downloadedReleases: List<SavedCollection>,
    val localPlaylists: List<LocalPlaylist>,
    val controlsLocked: Boolean,
    val currentFeed: MainViewModel.Feed?,
    val detailListState: LazyListState,
    val livePageKeys: List<String>,
    val tabTitles: List<BottomTab>,
    val barOrder: List<Int>,
    val tabs: List<BottomTab>,
)
