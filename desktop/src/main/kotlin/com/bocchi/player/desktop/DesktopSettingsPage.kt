package com.bocchi.player.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bocchi.player.data.settings.LibrarySort
import java.io.File
import java.util.prefs.Preferences
import javax.swing.JFileChooser

/**
 * The desktop's settings page, in the phone's row shape.
 *
 * Only rows that do something are here. Every one of them is backed by a
 * preference key that already exists in `AppSettings` on the phone - the folder
 * is the desktop's own, since a computer has no download directory to inherit -
 * and every one of them changes the app the moment it is touched. Rows for
 * features the desktop does not have yet (equalizer, scrobbling, accounts,
 * plugins) are absent rather than present and inert.
 */
@Composable
fun DesktopSettingsPage(
    folder: String,
    onFolder: (String) -> Unit,
    sort: LibrarySort,
    onSort: (LibrarySort) -> Unit,
    startVolume: Float,
    onStartVolume: (Float) -> Unit,
    eqGains: FloatArray,
    onEqGains: (FloatArray) -> Unit,
    eqPreset: EqPreset,
    onEqPreset: (EqPreset) -> Unit,
    eightD: Boolean,
    onEightD: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(PaddingValues(start = 40.dp, end = 40.dp, top = 8.dp, bottom = 32.dp)),
    ) {
        Section(DesktopStrings.library)

        SettingRow(
            title = DesktopStrings.local_music_folder,
            subtitle = folder,
            action = DesktopStrings.change,
            onAction = {
                pickFolder(folder)?.let(onFolder)
            },
        )

        SettingRow(
            title = DesktopStrings.sort_music,
            subtitle = "",
            control = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SortChip(DesktopStrings.sort_default, sort == LibrarySort.DEFAULT) { onSort(LibrarySort.DEFAULT) }
                    SortChip(DesktopStrings.sort_compact_title_asc, sort == LibrarySort.TITLE_ASC) { onSort(LibrarySort.TITLE_ASC) }
                    SortChip(DesktopStrings.sort_compact_title_desc, sort == LibrarySort.TITLE_DESC) { onSort(LibrarySort.TITLE_DESC) }
                }
            },
        )

        // No row here for the level the player starts at: the app has no string
        // for it, and a label invented in this module is not one of his.
        Section(DesktopStrings.equalizer)

        Row(
            Modifier.fillMaxWidth().padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EqPreset.entries.forEach { preset ->
                SortChip(DesktopStrings[preset.labelKey], preset == eqPreset) { onEqPreset(preset) }
            }
        }

        // Ten bands side by side, as an equalizer is drawn: each a vertical
        // slider with its gain above and its frequency below, all of them in
        // one view at the smallest window the app opens at.
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            DspChain(44_100f).centres.forEachIndexed { index, hz ->
                BandColumn(
                    label = if (hz >= 1_000f) "${(hz / 1_000f).toInt()}k" else "${hz.toInt()}",
                    gainDb = eqGains.getOrElse(index) { 0f },
                    onChange = { value ->
                        val next = eqGains.copyOf()
                        next[index] = value
                        onEqGains(next)
                    },
                )
            }
        }

        SettingRow(
            title = DesktopStrings.eight_d_title,
            subtitle = DesktopStrings.eight_d_subtitle,
            control = {
                androidx.compose.material3.Switch(
                    checked = eightD,
                    onCheckedChange = onEightD,
                )
            },
        )
    }
}

/**
 * One band: its gain above, a fader either side of flat, its frequency below.
 *
 * Drawn rather than rotated out of a horizontal slider: a rotated slider keeps
 * its own layout box and its thumb lands in the wrong place, and a fader is a
 * line, a fill from the middle and a knob, which is four draw calls and drags
 * exactly where the finger is.
 */
@Composable
private fun BandColumn(label: String, gainDb: Float, onChange: (Float) -> Unit) {
    Column(Modifier.width(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            // Locale.ROOT: an Arabic default locale would print the number in
            // Arabic-Indic digits, which at this size read as punctuation.
            String.format(java.util.Locale.ROOT, "%+.0f", gainDb),
            fontSize = 11.sp,
            color = BocchiColors.OnSurface,
        )
        BandFader(gainDb, onChange)
        Text(label, fontSize = 10.sp, color = BocchiColors.OnSurfaceMuted)
    }
}

