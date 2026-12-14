package com.bocchi.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import dev.chrisbanes.haze.HazeState
import com.bocchi.player.ui.player.PlayerDock
import com.bocchi.player.ui.screens.DriveBackupAlerts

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
}
