package com.bocchi.player.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bocchi.player.data.settings.AppTheme
import com.bocchi.player.data.settings.PlayerTheme
import com.bocchi.player.ui.theme.LocalCardRadius
import com.bocchi.player.ui.theme.LocalHeadingScale
import com.bocchi.player.ui.theme.LocalHeadingWeight
import com.bocchi.player.ui.theme.LocalSectionLabelCaps

/*
 * The look, as opposed to the palette: a colour theme says which colours, and a
 * look says how they are used — the surface they are laid on, how round
 * everything is, and how a section heading is set. Two separate choices, so any
 * colour theme can sit on any look.
 */

/**
 * The surfaces one look lays down in one mode.
 *
 * A look that answers for a single mode pins that mode ([ThemeLook.dark]) and
 * needs nothing more than the flat fields below. A look that answers for both - a
 * theme whose dark page is near-black and whose light page is white, the way a
 * social app ships - names a set for each and leaves [ThemeLook.dark] null, so
 * the phone's own setting decides which one is drawn. Without that, a look could
 * only ever be a room with the lights fixed.
 */
class LookSurfaces(
    val background: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val onBackground: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val outline: Color,
)

/** Everything a look decides, with null meaning "whatever the colour theme said". */
class ThemeLook(
    val theme: AppTheme,
    /** Forces light or dark; null follows the phone and the app's own mode setting. */
    val dark: Boolean? = null,
    val background: Color? = null,
    val surface: Color? = null,
    val surfaceVariant: Color? = null,
    val onBackground: Color? = null,
    /**
     * Text on a card. Separate from [onBackground] because Poster puts a black
     * card on a paper page: the page's text is black and the card's is not.
     */
    val onSurface: Color? = null,
    val onSurfaceVariant: Color? = null,
    val outline: Color? = null,
    val cardRadius: Dp = 12.dp,
    /** Section labels in spaced capitals rather than sentence case. */
    val sectionLabelCaps: Boolean = true,
    /** Multiplies the section heading size. */
    val headingScale: Float = 1f,
    val headingWeight: FontWeight = FontWeight.SemiBold,
    /**
     * Letter spacing on a section heading, in sp. Zero leaves the type alone.
     * A theme never sets it for Arabic - the heading composable drops it where
     * the words are Arabic, because tracking breaks the joins between letters.
     */
    val headingTracking: Float = 0f,
    /** The theme's accent, laid over the colour theme's primary when it is set. */
    val accent: Color? = null,
    /** The backdrop behind the player. Part of the theme, not a second setting. */
    val playerTheme: PlayerTheme = PlayerTheme.DEFAULT,
    val shapes: Shapes = BocchiShapes,
    /** Surfaces for light mode, when the look answers for both modes. */
    val lightSurfaces: LookSurfaces? = null,
    /** Surfaces for dark mode, when the look answers for both modes. */
    val darkSurfaces: LookSurfaces? = null,
    /**
     * The accent as more than one colour, for a bar, a ring or a selected state.
     * Null means the look has one accent and nothing to blend it with.
     */
    val accentGradient: List<Color>? = null,
    /** Whether the bar sets labels under its glyphs; null leaves the setting in charge. */
    val tabLabels: Boolean? = null,
    /** Whether Home leads with a row of circular artwork above its shelves. */
    val storiesRow: Boolean = false,
)

/** The surfaces this look lays down in [dark], or null when it does not answer for that mode. */
fun ThemeLook.surfacesFor(dark: Boolean): LookSurfaces? = if (dark) darkSurfaces else lightSurfaces

private val NightShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(10.dp),
    extraLarge = RoundedCornerShape(14.dp),
)

private val InstagramShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

