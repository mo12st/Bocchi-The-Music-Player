package com.bocchi.player.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bocchi.player.R
import com.bocchi.player.data.settings.AppSettings
import com.bocchi.player.ui.components.IosSwitch
import com.bocchi.player.ui.plugin.PluginRegistry
import com.bocchi.player.ui.plugin.ProgressPlugin
import com.bocchi.player.ui.plugin.ProgressState

/**
 * The height of the row a plugin draws in, the same one the player gives it —
 * keep it in step with PLUGIN_TRACK_HEIGHT in sharedUi's ProgressPlugin.kt, which
 * is internal to that module and so cannot be read from here.
 */
private val PREVIEW_ROW_HEIGHT = 18.dp

/**
 * Settings → Plugins, a page of its own.
 *
 * The bar holds one plugin at a time, so the switches here are exclusive and
 * the app's own bar is a card of its own rather than a switch labelled "off":
 * with nothing on, that is what comes back, and the page says so instead of
 * leaving an empty row unexplained.
 *
 * Everything listed is compiled into this build. There is no folder to drop a
 * plugin in and nothing is fetched: the list is [PluginRegistry], and a plugin
 * is a class in this APK behind [ProgressPlugin].
 */
@Composable
fun PluginsScreen(contentPadding: PaddingValues, modifier: Modifier = Modifier) {
    val activeId by AppSettings.progressPlugin.collectAsStateWithLifecycle()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding),
    ) {
        SettingsPageTitle(stringResource(R.string.plugins_page_title))
        Text(
            text = stringResource(R.string.plugins_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp),
        )
        SettingsGroup(header = stringResource(R.string.plugins_progress_header)) {
            PluginCard(
                plugin = null,
                active = activeId == null,
                onCheckedChange = { on -> if (on) AppSettings.setProgressPlugin(null) },
            )
            PluginRegistry.progress.forEach { plugin ->
                RowDivider()
                PluginCard(
                    plugin = plugin,
                    active = activeId == plugin.id,
                    onCheckedChange = { on ->
                        AppSettings.setProgressPlugin(if (on) plugin.id else null)
                    },
                )
            }
        }
        Text(
            text = stringResource(R.string.plugins_one_at_a_time),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp),
        )
        Text(
            text = stringResource(R.string.plugins_none_note),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
        )
    }
}

/**
 * One plugin: what it looks like on the bar, its name, what it draws, and the
 * one thing it does besides - which, for every plugin in this build, is nothing,
 * said out loud rather than left to guess.
 *
 * [plugin] null is the app's own bar, which has no plugin behind it.
 */
@Composable
private fun PluginCard(
    plugin: ProgressPlugin?,
    active: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        PluginPreview(plugin = plugin, running = active)
        SettingsRow(
            title = if (plugin == null) {
                stringResource(R.string.plugin_progress_default)
            } else {
                stringResource(plugin.labelRes)
            },
            subtitle = if (plugin == null) {
                stringResource(R.string.plugins_default_desc)
            } else {
                stringResource(plugin.descriptionRes)
            },
            trailing = { IosSwitch(checked = active, onCheckedChange = onCheckedChange) },
        )
        Text(
            text = if (plugin == null) {
                stringResource(R.string.plugins_default_note)
            } else {
                stringResource(plugin.noteRes)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
        )
    }
}

/**
 * The row as the plugin draws it, on the surface colour the player uses.
 *
 * The running preview loops the playhead from 0 to 1 on its own and tells the
 * plugin the track is playing, so a preview keeps moving whatever the player is
 * doing: a dead preview reads as a broken plugin, which is the opposite of what
 * this page is for. The still ones sit at 42%, far enough in to show the trail,
 * the tape and the bars as they are mid-track.
 */
@Composable
private fun PluginPreview(plugin: ProgressPlugin?, running: Boolean) {
    val fraction = if (running) {
        val transition = rememberInfiniteTransition(label = "pluginPreview")
        val f by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 7000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "pluginPreviewFraction",
        )
        f
    } else {
        0.42f
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val row = Modifier
            .fillMaxWidth()
            .height(PREVIEW_ROW_HEIGHT)
        if (plugin == null) {
            DefaultBarPreview(fraction, row)
        } else {
            plugin.Track(
                state = ProgressState(
                    fraction = fraction,
                    playing = running,
                    durationMs = 200_000L,
                ),
                modifier = row,
            )
        }
    }
}

/** The app's own bar, drawn the way the player draws it with no plugin on. */
@Composable
private fun DefaultBarPreview(fraction: Float, modifier: Modifier) {
    val played = MaterialTheme.colorScheme.primary
    val ahead = MaterialTheme.colorScheme.outline
    Canvas(modifier) {
        val h = size.height
        if (h <= 0f || size.width <= 0f) return@Canvas
        val thickness = h * 0.22f
        val y = (h - thickness) / 2f
        val corner = CornerRadius(thickness / 2f, thickness / 2f)
        drawRoundRect(
            color = ahead.copy(alpha = 0.45f),
            topLeft = Offset(0f, y),
            size = Size(size.width, thickness),
            cornerRadius = corner,
        )
        val head = size.width * fraction.coerceIn(0f, 1f)
        if (head > 0f) {
            drawRoundRect(
                color = played,
                topLeft = Offset(0f, y),
                size = Size(head, thickness),
                cornerRadius = corner,
            )
            drawCircle(played, radius = thickness * 0.95f, center = Offset(head, h / 2f))
        }
    }
}
