package com.bocchi.player

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable

/**
 * Non-inline section hosts for [BocchiApp]'s largest inline UI blocks.
 *
 * `Box`/`Row`/`Column` are inline, so everything written directly inside them
 * lands in `BocchiApp`'s own bytecode — and after the Kotlin 2.4 upgrade that
 * method crossed the JVM's 64 KB method-size limit
 * (`MethodTooLargeException: BocchiApp`, CI run 146). Passing each block as a
 * lambda to one of these hosts moves its bytecode into the lambda's own
 * method, the same trick [Isolated] already uses in MainActivity, while the
 * [BoxScope] receiver keeps `Modifier.align(...)` working exactly as before.
 * Composition order is unchanged, so back-handler precedence and draw order
 * are preserved; each section also gets its own recompose scope.
 *
 * Kept in their own file, like UnifiedPlaylistPicker, so the split is visible
 * rather than buried at the bottom of MainActivity.
 */

/** The frosted top bar and its fade scrim over the page. */
@Composable
internal fun BoxScope.BocchiTopChromeSection(content: @Composable BoxScope.() -> Unit) = content()

/** The floating mini-player / tab bars and their tap guard. */
@Composable
internal fun BoxScope.BocchiFloatingBarsSection(content: @Composable BoxScope.() -> Unit) = content()

/** The Now Playing sheet, raised over the page. */
@Composable
internal fun BoxScope.BocchiPlayerSheetSection(content: @Composable BoxScope.() -> Unit) = content()

/** Replay stories/share and the playlist-picker sheets. */
@Composable
internal fun BoxScope.BocchiReplayAndPickersSection(content: @Composable BoxScope.() -> Unit) = content()

/** The album/playlist long-press menu and its frames. */
@Composable
internal fun BoxScope.BocchiBrowseMenuSection(content: @Composable BoxScope.() -> Unit) = content()

/** Welcome, sign-in WebView, update dialog and the settings editors. */
@Composable
internal fun BoxScope.BocchiWelcomeAndEditorsSection(content: @Composable BoxScope.() -> Unit) = content()

/** Upload conflicts, login sheets, source alerts and the volume HUD. */
@Composable
internal fun BoxScope.BocchiAlertsAndLoginsSection(content: @Composable BoxScope.() -> Unit) = content()
