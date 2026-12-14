package com.bocchi.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.bocchi.player.R
import com.bocchi.player.data.stats.RankedEntry
import com.bocchi.player.data.stats.ReplaySummary
import com.bocchi.player.ui.icons.BocchiIcons
import com.bocchi.player.ui.theme.appTokens

/*
 * The Profile page: who is listening, what they have listened to, and the way
 * into the pages that already answer those questions.
 *
 * Every number on it is read from [ReplaySummary], the same summary the Replay
 * page draws, over the same stored months - there is no separate tally here and
 * nothing is estimated to fill a row. A listener with nothing recorded gets the
 * empty line rather than a zeroed dashboard, and a listener who has not signed
 * in still sees their own listening, because that history belongs to the device
 * and not to the account.
 */

private val PROFILE_GUTTER = 20.dp
private val AVATAR = 84.dp
private val ARTIST_AVATAR = 68.dp

/**
 * @param summary the all-time listening summary, or null while it is still being
 *   read or when this device has recorded nothing.
 * @param loading true while that first read is in flight, so the page shows a
 *   placeholder instead of the empty line.
 * @param memberSince `MM/YY` of the first month this device recorded anything.
 * @param onOpenArtistAlbum opens a ranked artist or album by its browse id, the
 *   same way a search row opens one.
 */
@Composable
fun ProfileScreen(
    signedIn: Boolean,
    displayName: String?,
    memberSince: String?,
    summary: ReplaySummary?,
    loading: Boolean,
    onSignIn: () -> Unit,
    onOpenReplay: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenArtistAlbum: (RankedEntry) -> Unit,
    /** Opens the channel and profile switcher, which used to live on the top bar. */
    onSwitchAccount: (() -> Unit)? = null,
    listState: LazyListState,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    LazyColumn(        state = listState,
        contentPadding = contentPadding,
        modifier = modifier.fillMaxSize(),
    ) {
        item {
            ProfileHeader(
                signedIn = signedIn,
                displayName = displayName,
                memberSince = memberSince,
                onSignIn = onSignIn,
            )
        }

        // The three numbers, and only when there is something behind them: a row
        // of zeros reads as a broken page, not as a new listener.
        val stats = summary?.takeUnless { it.isEmpty }
        if (stats != null) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PROFILE_GUTTER, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ProfileStat(
                        value = stats.minutes.toString(),
                        label = stringResource(R.string.minutes),
                        modifier = Modifier.weight(1f),
                    )
                    ProfileStat(
                        value = stats.distinctArtists.toString(),
                        label = stringResource(R.string.artists),
                        modifier = Modifier.weight(1f),
                    )
                    ProfileStat(
                        value = stats.distinctSongs.toString(),
                        label = stringResource(R.string.songs),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (stats != null && stats.artists.isNotEmpty()) {
            item {
                SectionLabel(stringResource(R.string.top_artists))
            }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = PROFILE_GUTTER),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(stats.artists.take(12)) { artist ->
                        ArtistAvatar(artist = artist, onClick = { onOpenArtistAlbum(artist) })
                    }
                }
            }
        }

        if (stats != null && stats.albums.isNotEmpty()) {
            item {
                SectionLabel(stringResource(R.string.top_albums))
            }
            items(stats.albums.take(9).chunked(3)) { row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PROFILE_GUTTER)
                        .padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    row.forEach { album ->
                        AlbumCard(
                            album = album,
                            onClick = { onOpenArtistAlbum(album) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    // Two in the last row still line up with the three above them
                    // rather than stretching to fill the width.
                    repeat(3 - row.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        if (!loading && stats == null) {
            item {
                Text(
                    text = stringResource(R.string.profile_no_listening),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = PROFILE_GUTTER, vertical = 18.dp),
                )
            }
        }

        // The pages that already hold the rest of the answers. Nothing here is a
        // new screen: each row opens one that exists.
        item {
            Column(Modifier.padding(top = 6.dp)) {
                if (onSwitchAccount != null && signedIn) {
                    // Where Instagram keeps it: switching accounts is a row on
                    // your own profile, not a control on the bar. One
                    // destination per control.
                    ProfileRow(
                        title = stringResource(R.string.switch_account),
                        subtitle = stringResource(R.string.profile_switch_account_subtitle),
                        onClick = onSwitchAccount,
                    )
                }
                ProfileRow(
                    title = stringResource(R.string.replay),
                    subtitle = stringResource(R.string.profile_replay_subtitle),
                    onClick = onOpenReplay,
                )
                ProfileRow(
                    title = stringResource(R.string.history),
                    subtitle = stringResource(R.string.profile_history_subtitle),
                    onClick = onOpenHistory,
                )
                ProfileRow(
                    title = stringResource(R.string.account_scrobbling),
                    subtitle = stringResource(R.string.profile_account_subtitle),
                    onClick = onOpenAccount,
                )
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun ProfileHeader(
    signedIn: Boolean,
    displayName: String?,
    memberSince: String?,
    onSignIn: () -> Unit,
) {
    val tokens = appTokens()
    val name = displayName?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.profile_guest)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PROFILE_GUTTER)
            .padding(top = 10.dp, bottom = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The ring is the theme's own accent gradient, and the disc inside it is
        // the page's surface, so the same avatar reads on a white page and a
        // near-black one without a second colour to keep in step.
        Box(
            modifier = Modifier
                .size(AVATAR)
                .background(tokens.gradientBrush(), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(AVATAR - 6.dp)
                    .background(MaterialTheme.colorScheme.surface, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = name.take(1).uppercase(),
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val since = memberSince
            if (since != null) {
                Text(
                    text = stringResource(R.string.listening_since, since),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!signedIn) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.profile_sign_in),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSignIn() }
                        .padding(vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun ProfileStat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(start = PROFILE_GUTTER, end = PROFILE_GUTTER, top = 14.dp, bottom = 10.dp),
    )
}

@Composable
private fun ArtistAvatar(artist: RankedEntry, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(ARTIST_AVATAR)
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(ARTIST_AVATAR)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            val art = artist.artworkUrl
            if (art != null) {
                AsyncImage(
                    model = art,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = artist.title.take(1).uppercase(),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = artist.title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AlbumCard(album: RankedEntry, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier.clickable { onClick() }) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            val art = album.artworkUrl
            if (art != null) {
                AsyncImage(
                    model = art,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = album.title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val subtitle = album.subtitle
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ProfileRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = PROFILE_GUTTER, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = BocchiIcons.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}
