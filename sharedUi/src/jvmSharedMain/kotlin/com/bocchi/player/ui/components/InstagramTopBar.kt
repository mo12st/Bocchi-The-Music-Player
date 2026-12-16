package com.bocchi.player.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

/**
 * The bar every tab wears: the wordmark at the page's start, the listener's
 * avatar at its end, and nothing between them. The wordmark is the app's name
 * closed by the coral full stop, the one part of his mark that survives at this
 * size.
 *
 * This is Instagram's own arrangement, and it is the one thing the tabs were
 * each doing differently. Because it is a [Row] with both ends expressed as
 * start and end, it mirrors on its own in a right-to-left layout: no second
 * drawing and no special case.
 *
 * The avatar is the way into Profile from anywhere, which is the reason it
 * belongs on every page rather than only where it was convenient.
 */
@Composable
fun InstagramTopBar(
    wordmark: String,
    avatarUrl: String?,
    onAvatarClick: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * False where the bar's own trailing end already carries the account photo -
     * the app's frosted top bar does - so the page does not end up with two
     * avatars side by side.
     */
    showAvatar: Boolean = true,
) {
    Row(
        // No insets of its own: the bar it sits in already starts at the page's
        // gutter and is as tall as its controls, and a wordmark that brought
        // its own padding would make that bar taller than the tabs beside it.
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // The name and its coral full stop, in the theme's accent and nothing
        // else: no mark beside it, no motion, no contrast correction. At this
        // size the stop is the one piece of his wordmark that still reads, and
        // it is what makes the name look like his app rather than plain text.
        // The name is a mark, not a line of prose: it keeps its designed size when
        // the reader turns the system font up. Scaling it with the font was what
        // cut the top of the letters off against the band at font scale 1.3.
        val density = LocalDensity.current
        val markStyle = MaterialTheme.typography.headlineSmall.copy(
            fontSize = with(density) { 24.dp.toSp() },
            lineHeight = with(density) { 30.dp.toSp() },
        )
        Row {
            Text(
                text = wordmark,
                style = markStyle,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.alignByBaseline(),
            )
            Text(
                text = ".",
                style = markStyle,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.alignByBaseline(),
            )
        }
        if (showAvatar) {
            Avatar(url = avatarUrl, onClick = onAvatarClick)
        } else {
            Spacer(Modifier.size(0.dp))
        }
    }
}

/** The avatar, with the theme's ring so it reads as the same object everywhere. */
@Composable
private fun Avatar(url: String?, onClick: () -> Unit) {
    val ring = Brush.linearGradient(
        listOf(
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.tertiary,
        ),
    )
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(ring)
            .clickable(onClick = onClick)
            .padding(2.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center,
    ) {
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape),
            )
        } else {
            Box(
                Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
        }
    }
}
