package com.bocchi.player.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/*
 * What the current look asks of the screens: how round a card is, whether a
 * section label is set in spaced capitals, and how a section heading is sized
 * and weighted. Provided once at the root by the theme, read where it matters,
 * so a look reaches the shared screens without any of them knowing its name.
 */

/** The radius every card draws with. */
val LocalCardRadius = staticCompositionLocalOf { 20.dp }

/** Section labels in spaced capitals rather than sentence case. */
val LocalSectionLabelCaps = staticCompositionLocalOf { true }

/** Multiplies a section heading's size. */
val LocalHeadingScale = staticCompositionLocalOf { 1f }

val LocalHeadingWeight = staticCompositionLocalOf { FontWeight.SemiBold }

/**
 * Letter spacing on a section heading, in sp. Zero is the app's own type;
 * a positive value opens a dark, crisp look up and a negative one tightens a
 * warm one. Never applied to Arabic: tracking breaks the joins between its
 * letters, so the theme sets it to zero wherever the words are Arabic and the
 * heading composable reads that as "leave it alone".
 */
val LocalHeadingTracking = staticCompositionLocalOf { 0f }

/** The value [LocalBarCorner] holds when the bar should be a full pill. */
val BarPill = 999.dp

/**
 * How round the bar's own corners are. [BarPill] means the full pill the bar
 * ships as, so a look that does not ask for anything else keeps it.
 */
val LocalBarCorner = staticCompositionLocalOf { BarPill }

/** The shape an album cover is cut to in lists. Rounded follows the card radius. */
val LocalArtShape = staticCompositionLocalOf<Shape> { RoundedCornerShape(12.dp) }

/** Whether the tab bar shows its labels under the glyphs. */
val LocalTabLabels = staticCompositionLocalOf { true }

/**
 * Whether the bar carries his five destinations - Home, Search, Discover,
 * Library, Profile - or the app's own four, Home, Explore, Radio and Library.
 *
 * The five are the look's, not the app's: a listener who has not chosen that
 * look keeps the bar the app shipped with, which is the promise his spec makes -
 * the old app stays the default and the new one is chosen.
 */
val LocalFiveTabs = staticCompositionLocalOf { false }

/** A thicker progress bar, for the scrubber and the mini player's line. */
val LocalThickProgress = staticCompositionLocalOf { false }

/**
 * Whether Home opens with a row of circular artwork - the listener's own top
 * artists, drawn the way a social feed opens - above its shelves.
 *
 * False is the app's own order and draws nothing new, so a look that does not
 * ask for the row leaves Home exactly as it was.
 */
val LocalStoriesRow = staticCompositionLocalOf { false }

/**
 * Whether a browse page leads with one full-width tile over its grid, the way an
 * editorial page does, instead of going straight into equal cards.
 *
 * The same look decision as [LocalStoriesRow]: a look that lays pages out as a
 * feed asks for both, and every other look gets the pages it already had.
 */
val LocalEditorialGrid = staticCompositionLocalOf { false }

/**
 * Whether Search opens on a field of tiles - the page's moods and genres, edge
 * to edge - instead of the app's empty message.
 *
 * The same look decision as [LocalStoriesRow]: a look that lays its pages out as
 * a feed asks for the stories row, the editorial browse page and this grid
 * together. Every other look gets the Search page it already had.
 */
val LocalSearchTiles = staticCompositionLocalOf { false }

/**
 * Whether Library opens on his page: the shelves as chips, and the chosen shelf
 * as a vertical list of rows, instead of the count tiles and the sideways
 * shelves.
 *
 * The same look decision as [LocalStoriesRow], and every other look gets the
 * Library page it already had.
 */
val LocalLibraryFeed = staticCompositionLocalOf { false }

/**
 * Whether the player puts his record behind the cover: the disc the Home feed's
 * post already draws, at the sleeve's own size and turning under it, and the
 * same disc at the mini player's scale.
 *
 * The same look decision as [LocalStoriesRow], and every other look keeps the
 * player it already had.
 */
val LocalVinylCover = staticCompositionLocalOf { false }
