package com.bocchi.player.data.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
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
     * Its own variant, so the normal icon is one line away when the season ends —
     * delete this entry (and the .LauncherChristmas alias) and the app is back.
     * It is also the manifest's own default, and where a user lands if the icon
     * they had is no longer offered — see [ensureValid].
     */
    CHRISTMAS("LauncherChristmas", R.drawable.ic_bocchi_mark_christmas, R.color.ic_launcher_christmas, R.string.app_icon_christmas),

    /**
     * Somebody else's picture, kept as a choice. The art is the Nyan Cat sprite
     * on its own starry sky, not this app's mark, and it is never what a fresh
     * install ships with: it is here because the user picked it, and picking any
     * other icon leaves it behind. [tileRes] is the sky itself, so the preview
     * tile and the art have no seam.
     */
    NYAN("LauncherNyan", R.mipmap.ic_launcher_nyan, R.color.ic_launcher_nyan_sky, R.string.app_icon_nyan);

    private fun component(context: Context) = componentOf(context, alias)

    companion object {
        /**
         * Aliases that used to be entries and are not any more.
         *
         * The three shape variants (circle, ring, bare) were removed in 1.0.21
         * because at tile size all three were the Christmas mark again, so the
         * row read as four copies of one icon. Their aliases stay declared in
         * the manifest, disabled and listed nowhere, for exactly one reason: the
         * enabled alias is what puts the app on the home screen, and an update
         * that deletes that alias takes the icon away. A user cannot open
         * Settings from an icon that is gone, so the repair in [ensureValid]
         * runs on the first launch after the update instead, and until then the
         * phone keeps the icon it already had.
         */
        private val REMOVED_ALIASES = listOf(
            "LauncherShapeCircle",
            "LauncherShapeRing",
            "LauncherShapeBare",
        )

        private fun componentOf(context: Context, alias: String) =
            ComponentName(context.packageName, "${context.packageName}.$alias")

        /**
         * Whether [alias] is on, counting both a switch set at runtime and the
         * manifest's own flag.
         *
         * The difference matters: a component nobody has ever switched has no
         * runtime setting at all and reads back as
         * COMPONENT_ENABLED_STATE_DEFAULT, where the manifest decides. Reading
         * only the runtime setting is how a fresh install reported CORAL while
         * the launcher was drawing the Christmas tile, which is the manifest's
         * default.
         */
        private fun isEnabled(context: Context, alias: String): Boolean {
            val pm = context.packageManager
            val component = componentOf(context, alias)
            return when (pm.getComponentEnabledSetting(component)) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT ->
                    runCatching { pm.getActivityInfo(component, 0).enabled }.getOrDefault(false)
                else -> false
            }
        }

        /**
         * The alias the package manager has enabled. This, not the preference, is
         * the truth: the enabled component is what the launcher draws, and it
         * survives an app update on its own. The preference only mirrors it so
         * the settings row can show which one is on without asking the package
         * manager on every frame.
         */
        fun current(context: Context): AppIcon =
            entries.firstOrNull { isEnabled(context, it.alias) } ?: CORAL

        /**
         * The icon to show, and the repair that guarantees the phone has one.
         * Called once at start-up, before anything is drawn.
         *
         * Two states need repairing, and neither can be fixed from a screen the
         * user may not be able to reach: no listed alias enabled (the icon they
         * had is one this build no longer offers, or the launcher dropped the
         * entry it was drawing), and more than one enabled (two icons on the
         * home screen). Either way this ends with exactly one listed alias on and
         * every other alias, removed ones included, off.
         *
         * Where it lands: the listed alias that was already on if there is one,
         * otherwise [CHRISTMAS]. That is the closest thing to what a user of the
         * removed shapes was looking at — the same mark, the same hat — and it is
         * what a fresh install shows anyway, so nobody's icon changes meaning.
         */
        fun ensureValid(context: Context): AppIcon {
            val enabled = entries.filter { isEnabled(context, it.alias) }
            val strayRemoved = REMOVED_ALIASES.any { isEnabled(context, it) }
            // The ordinary case, and the one worth keeping free of package
            // manager writes: one listed icon on, nothing left over.
            if (enabled.size == 1 && !strayRemoved) return enabled[0]
            val target = enabled.firstOrNull() ?: CHRISTMAS
            apply(context, target)
            return target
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
            // The removed aliases are switched off too: they are declared only so
            // an update cannot take the home-screen icon away, and one of them
            // left on beside the chosen icon would put a second icon there.
            REMOVED_ALIASES.forEach { alias ->
                pm.setComponentEnabledSetting(
                    componentOf(context, alias),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }
    }
}
