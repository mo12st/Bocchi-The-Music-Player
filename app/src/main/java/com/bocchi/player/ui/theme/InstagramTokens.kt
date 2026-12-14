package com.bocchi.player.ui.theme

import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.bocchi.player.data.settings.AppTheme

/*
 * The semantic tokens.
 *
 * A component says "elevated surface", "secondary text" or "playback progress"
 * and never a hex value, so one look can repaint the whole app by answering
 * these names and nothing else. The Material scheme still carries what Material
 * components read; these are the names the app's own screens and the components
 * built for a look read, which is how a look reaches a card, a chip or a
 * progress line without any of them knowing its name.
 *
 * Text tokens are taken from the scheme rather than written here, and the scheme
 * is the one the readability pass has already corrected - see
 * [withReadableInk]. A token therefore cannot hand a screen an unreadable
 * colour, whatever surfaces a look lays down underneath it.
 */

/** The tokens one look provides. Everything a screen may ask for by role. */
class AppTokens(
    /** The page itself. */
    val background: Color,
    /** A card or a sheet sitting on the page. */
    val surface: Color,
    /** A card raised over another card: a menu, a dialog, a sheet. */
    val elevatedSurface: Color,
    /** Body and title text. */
    val primaryText: Color,
    /** Metadata, captions and the quieter half of a row. */
    val secondaryText: Color,
    /** The hairline between two rows, and the border of a card. */
    val divider: Color,
    /** The one identity colour. */
    val accent: Color,
    /** The identity as more than one colour, for a bar, a ring or a selected state. */
    val gradient: List<Color>,
    /** What a chosen item is drawn in. */
    val selected: Color,
    /** What a control that cannot be used is drawn in. */
    val disabled: Color,
    /** The played part of a progress line, and the mark on a playing row. */
    val progress: Color,
) {
    /** [gradient] laid left to right, for a bar or a border. */
    fun gradientBrush(): Brush = Brush.horizontalGradient(gradient)
}

/** The tokens in scope. Null outside [BocchiTheme], and in previews that do not install it. */
val LocalAppTokens = staticCompositionLocalOf<AppTokens?> { null }

/**
 * The page's gradient, when the look paints one. Null everywhere else, and a
 * page that finds null draws the flat background it has always drawn.
 */
val LocalPageGradient = staticCompositionLocalOf<List<Color>?> { null }

/**
 * Which mode the look resolved to, after its own preference and the phone's
 * setting have been weighed. A look that answers for both modes needs it to know
 * which set of surfaces it is drawing, and the settings preview needs it to show
 * the card the user would actually get.
 */
val LocalLookDark = staticCompositionLocalOf { false }

/** Instagram's identity gradient: purple, magenta, pink, orange, gold. */
val InstagramGradient = listOf(
    Color(0xFF833AB4),
    Color(0xFFC13584),
    Color(0xFFE1306C),
    Color(0xFFF56040),
    Color(0xFFFCAF45),
)

/**
 * Instagram in the dark: a near-black page, charcoal cards a step above it, white
 * text, muted grey metadata and one hairline. Nothing is pure black, so a card
 * reads as a surface rather than as a hole, and nothing is lifted far enough to
 * glow.
 */
internal val InstagramDarkSurfaces = LookSurfaces(
    background = Color(0xFF0A0A0B),
    surface = Color(0xFF121214),
    surfaceVariant = Color(0xFF1C1C1F),
    onBackground = Color(0xFFFFFFFF),
    onSurface = Color(0xFFFFFFFF),
    onSurfaceVariant = Color(0xFFA8A8A8),
    outline = Color(0xFF262626),
)

/**
 * Instagram in the light: a white page, soft neutral cards, black text and grey
 * metadata. The page stays white and the card goes a shade off it, which is the
 * reverse of the dark set and the reason a look needs one of each.
 */
internal val InstagramLightSurfaces = LookSurfaces(
    background = Color(0xFFFFFFFF),
    surface = Color(0xFFFAFAFA),
    surfaceVariant = Color(0xFFF0F0F0),
    onBackground = Color(0xFF000000),
    onSurface = Color(0xFF000000),
    onSurfaceVariant = Color(0xFF737373),
    outline = Color(0xFFDBDBDB),
)

/**
 * The tokens for [theme] in [dark], over the already-corrected [scheme].
 *
 * A look that brings its own surfaces brings its own page, cards and hairlines;
 * everything else - text, accent, selection, progress - comes from the scheme,
 * so the contrast guarantees the theme makes are the guarantees these tokens
 * carry.
 */
fun tokensFor(theme: AppTheme, scheme: ColorScheme, dark: Boolean): AppTokens = when (theme) {
    AppTheme.INSTAGRAM -> {
        val surfaces = if (dark) InstagramDarkSurfaces else InstagramLightSurfaces
        AppTokens(
            background = surfaces.background,
            surface = surfaces.surface,
            elevatedSurface = surfaces.surfaceVariant,
            primaryText = scheme.onBackground,
            secondaryText = scheme.onSurfaceVariant,
            divider = surfaces.outline,
            accent = scheme.primary,
            gradient = InstagramGradient,
            selected = scheme.primary,
            disabled = scheme.onSurface.copy(alpha = 0.38f),
            progress = scheme.primary,
        )
    }
    // His eight, from the same palette the look is built from, so a component
    // written against the tokens draws his gradient and his accent rather than
    // the scheme's.
    AppTheme.CYBERPUNK,
    AppTheme.MONOCHROME,
    AppTheme.AURORA,
    AppTheme.RETRO_ANALOG,
    AppTheme.AMOLED_NEON,
    AppTheme.DREAMY_PASTEL,
    AppTheme.EDITORIAL,
    AppTheme.LIQUID_GLASS -> {
        val p = requireNotNull(theme.bocchiPalette())
        AppTokens(
            background = p.background,
            surface = p.surface,
            elevatedSurface = p.surfaceElevated,
            primaryText = p.onBackground,
            secondaryText = p.onBackgroundSecondary,
            divider = p.divider,
            accent = p.accent,
            gradient = listOf(p.gradientStart, p.gradientEnd),
            selected = p.accent,
            disabled = p.onBackground.copy(alpha = 0.38f),
            progress = p.accent,
        )
    }
    // Every other look draws what the colour theme and the scheme already say.
    // The gradient is the scheme's own three accents, so a component written
    // against the tokens looks at home under any of them.
    else -> AppTokens(
        background = scheme.background,
        surface = scheme.surface,
        elevatedSurface = scheme.surfaceVariant,
        primaryText = scheme.onBackground,
        secondaryText = scheme.onSurfaceVariant,
        divider = scheme.outlineVariant,
        accent = scheme.primary,
        gradient = listOf(scheme.primary, scheme.secondary, scheme.tertiary),
        selected = scheme.primary,
        disabled = scheme.onSurface.copy(alpha = 0.38f),
        progress = scheme.primary,
    )
}

/**
 * The tokens in scope, with a fallback built from the current scheme for the
 * previews and tests that draw outside [BocchiTheme].
 */
@Composable
fun appTokens(): AppTokens {
    val scheme = MaterialTheme.colorScheme
    val fallback = remember(scheme) {
        tokensFor(AppTheme.CLASSIC, scheme, scheme.background.luminance() < 0.5f)
    }
    return LocalAppTokens.current ?: fallback
}
/** The one section-header style, so a heading reads the same on every page. */
val InstagramSectionHeader: TextStyle
    @Composable get() = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)

