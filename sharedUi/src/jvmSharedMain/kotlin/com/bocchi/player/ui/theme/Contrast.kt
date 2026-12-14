package com.bocchi.player.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color

/*
 * Readability, derived from the surface rather than trusted from the palette.
 *
 * This lived in the app module until the now-playing screen needed it: the player
 * draws its accent from the artwork, and an artwork colour has to be corrected
 * against the surface it sits on before it can be a button or a progress line.
 * The app module can see sharedUi, not the other way round, so it lives here now
 * and the app imports nothing - the package name is the same in both modules.
 */

/** Perceived lightness, 0 for black and 1 for white, as WCAG defines it. */
fun Color.lightness(): Float {
    fun c(u: Float): Float =
        if (u <= 0.03928f) u / 12.92f else Math.pow(((u + 0.055) / 1.055).toDouble(), 2.4).toFloat()
    return 0.2126f * c(red) + 0.7152f * c(green) + 0.0722f * c(blue)
}

fun contrastOf(a: Color, b: Color): Float {
    val la = a.lightness()
    val lb = b.lightness()
    val hi = if (la > lb) la else lb
    val lo = if (la > lb) lb else la
    return (hi + 0.05f) / (lo + 0.05f)
}

/** The ink a surface asks for: near-black on a light one, near-white on a dark one. */
fun inkFor(surface: Color): Color =
    if (surface.lightness() > 0.42f) Color(0xFF111111) else Color(0xFFF6F6F3)

/** [inkFor] pulled a quarter of the way back toward the surface, for muted text. */
fun mutedInkFor(surface: Color): Color {
    val ink = inkFor(surface)
    return Color(
        red = ink.red * 0.75f + surface.red * 0.25f,
        green = ink.green * 0.75f + surface.green * 0.25f,
        blue = ink.blue * 0.75f + surface.blue * 0.25f,
        alpha = 1f,
    )
}

fun blend(a: Color, b: Color, t: Float): Color = Color(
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
fun readableInk(preferred: Color, min: Float, surfaces: List<Color>): Color {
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
fun legibleAccent(accent: Color, min: Float, surfaces: List<Color>): Color {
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
