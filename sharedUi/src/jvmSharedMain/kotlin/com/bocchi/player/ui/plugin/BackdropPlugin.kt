package com.bocchi.player.ui.plugin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * A component the app already contains that draws the player's backdrop.
 *
 * The second plugin slot, and the same bargain as [ProgressPlugin]: a plugin is a
 * class in this APK behind this interface, the app ships the implementations, and
 * nothing is loaded from outside the build. A backdrop plugin is handed the
 * track and where its cover can be found, and draws inside the box it is given;
 * it is never given the player, the session or the disk.
 *
 * When one is on it replaces the player's own backdrop rather than drawing over
 * it, which is what "on" means in every other slot too. With none on, the app's
 * own mesh, blurred cover and glass are exactly as they were.
 */
interface BackdropPlugin {
    /** Stable id, and the value settings stores. */
    val id: String

    /** The plugin's name, as the store shows it. */
    val labelRes: Int

    /** One line on what it draws, for the store. */
    val descriptionRes: Int

    /** One line on what it does besides drawing, which today is nothing. */
    val noteRes: Int

    /**
     * Draws the backdrop.
     *
     * [trackKey] is the track's identity, for anything that should restart on a
     * new song rather than carry on. [imageUrl] is where the current cover can be
     * loaded from, or null when there is no cover: a plugin must draw something
     * sensible without it rather than leave the player black.
     */
    @Composable
    fun Draw(trackKey: String, imageUrl: String?, modifier: Modifier)
}

/** The backdrop plugin the user picked, or null for the app's own backdrop. */
val LocalBackdropPlugin = staticCompositionLocalOf<BackdropPlugin?> { null }
