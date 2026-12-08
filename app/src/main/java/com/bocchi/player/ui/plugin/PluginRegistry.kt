package com.bocchi.player.ui.plugin

import com.bocchi.player.R

/**
 * The plugins this build contains, by id, slot by slot.
 *
 * A plugin is a class in this APK and nothing else. There is no folder to drop
 * one in, no download, no dex loading and no reflection: the lists below are the
 * whole catalogue, which is what makes a plugin safe to let a setting pick, and
 * what the Plugins store says in one line at the top. New plugins arrive with an
 * app update, never from the network.
 */
object PluginRegistry {
    /** Everything that can draw the progress row, in the order the store lists it. */
    val progress: List<ProgressPlugin> = listOf(
        NyanProgressPlugin,
        SpectrumProgressPlugin,
        TapeProgressPlugin,
        BlocksProgressPlugin,
        PulseProgressPlugin,
        RibbonProgressPlugin,
        CometProgressPlugin,
        DotsProgressPlugin,
        TicksProgressPlugin,
    )

    /** Everything that can draw the player's backdrop, in store order. */
    val backdrop: List<BackdropPlugin> = listOf(
        CoverBackdropPlugin,
    )

    /** The progress plugin with [id], or null — which means the app's own bar. */
    fun progressById(id: String?): ProgressPlugin? =
        if (id == null) null else progress.firstOrNull { it.id == id }

    /** The backdrop plugin with [id], or null — which means the app's own backdrop. */
    fun backdropById(id: String?): BackdropPlugin? =
        if (id == null) null else backdrop.firstOrNull { it.id == id }

    /** The name Settings shows for [id]; the app's own bar when there is none. */
    fun progressLabelRes(id: String?): Int =
        progressById(id)?.labelRes ?: R.string.plugin_progress_default
}
