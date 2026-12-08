package com.bocchi.player.ui.plugin

import com.bocchi.player.R
import com.bocchi.player.ui.plugin.ProgressPlugin

/**
 * The plugins this build contains, by id.
 *
 * A plugin is a class in this APK and nothing else. There is no folder to drop
 * one in, no download, no dex loading and no reflection: the list below is the
 * whole catalogue, which is what makes a plugin safe to let a setting pick. A
 * future manifest can decide which of these are offered, but it can only ever
 * choose from what was compiled in.
 */
object PluginRegistry {
    /** Everything that can draw the progress row, in the order Settings lists it. */
    val progress: List<ProgressPlugin> = listOf(
        NyanProgressPlugin,
        SpectrumProgressPlugin,
        TapeProgressPlugin,
    )

    /** The plugin with [id], or null — which means the app's own bar. */
    fun progressById(id: String?): ProgressPlugin? =
        if (id == null) null else progress.firstOrNull { it.id == id }

    /** The name Settings shows for [id]; the app's own bar when there is none. */
    fun progressLabelRes(id: String?): Int =
        progressById(id)?.labelRes ?: R.string.plugin_progress_default
}
