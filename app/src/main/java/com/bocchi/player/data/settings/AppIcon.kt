package com.bocchi.player.data.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.bocchi.player.R

/**
 * The home-screen icons the user can choose between in Settings.
 *
 * Each one is an `<activity-alias>` in the manifest carrying the launcher intent
 * filter, all pointing at the same MainActivity. Exactly one is enabled at a
 * time, so the app still has one icon, one task and one back stack; switching
 * only changes which alias the launcher lists.
 *
 * The art is the same mark in every variant. Only the tile colour changes, and
 * with it the colour the waves are drawn in, so the contrast stays readable:
 * white on coral, ink on the pale tiles, coral on ink and on white.
 */
enum class AppIcon(
    val alias: String,
    @param:DrawableRes val markRes: Int,
    @param:ColorRes val tileRes: Int,
    @param:StringRes val labelRes: Int,
) {
    CORAL("LauncherCoral", R.drawable.ic_bocchi_mark_white, R.color.ic_launcher_coral, R.string.app_icon_coral),
    VIOLET("LauncherViolet", R.drawable.ic_bocchi_mark_ink, R.color.ic_launcher_violet, R.string.app_icon_violet),
    CYAN("LauncherCyan", R.drawable.ic_bocchi_mark_ink, R.color.ic_launcher_cyan, R.string.app_icon_cyan),
    GREEN("LauncherGreen", R.drawable.ic_bocchi_mark_ink, R.color.ic_launcher_green, R.string.app_icon_green),
    INK("LauncherInk", R.drawable.ic_bocchi_mark_coral, R.color.ic_launcher_ink, R.string.app_icon_ink),
    LIGHT("LauncherLight", R.drawable.ic_bocchi_mark_coral, R.color.ic_launcher_light, R.string.app_icon_light),

    /**
     * The seasonal one: the same mark wearing a santa hat, on a night-green tile.
     * Its own variant, so the normal icon is one line away when the season ends.
     * Restored from v1.0.23, where the art and the alias both existed and the
     * port carried the art over without the alias that makes it reachable.
     */
    CHRISTMAS("LauncherChristmas", R.drawable.ic_bocchi_mark_christmas, R.color.ic_launcher_christmas, R.string.app_icon_christmas),

    /**
     * Somebody else's picture, kept as a choice: the Nyan Cat sprite on its own
     * starry sky. [tileRes] is that sky, so the preview tile and the art have no
     * seam. Also restored from v1.0.23.
     */
    NYAN("LauncherNyan", R.mipmap.ic_launcher_nyan, R.color.ic_launcher_nyan_sky, R.string.app_icon_nyan),

    /**
     * The mark in white on the warm gradient tile: the same waves as every other
     * entry, only the tile changes, so it reads as this app in another skin rather
     * than as a second app. The tile is a drawable, not a colour, because the look
     * it borrows is a gradient; [tileRes] is the flat middle of it, which the
     * picker paints under the preview and the icon covers.
     *
     * The mark is [R.drawable.ic_bocchi_mark_white] - the same file the coral,
     * ink, cyan, green, violet and light tiles draw - so its weight cannot drift
     * away from theirs.
     */
    INSTAGRAM("LauncherInstagram", R.drawable.ic_bocchi_mark_white, R.color.ic_launcher_instagram, R.string.app_icon_instagram);

    private fun component(context: Context) =
        ComponentName(context.packageName, "${context.packageName}.$alias")

    /**
     * The icon the launcher draws for this alias, straight from the package
     * manager.
     *
     * Every one of these is an adaptive icon, which is XML rather than a picture:
     * an image loader handed one refuses it, and that refusal is what took the
     * Settings screen down on a real device. The package manager inflates it the
     * way the launcher does and hands back a Drawable with its layers resolved,
     * so the preview is the alias's own icon for every variant, including any
     * variant added after this one.
     *
     * Null if the component cannot be resolved, which the caller covers by
     * drawing the mark over the tile colour instead.
     */
    fun launcherIcon(context: Context): Drawable? = runCatching {
        context.packageManager.getActivityIcon(component(context))
    }.getOrNull()

    companion object {
        /**
         * The alias the package manager has enabled. This, not the preference, is
         * the truth: the enabled component is what the launcher draws, and it
         * survives an app update on its own. The preference only mirrors it so
         * the settings row can show which one is on without asking the package
         * manager on every frame.
         */
        fun current(context: Context): AppIcon {
            val pm = context.packageManager
            return entries.firstOrNull {
                pm.getComponentEnabledSetting(it.component(context)) ==
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } ?: CORAL
        }

        /**
         * Enables [icon] before disabling the others, so there is never a moment
         * with no launcher entry at all.
         *
         * DONT_KILL_APP because this is switched from a settings screen the user
         * is standing in, and killing the process there would throw away the
         * sheet they are looking at. Some launchers rebuild their own list when
         * an alias flips and drop the icon for a moment while they do it; that is
         * the launcher's doing, not something this call can prevent, which is why
         * Settings says so in one line before anyone taps.
         */
        fun apply(context: Context, icon: AppIcon) {
            val pm = context.packageManager
            pm.setComponentEnabledSetting(
                icon.component(context),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
            entries.forEach { other ->
                if (other != icon) {
                    pm.setComponentEnabledSetting(
                        other.component(context),
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP,
                    )
                }
            }
        }
    }
}
