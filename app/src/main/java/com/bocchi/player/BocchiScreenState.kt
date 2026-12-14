@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.bocchi.player

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bocchi.player.auth.GoogleAccountSession
import com.bocchi.player.data.AppUpdateChecker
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
import com.bocchi.player.data.model.Song
import com.bocchi.player.data.model.TopPick
import com.bocchi.player.data.model.UiState
import com.bocchi.player.data.model.UserPlaylist
import com.bocchi.player.data.settings.AppSettings
import com.bocchi.player.data.settings.LibrarySort
import com.bocchi.player.data.settings.LibraryViewType
import com.bocchi.player.data.settings.LocalMusicSort
import com.bocchi.player.data.settings.MiniPlayerTap
import com.bocchi.player.data.settings.SongSort
import com.bocchi.player.data.spotify.LocalPlaylist
import com.bocchi.player.download.Downloads
import com.bocchi.player.download.SavedCollection
import com.bocchi.player.playback.LinkRequest
import com.bocchi.player.playback.MusicLink
import com.bocchi.player.playback.OriginalVersion
import com.bocchi.player.playback.PlayerDeepLink
import com.bocchi.player.playback.QueueScreenUndo
import com.bocchi.player.playback.QueueShuffle
import com.bocchi.player.playback.QueueUndoNotice
import com.bocchi.player.ui.LyricsProviderState
import com.bocchi.player.ui.MainViewModel
import com.bocchi.player.ui.SearchSource
import com.bocchi.player.ui.player.PlayerDock
import com.bocchi.player.ui.screens.DriveBackupAlerts
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.CoroutineScope

/**
 * The state the screen owns, held by one object instead of by forty remembers
 * inside the composition.
 *
 * Nothing here reads or writes anything outside itself: these are the flags and
 * the plain remembered objects whose whole life is the screen's. The instance is
 * remembered once in BocchiApp, so each of these is created once and kept
 * across recompositions, exactly as the remember calls were.
 */
class BocchiScreenState {
    val hazeState =  HazeState()
    var showNowPlaying by  mutableStateOf(false)
    val playerDock =  PlayerDock()
    var showSpotifyCanvasAuth by  mutableStateOf(false)
    var confirmJioSaavn by  mutableStateOf(false)
    var confirmFixedVolume by  mutableStateOf(false)
    val driveAlerts =  DriveBackupAlerts()
    var editingPartyServer by  mutableStateOf(false)
    var editingSignatureApi by  mutableStateOf(false)
    var librarySortMenuOpen by  mutableStateOf(false)
    var showLyricsSources by  mutableStateOf(false)
    var showAppLanguage by  mutableStateOf(false)
    var showTranslationLanguage by  mutableStateOf(false)
    var showAccountSelector by  mutableStateOf(false)
    var showListenBrainzLogin by  mutableStateOf(false)
    var showLastfmLogin by  mutableStateOf(false)
    var showWebDavEditor by  mutableStateOf(false)
    var showSmbEditor by  mutableStateOf(false)
    var showDiscordLogin by  mutableStateOf(false)
    var showSpotifyLogin by  mutableStateOf(false)
    var showLyricsOffset by  mutableStateOf(false)
    var menuFromPlayer by  mutableStateOf(false)
    var menuFromQueue by  mutableStateOf(false)
    var menuFromHistory by  mutableStateOf(false)
    var playerLiveCanvas by  mutableStateOf(false)
    var linksLoading by  mutableStateOf(false)
    var creatingPlaylist by  mutableStateOf(false)
    var creatingOfflinePlaylist by  mutableStateOf(false)
    var showSpotifyImportDialog by  mutableStateOf(false)
    var browseRenameInSheet by  mutableStateOf(false)
    var reorderSaving by  mutableStateOf(false)
    var searchFocusRequested by  mutableStateOf(false)
    val searchFieldFocus =  FocusRequester()
    var playRequestGeneration by  mutableIntStateOf(0)
    var showUpdateDialog by  mutableStateOf(false)
    var songSortMenuOpen by  mutableStateOf(false)
    var folderMenuOpen by  mutableStateOf(false)
    var queueNoticeId by  mutableIntStateOf(0)
    var switchingAudioVersion by  mutableStateOf(false)

