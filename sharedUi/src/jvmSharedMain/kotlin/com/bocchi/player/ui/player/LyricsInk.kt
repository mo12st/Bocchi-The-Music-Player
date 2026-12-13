package com.bocchi.player.ui.player

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.bocchi.player.data.settings.LyricsStyle

/**
 * How a lyric style paints the words.
 *
 * The renderer already had every lever this needs - the ink colour, how far the
 * not-yet-sung words are held back, and how hard the bloom is driven - so a
 * style is a choice of values for them rather than a second renderer. [Plain] is
 * exactly what the panel did before styles existed, which is what keeps the
 * default from changing anything.
 */
internal class LyricsInk(
    /** The colour of the sung words. */
    val ink: Color,
    /** How far the words ahead of the singing are held back. */
    val unsungAlpha: Float,
    /** Multiplies the panel's own bloom; 1 is what it always was. */
    val glowScale: Float,
) {
    companion object {
        /** White at the panel's own unsung alpha, with no extra bloom. */
        val Plain = LyricsInk(Color.White, 0.45f, 1f)
    }
}

/** The ink for [style], with the cover's colour resolved for [LyricsStyle.ARTWORK]. */
@Composable
internal fun rememberLyricsInk(style: LyricsStyle, artworkUrl: String?): LyricsInk = when (style) {
    LyricsStyle.PLAIN -> LyricsInk.Plain
    LyricsStyle.ARTWORK -> LyricsInk(rememberArtworkAccent(artworkUrl), 0.45f, 1f)
    LyricsStyle.TIMED -> LyricsInk(
        ink = MaterialTheme.colorScheme.primary,
        // Further back than the plain look holds them: the contrast between sung
        // and unsung is the whole point of the style, plus a heavier bloom on the
        // words actually being carried.
        unsungAlpha = 0.26f,
        glowScale = 1.5f,
    )
}

/**
 * A colour from the cover of the song being sung, or the theme's accent when
 * the cover has nothing to give.
 *
 * A cover can be missing, or it can be one flat colour - a black album, a white
 * single - and in both cases the palette has no colour to lend the words.
 * Tinting them with a flat cover's only shade is not a style, it is a bug that
 * looks like one, so the fallback is the accent the rest of the player uses.
 * A colour too dark to read on the panel is lifted toward white first, because
 * a legible lyric matters more than an exact one.
 */
@Composable
private fun rememberArtworkAccent(artworkUrl: String?): Color {
    val fallback = MaterialTheme.colorScheme.primary
    if (artworkUrl.isNullOrBlank()) return fallback
    val palette = rememberArtworkColors(artworkUrl)
    return remember(palette, fallback) {
        val colours = palette.colors.filter { it.alpha > 0.5f }
        val spread = if (colours.isEmpty()) 0f else colours.maxOf { it.luminance() } - colours.minOf { it.luminance() }
        val brightest = colours.maxByOrNull { it.luminance() }
        when {
            // A flat cover has one shade and no palette to speak of.
            spread < FLAT_COVER_SPREAD -> fallback
            brightest == null -> fallback
            brightest.luminance() < MIN_LYRIC_LUMINANCE -> lerp(brightest, Color.White, LIFT_TOWARD_WHITE)
            else -> brightest
        }
    }
}

/** Below this, every sample of a cover is the same shade and there is no colour to lend. */
private const val FLAT_COVER_SPREAD = 0.08f

/** A lyric has to be readable on the panel before it is anything else. */
private const val MIN_LYRIC_LUMINANCE = 0.35f

private const val LIFT_TOWARD_WHITE = 0.45f