private val FaderHeight = 88.dp
private val FaderRange = 12f

@Composable
private fun BandFader(value: Float, onValueChange: (Float) -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val inset = with(density) { 8.dp.toPx() }
    fun valueAt(y: Float, heightPx: Float): Float {
        val half = (heightPx / 2f - inset).coerceAtLeast(1f)
        val frac = ((heightPx / 2f - y) / half).coerceIn(-1f, 1f)
        return frac * FaderRange
    }
    Box(
        Modifier.width(32.dp).height(FaderHeight)
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { offset -> onValueChange(valueAt(offset.y, size.height.toFloat())) },
                ) { change, _ -> onValueChange(valueAt(change.position.y, size.height.toFloat())) }
            },
    ) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val mid = size.height / 2f
            val half = (size.height / 2f - inset).coerceAtLeast(1f)
            val y = mid - (value / FaderRange).coerceIn(-1f, 1f) * half
            drawLine(
                color = BocchiColors.SurfaceHigher,
                start = androidx.compose.ui.geometry.Offset(cx, inset),
                end = androidx.compose.ui.geometry.Offset(cx, size.height - inset),
                strokeWidth = 4.dp.toPx(),
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
            )
            drawLine(
                color = BocchiColors.Accent,
                start = androidx.compose.ui.geometry.Offset(cx, mid),
                end = androidx.compose.ui.geometry.Offset(cx, y),
                strokeWidth = 4.dp.toPx(),
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
            )
            drawCircle(
                color = BocchiColors.Accent,
                radius = 6.dp.toPx(),
                center = androidx.compose.ui.geometry.Offset(cx, y),
            )
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
        color = BocchiColors.OnSurface,
        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
    )
}

/** One row: what it is, what it is set to, and the control that changes it. */
@Composable
private fun SettingRow(
    title: String,
    subtitle: String,
    action: String? = null,
    onAction: () -> Unit = {},
    control: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(6.dp))
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 15.sp,
                color = BocchiColors.OnSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                fontSize = 13.sp,
                color = BocchiColors.OnSurfaceMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(16.dp))
        if (control != null) {
            control()
        } else if (action != null) {
            Box(
                Modifier.clip(RoundedCornerShape(999.dp)).background(BocchiColors.SurfaceHigher)
                    .clickable(onClick = onAction)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text(action, fontSize = 13.sp, color = BocchiColors.OnSurface)
            }
        }
    }
}

@Composable
private fun SortChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(999.dp))
            .background(if (selected) BocchiColors.Accent else BocchiColors.SurfaceHigher)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            label,
            fontSize = 12.sp,
            color = if (selected) BocchiColors.Surface else BocchiColors.OnSurface,
        )
    }
}

/** A folder picker. Null when the dialog is dismissed. */
private fun pickFolder(current: String): String? {
    val chooser = JFileChooser(
        current.takeIf { it.isNotBlank() && File(it).isDirectory }?.let(::File),
    )
    chooser.fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
    chooser.dialogTitle = DesktopStrings.local_music_folder
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
        chooser.selectedFile?.absolutePath
    } else {
        null
    }
}

/**
 * The preferences this page writes, in the same node the folder already lives
 * in. `library_sort` is the phone's own key and value name, so the setting
 * means the same thing on both.
 */
object DesktopPrefs {
    private const val KEY_FOLDER = "folder"
    private const val KEY_SORT = "library_sort"
    private const val KEY_START_VOLUME = "start_volume"

    private fun node() = Preferences.userRoot().node("bocchi-desktop")

    fun folder(): String = node().get(KEY_FOLDER, "")

    fun setFolder(path: String) = node().put(KEY_FOLDER, path)

    fun sort(): LibrarySort =
        runCatching { LibrarySort.valueOf(node().get(KEY_SORT, LibrarySort.DEFAULT.name)) }
            .getOrDefault(LibrarySort.DEFAULT)

    fun setSort(value: LibrarySort) = node().put(KEY_SORT, value.name)

    fun startVolume(): Float = node().getFloat(KEY_START_VOLUME, 0.85f)