    lateinit var reduceDynamicBlurState: State<Boolean>
    val reduceDynamicBlur: Boolean get() = reduceDynamicBlurState.value
    lateinit var progressiveBlurState: State<Boolean>
    val progressiveBlur: Boolean get() = progressiveBlurState.value
    lateinit var miniPlayerTapState: State<MiniPlayerTap>
    val miniPlayerTap: MiniPlayerTap get() = miniPlayerTapState.value
    lateinit var reducePlayerMotionState: State<Boolean>
    val reducePlayerMotion: Boolean get() = reducePlayerMotionState.value
    lateinit var openPlayerRequestedState: State<Boolean>
    val openPlayerRequested: Boolean get() = openPlayerRequestedState.value
    lateinit var autoplayState: State<Boolean>
    val autoplay: Boolean get() = autoplayState.value
    lateinit var partyStateState: State<ListenTogether.State>
    val partyState: ListenTogether.State get() = partyStateState.value
    lateinit var partyServerStatusState: State<ServerConnectionState>
    val partyServerStatus: ServerConnectionState get() = partyServerStatusState.value
    lateinit var listenBrainzTokenState: State<String>
    val listenBrainzToken: String get() = listenBrainzTokenState.value
    lateinit var onboardingCompleteState: State<Boolean>
    val onboardingComplete: Boolean get() = onboardingCompleteState.value
    lateinit var detailStackState: State<List<DetailPage>>
    val detailStack: List<DetailPage> get() = detailStackState.value
    lateinit var homeStateState: State<UiState<List<HomeShelf>>>
    val homeState: UiState<List<HomeShelf>> get() = homeStateState.value
    lateinit var hideRecentsState: State<Boolean>
    val hideRecents: Boolean get() = hideRecentsState.value
    lateinit var hideHomeVideosState: State<Boolean>
    val hideHomeVideos: Boolean get() = hideHomeVideosState.value
    lateinit var hideTopPicksState: State<Boolean>
    val hideTopPicks: Boolean get() = hideTopPicksState.value
    lateinit var hideHomeMoodsState: State<Boolean>
    val hideHomeMoods: Boolean get() = hideHomeMoodsState.value
    lateinit var homeLoadingMoreState: State<Boolean>
    val homeLoadingMore: Boolean get() = homeLoadingMoreState.value
    lateinit var homeRecentlyPlayedLoadingState: State<Boolean>
    val homeRecentlyPlayedLoading: Boolean get() = homeRecentlyPlayedLoadingState.value
    lateinit var topPicksState: State<List<TopPick>?>
    val topPicks: List<TopPick>? get() = topPicksState.value
    lateinit var topPicksLoadingState: State<Boolean>
    val topPicksLoading: Boolean get() = topPicksLoadingState.value
    lateinit var updateAvailableState: State<AppUpdateChecker.UpdateInfo?>
    val updateAvailable: AppUpdateChecker.UpdateInfo? get() = updateAvailableState.value
    lateinit var queryState: State<String>
    val query: String get() = queryState.value
    lateinit var resultsState: State<UiState<List<SearchResult>>?>
    val results: UiState<List<SearchResult>>? get() = resultsState.value
    lateinit var exploreStateState: State<UiState<List<MoodGenreSection>>>
    val exploreState: UiState<List<MoodGenreSection>> get() = exploreStateState.value
    lateinit var mixesStateState: State<UiState<List<KeyedMix>>>
    val mixesState: UiState<List<KeyedMix>> get() = mixesStateState.value
    lateinit var selectedMoodGenreState: State<MoodGenre?>
    val selectedMoodGenre: MoodGenre? get() = selectedMoodGenreState.value
    lateinit var moodGenreShelvesState: State<UiState<List<HomeShelf>>>
    val moodGenreShelves: UiState<List<HomeShelf>> get() = moodGenreShelvesState.value
    lateinit var libraryStateState: State<UiState<LibraryPage>>
    val libraryState: UiState<LibraryPage> get() = libraryStateState.value
    lateinit var filterState: State<SearchFilter>
    val filter: SearchFilter get() = filterState.value
    lateinit var searchSourceState: State<SearchSource>
    val searchSource: SearchSource get() = searchSourceState.value
    lateinit var libraryResultsState: State<UiState<List<Song>>?>
    val libraryResults: UiState<List<Song>>? get() = libraryResultsState.value
    lateinit var spotifySearchHitsState: State<UiState<com.bocchi.player.data.spotify.SpotifySearchResults>?>
    val spotifySearchHits: UiState<com.bocchi.player.data.spotify.SpotifySearchResults>? get() = spotifySearchHitsState.value
    lateinit var addonResultsState: State<UiState<List<Song>>?>
    val addonResults: UiState<List<Song>>? get() = addonResultsState.value
    lateinit var signedInState: State<Boolean>
    val signedIn: Boolean get() = signedInState.value
    lateinit var homeSourceState: State<String>
    val homeSource: String get() = homeSourceState.value
    lateinit var incomingJamInviteState: State<ParsedJamInvite?>
    val incomingJamInvite: ParsedJamInvite? get() = incomingJamInviteState.value
    lateinit var accountState: State<Account?>
    val account: Account? get() = accountState.value
    lateinit var selectedChannelNameState: State<String?>
    val selectedChannelName: String? get() = selectedChannelNameState.value
    lateinit var googleAccountsState: State<List<GoogleAccountSession>>
    val googleAccounts: List<GoogleAccountSession> get() = googleAccountsState.value
    lateinit var activeAccountIdState: State<String?>
    val activeAccountId: String? get() = activeAccountIdState.value
    lateinit var activeProfileIdState: State<String?>
    val activeProfileId: String? get() = activeProfileIdState.value
    lateinit var historyStateState: State<UiState<List<Song>>>
    val historyState: UiState<List<Song>> get() = historyStateState.value
    lateinit var lyricsState: State<List<LyricLine>?>
    val lyrics: List<LyricLine>? get() = lyricsState.value
    lateinit var lyricsSourceState: State<LyricsSource?>
    val lyricsSource: LyricsSource? get() = lyricsSourceState.value
    lateinit var lyricsCheckedState: State<Boolean>
    val lyricsChecked: Boolean get() = lyricsCheckedState.value
    lateinit var lyricsProviderStatesState: State<Map<LyricsSource, LyricsProviderState>>
    val lyricsProviderStates: Map<LyricsSource, LyricsProviderState> get() = lyricsProviderStatesState.value
    lateinit var searchHistoryState: State<List<SearchHistoryEntity>>
    val searchHistory: List<SearchHistoryEntity> get() = searchHistoryState.value
    lateinit var searchSuggestionsState: State<List<String>>
    val searchSuggestions: List<String> get() = searchSuggestionsState.value
    lateinit var searchLoadingMoreState: State<Boolean>
    val searchLoadingMore: Boolean get() = searchLoadingMoreState.value
    lateinit var searchScrollResetState: State<Int>
    val searchScrollReset: Int get() = searchScrollResetState.value
    lateinit var releaseLibraryState: State<Map<String, LibraryState>>
    val releaseLibrary: Map<String, LibraryState> get() = releaseLibraryState.value
    lateinit var detailSongSortsState: State<Map<String, SongSort>>
    val detailSongSorts: Map<String, SongSort> get() = detailSongSortsState.value
    lateinit var downloadedMusicSortState: State<LocalMusicSort>
    val downloadedMusicSort: LocalMusicSort get() = downloadedMusicSortState.value
    lateinit var localMusicSortState: State<LocalMusicSort>
    val localMusicSort: LocalMusicSort get() = localMusicSortState.value
    lateinit var downloadedMusicViewTypeState: State<LibraryViewType>
    val downloadedMusicViewType: LibraryViewType get() = downloadedMusicViewTypeState.value
    lateinit var localMusicViewTypeState: State<LibraryViewType>
    val localMusicViewType: LibraryViewType get() = localMusicViewTypeState.value
    lateinit var likeStatusesState: State<Map<String, LikeStatus>>
    val likeStatuses: Map<String, LikeStatus> get() = likeStatusesState.value
    lateinit var offlineLikedState: State<Set<String>>
    val offlineLiked: Set<String> get() = offlineLikedState.value
    lateinit var offlinePlaylistsState: State<List<OfflinePlaylist>>
    val offlinePlaylists: List<OfflinePlaylist> get() = offlinePlaylistsState.value
    lateinit var pinnedToOriginalState: State<Set<String>>
    val pinnedToOriginal: Set<String> get() = pinnedToOriginalState.value
    lateinit var playlistsState: State<List<UserPlaylist>>
    val playlists: List<UserPlaylist> get() = playlistsState.value
    lateinit var playlistsLoadingState: State<Boolean>
    val playlistsLoading: Boolean get() = playlistsLoadingState.value
    lateinit var savedDownloadsState: State<Map<String, String>>
    val savedDownloads: Map<String, String> get() = savedDownloadsState.value
    lateinit var localMusicFolderUriState: State<String>
    val localMusicFolderUri: String get() = localMusicFolderUriState.value
    lateinit var filterNonMusicAudioState: State<Boolean>
    val filterNonMusicAudio: Boolean get() = filterNonMusicAudioState.value
    lateinit var webdavUrlState: State<String>
    val webdavUrl: String get() = webdavUrlState.value
    lateinit var smbHostState: State<String>
    val smbHost: String get() = smbHostState.value
    lateinit var librarySortState: State<LibrarySort>
    val librarySort: LibrarySort get() = librarySortState.value
    lateinit var savedCollectionsState: State<Map<String, SavedCollection>>
    val savedCollections: Map<String, SavedCollection> get() = savedCollectionsState.value
    lateinit var localPlaylistsState: State<List<LocalPlaylist>>
    val localPlaylists: List<LocalPlaylist> get() = localPlaylistsState.value
    lateinit var queueUndoState: State<QueueUndoNotice?>
    val queueUndo: QueueUndoNotice? get() = queueUndoState.value
    lateinit var awaitingPartyStartState: State<Boolean>
    val awaitingPartyStart: Boolean get() = awaitingPartyStartState.value
    lateinit var shuffleEnabledState: State<Boolean>
    val shuffleEnabled: Boolean get() = shuffleEnabledState.value
    lateinit var syncedLyricsEnabledState: State<Boolean>
    val syncedLyricsEnabled: Boolean get() = syncedLyricsEnabledState.value
    lateinit var lyricsSourcesState: State<Set<LyricsSource>>
    val lyricsSources: Set<LyricsSource> get() = lyricsSourcesState.value
    lateinit var lyricsSourceOrderState: State<List<LyricsSource>>
    val lyricsSourceOrder: List<LyricsSource> get() = lyricsSourceOrderState.value
    lateinit var prioritizeSyllableSyncState: State<Boolean>
    val prioritizeSyllableSync: Boolean get() = prioritizeSyllableSyncState.value
    lateinit var refreshingState: State<Set<MainViewModel.Feed>>
    val refreshing: Set<MainViewModel.Feed> get() = refreshingState.value
    lateinit var linkRequestState: State<LinkRequest?>
    val linkRequest: LinkRequest? get() = linkRequestState.value
    lateinit var playerSheetScope: CoroutineScope
    lateinit var homeListState: LazyListState
    lateinit var exploreListState: LazyListState
    lateinit var moodGenreListState: LazyListState
    lateinit var libraryListState: LazyListState
    lateinit var historyListState: LazyListState
    lateinit var libraryShowAllGridState: LazyGridState
    lateinit var moodsGridState: LazyGridState
    lateinit var searchListState: LazyListState
    lateinit var mixesListState: LazyListState
    lateinit var profileListState: LazyListState
    lateinit var homePull: PullToRefreshState
    lateinit var explorePull: PullToRefreshState
    lateinit var libraryPull: PullToRefreshState
    lateinit var mixesPull: PullToRefreshState
    lateinit var pageStates: SaveableStateHolder
    lateinit var scope: CoroutineScope
}