private val EmberShapes = Shapes(
    extraSmall = RoundedCornerShape(14.dp),
    small = RoundedCornerShape(18.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(34.dp),
)

/**
 * The themes.
 *
 * Each one changes four things, and it has to change all four to be a theme
 * rather than a corner radius: the palette (page, card, text and accent), the
 * backdrop behind the player, the corner language, and the type. Classic is the
 * app as it already is, so nothing moves for anyone who does not choose.
 *
 * Instagram is the first that answers for both modes rather than pinning one, and
 * the first to reach the bar: its glyphs stand without labels under them. It
 * also carries a gradient, because one pink is not the identity it is imitating -
 * the accent is the first stop of that gradient and the gradient is what a
 * selected state or a progress line is drawn from.
 */
fun lookFor(theme: AppTheme): ThemeLook = when (theme) {
    // Classic: exactly what the colour theme asks for, and nothing more.
    AppTheme.CLASSIC -> ThemeLook(AppTheme.CLASSIC)

    // Night: a cool near-black room, mint accent, tight corners and heavy
    // headings, with the cover itself blurred behind the player.
    AppTheme.NIGHT -> ThemeLook(
        theme = AppTheme.NIGHT,
        dark = true,
        background = Color(0xFF0A0B0D),
        surface = Color(0xFF14161A),
        surfaceVariant = Color(0xFF1B1F24),
        onBackground = Color(0xFFF2F4F7),
        onSurface = Color(0xFFF2F4F7),
        onSurfaceVariant = Color(0xFFA6AFBA),
        outline = Color(0xFF2A3037),
        accent = Color(0xFF6FD3C0),
        cardRadius = 8.dp,
        sectionLabelCaps = true,
        headingScale = 1.06f,
        headingWeight = FontWeight.W800,
        headingTracking = 0.6f,
        playerTheme = PlayerTheme.SIMPLE,
        shapes = NightShapes,
    )

    // Ember: warm paper, terracotta accent, generous corners and light headings,
    // with the drifting mesh behind the player. Light, so it is its own page
    // whatever the phone is set to, the way a printed sheet would be.
    AppTheme.EMBER -> ThemeLook(
        theme = AppTheme.EMBER,
        dark = false,
        background = Color(0xFFF6EFE6),
        surface = Color(0xFFFFF9F1),
        surfaceVariant = Color(0xFFEFE4D6),
        onBackground = Color(0xFF221A14),
        onSurface = Color(0xFF221A14),
        onSurfaceVariant = Color(0xFF6E5B4A),
        outline = Color(0xFFD9C7B2),
        accent = Color(0xFFB4441F),
        cardRadius = 22.dp,
        sectionLabelCaps = false,
        headingScale = 0.98f,
        headingWeight = FontWeight.W500,
        headingTracking = -0.2f,
        playerTheme = PlayerTheme.LEGACY,
        shapes = EmberShapes,
    )

    // Instagram: near-black page or white page, charcoal or soft neutral cards,
    // one hairline, square-ish corners, sentence-case labels, and a bar of glyphs
    // with no labels under them. The gradient is the accent, so nothing here is a
    // second setting to keep in step with the first.
    AppTheme.INSTAGRAM -> ThemeLook(
        theme = AppTheme.INSTAGRAM,
        lightSurfaces = InstagramLightSurfaces,
        darkSurfaces = InstagramDarkSurfaces,
        accent = Color(0xFFE1306C),
        accentGradient = InstagramGradient,
        cardRadius = 12.dp,
        sectionLabelCaps = false,
        headingScale = 1f,
        headingWeight = FontWeight.W600,
        headingTracking = -0.2f,
        playerTheme = PlayerTheme.DEFAULT,
        shapes = InstagramShapes,
        tabLabels = false,
        storiesRow = true,
    )
}

/** The colour theme's scheme with the look's surfaces laid over it, in [dark]. */
fun lookScheme(base: ColorScheme, look: ThemeLook, dark: Boolean = false): ColorScheme {
    // A look that answers for both modes is asked first: it has a page and a card
    // for this one, and there is nothing for the flat fields to add.
    look.surfacesFor(dark)?.let { mode ->
        return base.copy(
            background = mode.background,
            surface = mode.surface,
            surfaceVariant = mode.surfaceVariant,
            onBackground = mode.onBackground,
            onSurface = mode.onSurface,
            onSurfaceVariant = mode.onSurfaceVariant,
            outline = mode.outline,
        )
    }
    if (look.background == null) return base
    return base.copy(
        background = look.background,
        surface = look.surface ?: base.surface,
        surfaceVariant = look.surfaceVariant ?: base.surfaceVariant,
        onBackground = look.onBackground ?: base.onBackground,
        onSurface = look.onSurface ?: look.onBackground ?: base.onSurface,
        onSurfaceVariant = look.onSurfaceVariant ?: base.onSurfaceVariant,
        outline = look.outline ?: base.outline,
    )
}

/*
 * Readability, derived from the surface rather than trusted from the palette.
 *
 * A colour theme names one set of text colours for one background. A look can
 * swap the background and the cards underneath those colours without touching
 * them, and the two choices are independent: any colour theme can sit on any
 * look. So a pair that reads perfectly in one combination can be white on cream
 * in another — which is how a Settings page can lose its own labels.
 *
 * These three functions close that hole at the one place every scheme passes
 * through. A colour that already reads is left exactly as the palette wrote it;
 * only a colour that does not read is replaced, by one derived from the surface
 * it is actually drawn on.
 */

/** Perceived lightness, 0 for black and 1 for white, as WCAG defines it. */
private fun Color.lightness(): Float {
    fun c(u: Float): Float =
        if (u <= 0.03928f) u / 12.92f else Math.pow(((u + 0.055) / 1.055).toDouble(), 2.4).toFloat()
    return 0.2126f * c(red) + 0.7152f * c(green) + 0.0722f * c(blue)
}

private fun contrastOf(a: Color, b: Color): Float {
    val la = a.lightness()
    val lb = b.lightness()
    val hi = if (la > lb) la else lb
    val lo = if (la > lb) lb else la
    return (hi + 0.05f) / (lo + 0.05f)
}

/** The ink a surface asks for: near-black on a light one, near-white on a dark one. */
private fun inkFor(surface: Color): Color =
    if (surface.lightness() > 0.42f) Color(0xFF111111) else Color(0xFFF6F6F3)

/** [inkFor] pulled a quarter of the way back toward the surface, for muted text. */
private fun mutedInkFor(surface: Color): Color {
    val ink = inkFor(surface)
    return Color(
        red = ink.red * 0.75f + surface.red * 0.25f,
        green = ink.green * 0.75f + surface.green * 0.25f,
        blue = ink.blue * 0.75f + surface.blue * 0.25f,
        alpha = 1f,
    )
}

private fun blend(a: Color, b: Color, t: Float): Color = Color(
    red = a.red * (1f - t) + b.red * t,
    green = a.green * (1f - t) + b.green * t,
    blue = a.blue * (1f - t) + b.blue * t,
    alpha = a.alpha,
)

/**
 * [preferred] when it reads on every one of [surfaces]; otherwise an ink taken
 * from the surface it reads worst on. [min] decides which ink: the text colour
 * for body copy, the softer one for a muted line.
 */
private fun readableInk(preferred: Color, min: Float, surfaces: List<Color>): Color {
    if (surfaces.all { contrastOf(it, preferred) >= min }) return preferred
    var worst = surfaces.first()
    for (s in surfaces) if (contrastOf(s, preferred) < contrastOf(worst, preferred)) worst = s
    return if (min >= 4f) inkFor(worst) else mutedInkFor(worst)
}

/**
 * The accent kept, but made to read: stepped toward the surface's ink until it
 * clears [min] against every surface it is drawn on. A hue is identity, so the
 * hue survives; only its lightness moves, and only when it has to.
 */
private fun legibleAccent(accent: Color, min: Float, surfaces: List<Color>): Color {
    if (surfaces.all { contrastOf(it, accent) >= min }) return accent
    var worst = surfaces.first()
    for (s in surfaces) if (contrastOf(s, accent) < contrastOf(worst, accent)) worst = s
    val toward = inkFor(worst)
    var out = accent
    repeat(16) {
        out = blend(out, toward, 0.14f)
        if (contrastOf(worst, out) >= min) return out
    }
    return toward
}

/**
 * Every text colour checked against the surface it is actually drawn on.
 *
 * Applied after the look has laid its surfaces over the palette, so it covers
 * the page background, the cards and the muted lines alike, and it covers the
 * accent too — a light accent on a paper page is the same failure as grey text
 * on a cream one. Nothing that already reads is touched.
 */
fun ColorScheme.withReadableInk(): ColorScheme {
    val accent = legibleAccent(primary, 3f, listOf(background, surface, surfaceVariant))
    return copy(
        primary = accent,
        onPrimary = readableInk(onPrimary, 4.5f, listOf(accent)),
        onBackground = readableInk(onBackground, 4.5f, listOf(background)),
        onSurface = readableInk(onSurface, 4.5f, listOf(surface, surfaceVariant)),
        onSurfaceVariant = readableInk(onSurfaceVariant, 3.2f, listOf(background, surface, surfaceVariant)),
    )
}
