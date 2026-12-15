package com.bocchi.player.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.bocchi.player.data.settings.AppTheme
import com.bocchi.player.data.settings.PlayerTheme
import com.bocchi.player.design.BocchiPalette
import com.bocchi.player.design.BocchiThemeId
import com.bocchi.player.design.BocchiTokens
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
    /**
     * The page's own gradient, when a look paints one behind everything.
     *
     * Null is the app as it has always been: one flat page colour. A look that
     * sets it paints these stops edge to edge under the page, in the same
     * direction the accent gradient above is drawn, and the flat colour stays
     * as the fallback behind anything that is not covered.
     */
    val backgroundGradient: List<Color>? = null,
    /**
     * The five sizes a look can set for itself, in roles the app already draws.
     * Null is the app's own scale, which is what every look before his sets, so
     * a look that says nothing here draws exactly what it drew before.
     */
    val typeScale: LookTypeScaleSpec? = null,
    /** Whether the bar sets labels under its glyphs; null leaves the setting in charge. */
    val tabLabels: Boolean? = null,
    /** Whether the bar carries the look's own five destinations. */
    val fiveTabs: Boolean = false,
    /** Whether Home leads with a row of circular artwork above its shelves. */
    val storiesRow: Boolean = false,
    /** Whether the player sets a record behind the cover; see LocalVinylCover. */
    val vinylCover: Boolean = false,
)

/**
 * Five sizes a look can set, each landing on the role the app already uses for
 * that job: [titleSize] on the page's big heading, [sectionLabelSize] on the
 * small overline above a group, [bodySize] on running text, [captionSize] on a
 * row's metadata line, and [cardLabelSize] on the smallest labels in the app.
 *
 * Only the values a look gives are used; line heights are the app's own, because
 * a scale that changed them would change how tall every row is.
 */
class LookTypeScaleSpec(
    val titleSize: TextUnit,
    val titleWeight: FontWeight,
    val sectionLabelSize: TextUnit,
    val sectionLabelTracking: TextUnit,
    val bodySize: TextUnit,
    val captionSize: TextUnit,
    val captionWeight: FontWeight,
    val cardLabelSize: TextUnit,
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
        fiveTabs = true,
        storiesRow = true,
        vinylCover = true,
    )

    AppTheme.CYBERPUNK -> tokenLook(AppTheme.CYBERPUNK)
    AppTheme.MONOCHROME -> tokenLook(AppTheme.MONOCHROME)
    AppTheme.AURORA -> tokenLook(AppTheme.AURORA)
    AppTheme.RETRO_ANALOG -> tokenLook(AppTheme.RETRO_ANALOG)
    AppTheme.AMOLED_NEON -> tokenLook(AppTheme.AMOLED_NEON)
    AppTheme.DREAMY_PASTEL -> tokenLook(AppTheme.DREAMY_PASTEL)
    AppTheme.EDITORIAL -> tokenLook(AppTheme.EDITORIAL)
    AppTheme.LIQUID_GLASS -> tokenLook(AppTheme.LIQUID_GLASS)
}

/**
 * His palette for a look, or null for the app's own four.
 *
 * The eight come from design/BocchiTokens.kt, which he wrote. Every colour is
 * his, including the divider, which is the app's [LookSurfaces.outline].
 */
fun AppTheme.bocchiPalette(): BocchiPalette? = when (this) {
    AppTheme.CYBERPUNK -> BocchiTokens.palette(BocchiThemeId.Cyberpunk)
    AppTheme.MONOCHROME -> BocchiTokens.palette(BocchiThemeId.Monochrome)
    AppTheme.AURORA -> BocchiTokens.palette(BocchiThemeId.Aurora)
    AppTheme.RETRO_ANALOG -> BocchiTokens.palette(BocchiThemeId.RetroAnalog)
    AppTheme.AMOLED_NEON -> BocchiTokens.palette(BocchiThemeId.AmoledNeon)
    AppTheme.DREAMY_PASTEL -> BocchiTokens.palette(BocchiThemeId.DreamyPastel)
    AppTheme.EDITORIAL -> BocchiTokens.palette(BocchiThemeId.Editorial)
    AppTheme.LIQUID_GLASS -> BocchiTokens.palette(BocchiThemeId.LiquidGlass)
    else -> null
}

/**
 * One of his looks, built from his palette and nothing else.
 *
 * Every slot the app has that his file fills is filled from it: the page, the
 * card, the raised card, both text colours, the hairline, the accent, the
 * gradient, the card radius, and the weight his type scale gives a title. The
 * two light looks pin light and the six dark ones pin dark, which is his own
 * isDark flag rather than a guess at which mode suits them.
 */
private fun tokenLook(theme: AppTheme): ThemeLook {
    val palette = requireNotNull(theme.bocchiPalette()) { "no palette for $theme" }
    val surfaces = LookSurfaces(
        background = palette.background,
        surface = palette.surface,
        surfaceVariant = palette.surfaceElevated,
        onBackground = palette.onBackground,
        onSurface = palette.onBackground,
        onSurfaceVariant = palette.onBackgroundSecondary,
        outline = palette.divider,
    )
    val dark = palette.id.isDark
    return ThemeLook(
        theme = theme,
        dark = dark,
        lightSurfaces = surfaces.takeIf { !dark },
        darkSurfaces = surfaces.takeIf { dark },
        accent = palette.accent,
        accentGradient = listOf(palette.gradientStart, palette.gradientEnd),
        // His page gradient, which is what his themes are drawn as. Same two
        // stops as the accent gradient, because his file gives one gradient.
        backgroundGradient = listOf(palette.gradientStart, palette.gradientEnd),
        // His type scale, read from his own file where it holds the value and
        // from his spec table where it does not: the Kotlin carries the sizes
        // and the title weight, the table carries the caption's 500 and the
        // card label's 600.
        typeScale = LookTypeScaleSpec(
            titleSize = BocchiTokens.titleSize,
            titleWeight = FontWeight(BocchiTokens.titleWeight),
            sectionLabelSize = BocchiTokens.sectionLabelSize,
            sectionLabelTracking = BocchiTokens.sectionLabelTracking,
            bodySize = BocchiTokens.bodySize,
            captionSize = BocchiTokens.captionSize,
            captionWeight = FontWeight(500),
            cardLabelSize = BocchiTokens.themeCardLabelSize,
        ),
        cardRadius = BocchiTokens.cardRadius,
        sectionLabelCaps = true,
        headingWeight = FontWeight.W700,
        playerTheme = PlayerTheme.DEFAULT,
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
