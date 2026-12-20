package com.bocchi.player.desktop

import androidx.compose.runtime.Composable
import com.bocchi.player.data.settings.LibrarySort
import com.bocchi.player.ui.AppUiHost
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * What the shared pages ask the app around them, answered for a desktop.
 *
 * The pages themselves are the phone's — Home, Library, Explore, Search and the
 * rows they are built from. This supplies the handful of things that differ on
 * a computer, and answers the ones a desktop genuinely has no notion of with
 * the empty value rather than a guess.
 */
class DesktopAppUiHost(
    /** The tracks read off the folder, which is what "downloaded" means here. */
    private val onDisk: () -> Set<String> = { emptySet() },
) : AppUiHost {

    /** The phone's rule about a swipe on a row; a window has no such gesture. */
    override val swipeToPlayNext: StateFlow<Boolean> = MutableStateFlow(false)

    /** Playlists are not written on the desktop yet, so nothing is pinned. */
    override val pinnedPlaylists: StateFlow<List<String>> = MutableStateFlow(emptyList())

    override val librarySort: StateFlow<LibrarySort> = MutableStateFlow(LibrarySort.DEFAULT)

    @Composable
    override fun downloadedIds(): Set<String> = onDisk()
}