@Composable
fun rememberBocchiScreenState(viewModel: MainViewModel): BocchiScreenState {
    val s = remember { BocchiScreenState() }
    s.reduceDynamicBlurState = AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    s.progressiveBlurState = AppSettings.progressiveBlur.collectAsStateWithLifecycle()
    s.miniPlayerTapState = AppSettings.miniPlayerTap.collectAsStateWithLifecycle()
    s.reducePlayerMotionState = AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    s.openPlayerRequestedState = PlayerDeepLink.pending.collectAsStateWithLifecycle()
    s.autoplayState = AppSettings.autoplay.collectAsStateWithLifecycle()
    s.partyStateState = ListenTogether.state.collectAsStateWithLifecycle()
    s.partyServerStatusState = ListenTogether.serverConnectionState.collectAsStateWithLifecycle()
    s.listenBrainzTokenState = AppSettings.listenBrainzToken.collectAsStateWithLifecycle()
    s.onboardingCompleteState = AppSettings.onboardingComplete.collectAsStateWithLifecycle()
    s.detailStackState = viewModel.detailStack.collectAsStateWithLifecycle()
    s.homeStateState = viewModel.home.collectAsStateWithLifecycle()
    s.hideRecentsState = AppSettings.hideRecents.collectAsStateWithLifecycle()
    s.hideHomeVideosState = AppSettings.hideHomeVideos.collectAsStateWithLifecycle()
    s.hideTopPicksState = AppSettings.hideTopPicks.collectAsStateWithLifecycle()
    s.hideHomeMoodsState = AppSettings.hideHomeMoods.collectAsStateWithLifecycle()
    s.homeLoadingMoreState = viewModel.homeLoadingMore.collectAsStateWithLifecycle()
    s.homeRecentlyPlayedLoadingState = viewModel.homeRecentlyPlayedLoading.collectAsStateWithLifecycle()
    s.topPicksState = viewModel.topPicks.collectAsStateWithLifecycle()
    s.topPicksLoadingState = viewModel.topPicksLoading.collectAsStateWithLifecycle()
    s.updateAvailableState = viewModel.updateAvailable.collectAsStateWithLifecycle()
    s.queryState = viewModel.query.collectAsStateWithLifecycle()
    s.resultsState = viewModel.results.collectAsStateWithLifecycle()
    s.exploreStateState = viewModel.explore.collectAsStateWithLifecycle()
    s.mixesStateState = viewModel.mixes.collectAsStateWithLifecycle()
    s.selectedMoodGenreState = viewModel.selectedMoodGenre.collectAsStateWithLifecycle()
    s.moodGenreShelvesState = viewModel.moodGenreShelves.collectAsStateWithLifecycle()
    s.libraryStateState = viewModel.library.collectAsStateWithLifecycle()
    s.filterState = viewModel.filter.collectAsStateWithLifecycle()
    s.searchSourceState = viewModel.searchSource.collectAsStateWithLifecycle()
    s.libraryResultsState = viewModel.libraryResults.collectAsStateWithLifecycle()
    s.spotifySearchHitsState = viewModel.spotifyHits.collectAsStateWithLifecycle()
    s.addonResultsState = viewModel.addonResults.collectAsStateWithLifecycle()
    s.signedInState = viewModel.signedIn.collectAsStateWithLifecycle()
    s.homeSourceState = viewModel.homeSource.collectAsStateWithLifecycle()
    s.incomingJamInviteState = JamInviteLink.pending.collectAsStateWithLifecycle()
    s.accountState = viewModel.account.collectAsStateWithLifecycle()
    s.selectedChannelNameState = viewModel.selectedChannelName.collectAsStateWithLifecycle()
    s.googleAccountsState = viewModel.googleAccounts.collectAsStateWithLifecycle()
    s.activeAccountIdState = viewModel.activeAccountId.collectAsStateWithLifecycle()
    s.activeProfileIdState = viewModel.activeProfileId.collectAsStateWithLifecycle()
    s.historyStateState = viewModel.history.collectAsStateWithLifecycle()
    s.lyricsState = viewModel.lyrics.collectAsStateWithLifecycle()
    s.lyricsSourceState = viewModel.lyricsSource.collectAsStateWithLifecycle()
    s.lyricsCheckedState = viewModel.lyricsChecked.collectAsStateWithLifecycle()
    s.lyricsProviderStatesState = viewModel.lyricsProviderStates.collectAsStateWithLifecycle()
    s.searchHistoryState = viewModel.searchHistory.collectAsStateWithLifecycle()
    s.searchSuggestionsState = viewModel.suggestions.collectAsStateWithLifecycle()
    s.searchLoadingMoreState = viewModel.searchLoadingMore.collectAsStateWithLifecycle()
    s.searchScrollResetState = viewModel.searchScrollReset.collectAsStateWithLifecycle()
    s.releaseLibraryState = viewModel.releaseLibrary.collectAsStateWithLifecycle()
    s.detailSongSortsState = AppSettings.detailSongSorts.collectAsStateWithLifecycle()
    s.downloadedMusicSortState = AppSettings.downloadedMusicSort.collectAsStateWithLifecycle()
    s.localMusicSortState = AppSettings.localMusicSort.collectAsStateWithLifecycle()
    s.downloadedMusicViewTypeState = AppSettings.downloadedMusicViewType.collectAsStateWithLifecycle()
    s.localMusicViewTypeState = AppSettings.localMusicViewType.collectAsStateWithLifecycle()
    s.likeStatusesState = viewModel.likeStatuses.collectAsStateWithLifecycle()
    s.offlineLikedState = OfflinePlaylists.liked.collectAsStateWithLifecycle()
    s.offlinePlaylistsState = OfflinePlaylists.playlists.collectAsStateWithLifecycle()
    s.pinnedToOriginalState = OriginalVersion.pinned.collectAsStateWithLifecycle()
    s.playlistsState = viewModel.playlists.collectAsStateWithLifecycle()
    s.playlistsLoadingState = viewModel.playlistsLoading.collectAsStateWithLifecycle()
    s.savedDownloadsState = Downloads.saved.collectAsStateWithLifecycle()
    s.localMusicFolderUriState = AppSettings.localMusicFolderUri.collectAsStateWithLifecycle()
    s.filterNonMusicAudioState = AppSettings.filterNonMusicAudio.collectAsStateWithLifecycle()
    s.webdavUrlState = AppSettings.webdavUrl.collectAsStateWithLifecycle()
    s.smbHostState = AppSettings.smbHost.collectAsStateWithLifecycle()
    s.librarySortState = AppSettings.librarySort.collectAsStateWithLifecycle()
    s.savedCollectionsState = Downloads.collections.collectAsStateWithLifecycle()
    s.localPlaylistsState = com.bocchi.player.data.spotify.LocalPlaylistStore.playlists.collectAsStateWithLifecycle()
    s.queueUndoState = QueueScreenUndo.notice.collectAsStateWithLifecycle()
    s.awaitingPartyStartState = ListenTogether.awaitingStart.collectAsStateWithLifecycle()
    s.shuffleEnabledState = QueueShuffle.enabled.collectAsStateWithLifecycle()
    s.syncedLyricsEnabledState = AppSettings.syncedLyrics.collectAsStateWithLifecycle()
    s.lyricsSourcesState = AppSettings.lyricsSources.collectAsStateWithLifecycle()
    s.lyricsSourceOrderState = AppSettings.lyricsSourceOrder.collectAsStateWithLifecycle()
    s.prioritizeSyllableSyncState = AppSettings.prioritizeSyllableSync.collectAsStateWithLifecycle()
    s.refreshingState = viewModel.refreshing.collectAsStateWithLifecycle()
    s.linkRequestState = MusicLink.pending.collectAsStateWithLifecycle()
    s.playerSheetScope = rememberCoroutineScope()
    s.homeListState = rememberLazyListState()
    s.exploreListState = rememberLazyListState()
    s.moodGenreListState = rememberLazyListState()
    s.libraryListState = rememberLazyListState()
    s.historyListState = rememberLazyListState()
    s.libraryShowAllGridState = rememberLazyGridState()
    s.moodsGridState = rememberLazyGridState()
    s.searchListState = rememberLazyListState()
    s.mixesListState = rememberLazyListState()
    s.profileListState = rememberLazyListState()
    s.homePull = rememberPullToRefreshState()
    s.explorePull = rememberPullToRefreshState()
    s.libraryPull = rememberPullToRefreshState()
    s.mixesPull = rememberPullToRefreshState()
    s.pageStates = rememberSaveableStateHolder()
    s.scope = rememberCoroutineScope()
    return s
}
