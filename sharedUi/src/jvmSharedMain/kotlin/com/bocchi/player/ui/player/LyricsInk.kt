package com.bocchi.player.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bocchi.player.data.settings.LyricsStyle

/**
 * How a theme shows the singing moving through the line.
 *
 * These are four different pictures, not four colours of one: a wipe crosses
 * the words sideways, a column of light rides its edge, a level rises from the
 * bottom of the row, and a gradient travels along the words as they are sung.
 * Two themes sharing a mechanism were indistinguishable in a screenshot even
 * with different colours, so each one here is a mechanism of its own.
 */
enum class LyricProgress {
    /** The lit words advance across the line behind a soft edge. */
    WIPE,

    /** A wipe with a column of light standing in its edge. */
    EDGE_LIGHT,

    /** The lit words rise from the bottom of the row to its top, as a level. */
    LEVEL,

    /** A wipe whose lit words carry a gradient that slides as the line is sung. */
    TRAVEL,
}

/**
 * How a lyric theme paints the words and how it crosses them as they are sung.
 *
 * The renderer already had every lever this needs - the colour of the sung
 * words, the colour of the ones still to come, how hard the bloom is driven,
 * how wide the wipe's edge is - so a theme is a choice of values for them
 * rather than a second renderer. [Plain] is exactly what the panel did before
 * themes existed, which is what keeps the default from changing anything.
 *
 * The progress effect is driven by the line's own timings, so it moves with
 * the singing rather than on a clock of its own. A theme chooses what that
 * effect is, and [LyricProgress] is the whole of the choice.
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
    /** How the singing is shown moving through the line. */
    val progress: LyricProgress,
    /** The hues a travelling gradient moves through; see [LyricProgress.TRAVEL]. */
    val travel: List<Color> = emptyList(),
    /**
     * Whether this effect also runs on a file that timestamps lines but not
     * words. Classic's does not: it is the look the panel always had, and the
     * panel has always lit such a line whole rather than wiping it.
     */
    val timedWipe: Boolean = false,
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
            progress = LyricProgress.WIPE,
        )
    }
}

/** The ink for [style]. */
@Composable
@Suppress("UNUSED_PARAMETER")
fun rememberLyricsInk(style: LyricsStyle, artworkUrl: String?): LyricsInk = when (style) {
    LyricsStyle.CLASSIC -> LyricsInk.Plain

    LyricsStyle.NEON -> LyricsInk(
        sung = NeonCyan,
        unsung = NeonIndigo,
        unsungAlpha = 0.55f,
        glow = NeonCyan,
        glowScale = 1.9f,
        // A hard edge, because the light standing in it is the edge.
        feather = 4.dp,
        progress = LyricProgress.EDGE_LIGHT,
        timedWipe = true,
    )

    LyricsStyle.EMBER -> LyricsInk(
        sung = EmberAmber,
        unsung = EmberBrown,
        unsungAlpha = 0.55f,
        glow = EmberAmber,
        glowScale = 1.5f,
        feather = 22.dp,
        progress = LyricProgress.WIPE,
        timedWipe = true,
    )

    LyricsStyle.INK -> LyricsInk(
        sung = Color.White,
        // Further back than the plain look holds them: what has been sung and
        // what has not is the whole of this theme, and there is no bloom to put
        // light back where the level has not reached.
        unsung = Color.White,
        unsungAlpha = 0.18f,
        glow = Color.White,
        glowScale = 0f,
        feather = 0.dp,
        progress = LyricProgress.LEVEL,
        timedWipe = true,
    )

    LyricsStyle.AURORA -> LyricsInk(
        sung = AuroraTeal,
        unsung = AuroraSlate,
        unsungAlpha = 0.45f,
        glow = AuroraViolet,
        glowScale = 1.3f,
        feather = 54.dp,
        progress = LyricProgress.TRAVEL,
        travel = AuroraTravel,
        timedWipe = true,
    )
}

/** Electric cyan, bright enough to read on any cover behind it. */
private val NeonCyan = Color(0xFF4DF3FF)

/** The indigo the cyan is sung out of. Light enough that the coming words still read. */
private val NeonIndigo = Color(0xFF9AA6F0)

/** Amber, for a candle rather than a lamp. */
private val EmberAmber = Color(0xFFFFB259)

/** The warm brown the amber is sung out of. */
private val EmberBrown = Color(0xFFC98F72)

/** Where the travelling gradient starts, and the colour its unlit words sit in. */
private val AuroraTeal = Color(0xFF3BE8C8)
private val AuroraViolet = Color(0xFF9A8CFF)
private val AuroraSlate = Color(0xFF8C93B8)

/**
 * The hues the travelling gradient moves through.
 *
 * Four of them, not one sampled from the cover: a theme that borrows the
 * cover's brightest colour is the same picture as Neon on any cover whose
 * brightest colour is cyan, which is exactly what a screenshot showed. A
 * gradient cannot equal a single hue whatever the song is.
 */
private val AuroraTravel = listOf(
    Color(0xFF3BE8C8),
    Color(0xFF6FA8FF),
    Color(0xFF9A8CFF),
    Color(0xFFFF7AC6),
    Color(0xFFFFD166),
)
