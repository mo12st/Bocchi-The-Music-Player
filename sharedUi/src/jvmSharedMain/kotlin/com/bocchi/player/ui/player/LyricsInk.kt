package com.bocchi.player.ui.player

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bocchi.player.data.settings.LyricsStyle

/**
 * How a lyric theme paints the words and how it crosses them as they are sung.
 *
 * The renderer already had every lever this needs - the colour of the sung
 * words, the colour of the ones still to come, how hard the bloom is driven, and
 * how wide the wipe's soft edge is - so a theme is a choice of values for them
 * rather than a second renderer. [Plain] is exactly what the panel did before
 * themes existed, which is what keeps the default from changing anything.
 *
 * The wipe itself is the progress effect: it is driven by the line's own
 * timings, so it moves with the singing rather than on a clock of its own. A
 * theme chooses how that edge looks - hard, narrow, or wide enough to read as
 * light - and whether the line also carries a bar that fills as it is sung,
 * which is the only progress cue a file without word timings can honestly give.
 */
class LyricsInk(
    /** The colour of the words already sung. */
    val sung: Color,
    /** The colour of the words still to come, drawn at [unsungAlpha]. */
    val unsung: Color,
    /** How far the words ahead of the singing are held back. */
    val unsungAlpha: Float,
    /** The colour of the bloom coming off a held note. */
    val glow: Color,
    /** Multiplies the panel's own bloom; 1 is what it always was, 0 is none. */
    val glowScale: Float,
    /** How far the wipe's edge is softened. Zero leaves a hard edge. */
    val feather: Dp,
    /** A bar under the playing line that fills as the line is sung, or null for none. */
    val bar: Color?,
) {
    companion object {
        /** White at the panel's own unsung alpha, with no extra bloom. */
        val Plain = LyricsInk(
            sung = Color.White,
            unsung = Color.White,
            unsungAlpha = 0.45f,
            glow = Color.White,
            glowScale = 1f,
            feather = 30.dp,
            bar = null,
        )
    }
}

/** The ink for [style], with the cover's colour resolved for [LyricsStyle.AURORA]. */
@Composable
fun rememberLyricsInk(style: LyricsStyle, artworkUrl: String?): LyricsInk = when (style) {
    LyricsStyle.CLASSIC -> LyricsInk.Plain
    LyricsStyle.NEON -> LyricsInk(
        sung = NeonCyan,
        unsung = NeonIndigo,
        unsungAlpha = 0.55f,
        glow = NeonCyan,
        glowScale = 1.9f,
        feather = 44.dp,
        bar = NeonCyan,
    )
    LyricsStyle.EMBER -> LyricsInk(
        sung = EmberAmber,
        unsung = EmberBrown,
        unsungAlpha = 0.55f,
        glow = EmberAmber,
        glowScale = 1.5f,
        feather = 22.dp,
        bar = EmberAmber,
    )
    LyricsStyle.INK -> LyricsInk(
        sung = Color.White,
        // Further back than the plain look holds them: the contrast between what
        // has been sung and what has not is the whole of this theme, and a bloom
        // would put the light back where the hard edge was meant to be.
        unsung = Color.White,
        unsungAlpha = 0.24f,
        glow = Color.White,
        glowScale = 0f,
        feather = 0.dp,
        bar = Color.White,
    )
    LyricsStyle.AURORA -> {
        val accent = rememberArtworkAccent(artworkUrl)
        LyricsInk(
            sung = accent,
            unsung = accent,
            unsungAlpha = 0.42f,
            glow = accent,
            glowScale = 1.6f,
            feather = 60.dp,
            bar = accent,
        )
    }
}

/** Electric cyan, bright enough to read on any cover behind it. */
private val NeonCyan = Color(0xFF4DF3FF)

/** The indigo the cyan is sung out of. Light enough that the coming words still read. */
private val NeonIndigo = Color(0xFF9AA6F0)

/** Amber, for a candle rather than a lamp. */
private val EmberAmber = Color(0xFFFFB259)

/** The warm brown the amber is sung out of. */
private val EmberBrown = Color(0xFFC98F72)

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