    fun setStartVolume(value: Float) = node().putFloat(KEY_START_VOLUME, value)

    private const val KEY_EQ_PRESET = "eq_preset"
    private const val KEY_EQ_GAINS = "eq_gains"
    private const val KEY_EQ_ENABLED = "equalizer_enabled"
    private const val KEY_EIGHT_D = "eight_d"

    fun eqPreset(): EqPreset = EqPreset.byName(node().get(KEY_EQ_PRESET, EqPreset.FLAT.name))

    fun setEqPreset(value: EqPreset) = node().put(KEY_EQ_PRESET, value.name)

    /** The per-band gains, as a comma-separated list in band order. */
    fun eqGains(): FloatArray {
        val stored = node().get(KEY_EQ_GAINS, "")
        if (stored.isBlank()) return EqPreset.eqPresetFor(eqPreset())
        val parsed = stored.split(',').mapNotNull { it.toFloatOrNull() }
        return if (parsed.size == 10) parsed.toFloatArray() else EqPreset.eqPresetFor(eqPreset())
    }

    fun setEqGains(gains: FloatArray) = node().put(KEY_EQ_GAINS, gains.joinToString(","))

    fun eqEnabled(): Boolean = node().getBoolean(KEY_EQ_ENABLED, false)

    private const val KEY_REPEAT = "repeat_mode"
    private const val KEY_SHUFFLE = "shuffle"

    fun repeatMode(): Int = node().getInt(KEY_REPEAT, 0)

    fun setRepeatMode(value: Int) = node().putInt(KEY_REPEAT, value)

    fun shuffle(): Boolean = node().getBoolean(KEY_SHUFFLE, false)

    private const val KEY_AUTOPLAY = "autoplay"

    private const val KEY_WINDOW = "window"

    /**
     * Where the window was last closed, or the measured size when there is
     * nothing remembered yet. A window that opens on another monitor and off
     * the screen is worse than one that opens at the measured size, so a
     * position is only used if it is on a screen that exists.
     */
    fun windowPosition(): androidx.compose.ui.window.WindowPosition {
        val stored = node().get(KEY_WINDOW, "")
        val parts = stored.split(',').mapNotNull { it.trim().toIntOrNull() }
        if (parts.size != 4) return androidx.compose.ui.window.WindowPosition.PlatformDefault
        val onScreen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
            .screenDevices.any { device ->
                val bounds = device.defaultConfiguration.bounds
                bounds.contains(parts[2], parts[3])
            }
        if (!onScreen) return androidx.compose.ui.window.WindowPosition.PlatformDefault
        return androidx.compose.ui.window.WindowPosition(parts[2].dp, parts[3].dp)
    }

    /** The size the window had when it was last closed, if it is one worth opening at. */
    fun windowSize(): Pair<Int, Int>? {
        val parts = node().get(KEY_WINDOW, "").split(',').mapNotNull { it.trim().toIntOrNull() }
        if (parts.size != 4) return null
        if (parts[0] < 900 || parts[1] < 600) return null
        return parts[0] to parts[1]
    }

    fun rememberWindow(width: Int, height: Int, x: Int, y: Int) =
        node().put(KEY_WINDOW, "$width,$height,$x,$y")

    fun autoplay(): Boolean = node().getBoolean(KEY_AUTOPLAY, true)

    fun setAutoplay(value: Boolean) = node().putBoolean(KEY_AUTOPLAY, value)

    fun setShuffle(value: Boolean) = node().putBoolean(KEY_SHUFFLE, value)

    fun setEqEnabled(value: Boolean) = node().putBoolean(KEY_EQ_ENABLED, value)

    fun eightD(): Boolean = node().getBoolean(KEY_EIGHT_D, false)

    fun setEightD(value: Boolean) = node().putBoolean(KEY_EIGHT_D, value)
}

/** The order a shelf's items are drawn in, for the sort the settings page sets. */
fun <T> List<T>.sortedFor(sort: LibrarySort, name: (T) -> String): List<T> = when (sort) {
    LibrarySort.DEFAULT -> this
    LibrarySort.TITLE_ASC -> sortedBy { name(it).lowercase() }
    LibrarySort.TITLE_DESC -> sortedByDescending { name(it).lowercase() }
}
