package com.bocchi.player.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bocchi.player.data.settings.LyricsStyle
import com.bocchi.player.sharedui.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.animation.core.animateFloatAsState

/**
 * The lyric theme control: the disc that opens the menu, and the menu itself.
 *
 * It sits with the translate and romanize discs because that is where the
 * words are being changed from. A theme reachable only through Settings is a
 * setting he has to leave the song to find, and the point of these is that he
 * sees the words change while the song is playing.
 */
@Composable
internal fun LyricThemeButton(open: Boolean, onClick: () -> Unit) {
    val chrome = LocalPlayerChrome.current
    val discAlpha by animateFloatAsState(
        targetValue = if (open) 0.34f else 0.18f,
        label = "themeDisc",
    )
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .additiveChrome(chrome)
            .background(Color.White.copy(alpha = discAlpha))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Palette,
            contentDescription = stringResource(Res.string.lyric_theme),
            tint = if (open) {
                Color.White.copy(alpha = if (chrome) CHROME_FULL_ALPHA else 1f)
            } else {
                chromeWhite(0.78f)
            },
            modifier = Modifier.size(19.dp),
        )
    }
}

/**
 * The themes, one to a row, each shown as the thing it is rather than named at:
 * a strip of words lit up to the wipe's edge and dim after it, in the theme's
 * own colours, with its own edge. Picking by sight is the only way a set of
 * colours can be chosen honestly.
 */
@Composable
internal fun LyricThemeMenu(
    selected: LyricsStyle,
    onPick: (LyricsStyle) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = Color.Black.copy(alpha = 0.66f),
        tonalElevation = 0.dp,
    ) {
        Column(Modifier.padding(vertical = 6.dp)) {
            LyricsStyle.entries.forEach { style ->
                val ink = rememberLyricsInk(style, artworkUrl = null)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(style) }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    // Sung up to the edge, still to come after it.
                    Box(Modifier.width(34.dp).height(6.dp)) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(3.dp))
                                .background(ink.unsung.copy(alpha = ink.unsungAlpha)),
                        )
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(0.55f)
                                .clip(RoundedCornerShape(3.dp))
                                .background(ink.sung),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = style.label(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (style == selected) Color.White else Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (style == selected) {
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

/** The theme's name, in the reader's language. */
@Composable
private fun LyricsStyle.label(): String = stringResource(
    when (this) {
        LyricsStyle.CLASSIC -> Res.string.lyric_theme_classic
        LyricsStyle.NEON -> Res.string.lyric_theme_neon
        LyricsStyle.EMBER -> Res.string.lyric_theme_ember
        LyricsStyle.INK -> Res.string.lyric_theme_ink
        LyricsStyle.AURORA -> Res.string.lyric_theme_aurora
    },
)
