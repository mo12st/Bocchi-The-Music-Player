package com.bocchi.player.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.bocchi.player.R
import com.bocchi.player.data.OfflinePlaylist
import com.bocchi.player.data.OfflinePlaylists
import com.bocchi.player.data.model.Song
import com.bocchi.player.data.model.UserPlaylist
import com.bocchi.player.data.spotify.LocalPlaylist
import com.bocchi.player.data.spotify.LocalPlaylistStore
import com.bocchi.player.data.spotify.SpotifyLibrary
import com.bocchi.player.data.spotify.SpotifyPlaylist
import com.bocchi.player.ui.MainViewModel

/**
 * One picker for every kind of playlist: YouTube, Spotify, device (offline)
 * and the app's own local playlists. The id prefix says which store a picked
 * row belongs to. Kept out of MainActivity: that composable is at the JVM
 * method-size limit.
 */
@Composable
fun UnifiedPlaylistPicker(
    target: Song?,
    youtubePlaylists: List<UserPlaylist>,
    youtubeLoading: Boolean,
    offlinePlaylists: List<OfflinePlaylist>,
    localPlaylists: List<LocalPlaylist>,
    signedIn: Boolean,
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
    onNotice: (String) -> Unit,
) {
    val context = LocalContext.current
    var spotifyPlaylists by remember { mutableStateOf<List<SpotifyPlaylist>>(emptyList()) }
    LaunchedEffect(target) {
        if (target != null) {
            spotifyPlaylists = runCatching { SpotifyLibrary.playlists() }.getOrDefault(emptyList())
        }
    }
    val choices = buildList {
        youtubePlaylists.forEach {
            add(it.copy(playlistId = "yt:" + it.playlistId, subtitle = context.getString(R.string.search_source_youtube) + " · " + it.subtitle))
        }
        spotifyPlaylists.forEach { add(UserPlaylist("sp:" + it.id, it.name, "Spotify", it.imageUrl)) }
        offlinePlaylists.forEach {
            add(UserPlaylist("off:" + it.id, it.title, context.getString(R.string.on_device) + " · " + it.songs.size,
                it.songs.firstNotNullOfOrNull { s -> s.thumbnailUrl }))
        }
        localPlaylists.forEach {
            add(UserPlaylist("local:" + it.browseId, it.title, context.getString(R.string.on_device) + " · " + it.songs.size,
                it.songs.firstNotNullOfOrNull { s -> s.thumbnailUrl }))
        }
    }
    PlaylistPickerSheet(
        playlists = choices,
        loading = youtubeLoading && choices.isEmpty(),
        song = target,
        startCreating = target == null,
        onDismiss = onDismiss,
        onAdd = { picked ->
            target?.let { song ->
                var added = 0
                var alreadyThere = 0
                var failed = 0
                var pending = picked.size
                fun done() {
                    if (--pending > 0) return
                    onNotice(
                        when {
                            added > 1 -> context.resources.getQuantityString(
                                R.plurals.added_to_playlists_notice, added, added,
                            )
                            added == 1 -> context.getString(R.string.song_added_to_playlist)
                            alreadyThere > 0 && failed == 0 ->
                                context.getString(R.string.song_already_in_playlist)
                            else -> context.getString(R.string.failed)
                        },
                    )
                }
                if (picked.isEmpty()) { pending = 1; done() }
                picked.forEach { choice ->
                    when {
                        choice.playlistId.startsWith("yt:") -> {
                            if (song.localUri != null) { failed++; done() } else {
                                viewModel.addToPlaylists(
                                    listOf(choice.copy(playlistId = choice.playlistId.removePrefix("yt:"))),
                                    song,
                                ) { a, t, f -> added += a; alreadyThere += t; failed += f; done() }
                            }
                        }
                        choice.playlistId.startsWith("sp:") -> {
                            viewModel.addToSpotifyPlaylist(
                                choice.playlistId.removePrefix("sp:"), song,
                            ) { ok -> if (ok) added++ else failed++; done() }
                        }
                        choice.playlistId.startsWith("off:") -> {
                            val r = OfflinePlaylists.add(
                                setOf(choice.playlistId.removePrefix("off:")), listOf(song),
                            )
                            added += r.added; alreadyThere += r.alreadyThere
                            if (r.added == 0 && r.alreadyThere == 0) failed++
                            done()
                        }
                        choice.playlistId.startsWith("local:") -> {
                            val ok = LocalPlaylistStore.addSong(
                                choice.playlistId.removePrefix("local:"), song,
                            )
                            if (ok) added++ else alreadyThere++
                            done()
                        }
                        else -> { failed++; done() }
                    }
                }
            }
        },
        onCreate = { title, privacy ->
            if (signedIn && target?.localUri == null) {
                viewModel.createPlaylist(title, privacy, target)
            } else {
                OfflinePlaylists.create(title, listOfNotNull(target))
                if (target != null) onNotice(context.getString(R.string.song_added_to_playlist))
            }
        },
    )
}
