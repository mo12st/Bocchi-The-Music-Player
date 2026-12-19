package com.bocchi.player.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import java.io.File
import java.util.prefs.Preferences

private val prefs: Preferences = Preferences.userRoot().node("bocchi-desktop")

fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = "Bocchi") {
        BocchiDesktopTheme { App() }
    }
}

private fun t(ar: Boolean, arabic: String, english: String) = if (ar) arabic else english

@Composable
private fun App() {
    var arabic by remember { mutableStateOf(prefs.getBoolean("arabic", true)) }
    var folder by remember { mutableStateOf(prefs.get("folder", "")) }
    var tracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf(-1) }
    var volume by remember { mutableStateOf(prefs.getFloat("volume", 0.85f)) }
    var scrub by remember { mutableStateOf<Float?>(null) }

    val engine = remember { AudioEngine() }
    val position by engine.positionMs.collectAsState()
    val duration by engine.durationMs.collectAsState()
    val playing by engine.playing.collectAsState()
    val error by engine.error.collectAsState()
    val scope = rememberCoroutineScope()

    fun scan(root: String) {
        if (root.isBlank()) return
        scanning = true
        scope.launch {
            val found = withContext(Dispatchers.IO) { Library.scan(File(root)) }
            tracks = found
            scanning = false
        }
    }

    // First run: pick up where the last session left the folder.
    LaunchedEffect(Unit) { if (folder.isNotBlank()) scan(folder) }

    fun play(index: Int) {
        val track = tracks.getOrNull(index) ?: return
        current = index
        engine.load(File(track.path))
        engine.setVolume(volume)
    }

    fun step(delta: Int) {
        val next = current + delta
        if (next in tracks.indices) play(next)
    }

    val direction = if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr

    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (arabic) "بوتشي" else "Bocchi",
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(16.dp))
                    Text(
                        text = when {
                            scanning -> t(arabic, "بيفحص المجلد…", "Scanning…")
                            tracks.isEmpty() -> t(arabic, "مفيش أغاني", "No tracks yet")
                            else -> t(arabic, "${tracks.size} أغنية", "${tracks.size} tracks")
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = if (arabic) "EN" else "عربي",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                arabic = !arabic
                                prefs.putBoolean("arabic", arabic)
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    IconButton(onClick = {
                        val chosen = chooseFolder(folder)
                        if (chosen != null) {
                            folder = chosen
                            prefs.put("folder", chosen)
                            scan(chosen)
                        }
                    }) {
                        Icon(
                            Icons.Filled.FolderOpen,
                            contentDescription = t(arabic, "اختار مجلد", "Choose folder"),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                Row(Modifier.fillMaxWidth().weight(1f)) {
                    TrackList(
                        tracks = tracks,
                        current = current,
                        onPick = ::play,
                        emptyText = t(
                            arabic,
                            "اختار مجلد فيه موسيقاك من الزرار اللي فوق",
                            "Choose a folder with your music from the button above",
                        ),
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.width(360.dp).fillMaxHeight().padding(end = 16.dp, bottom = 16.dp),
                    ) {
                        NowPlaying(
                            track = tracks.getOrNull(current),
                            arabic = arabic,
                            playing = playing,
                            positionMs = scrub?.toLong() ?: position,
                            durationMs = duration,
                            volume = volume,
                            error = error,
                            onToggle = { engine.toggle() },
                            onScrub = { scrub = it },
                            onSeek = { scrub = null; engine.seekTo(it) },
                            onVolume = {
                                volume = it
                                engine.setVolume(it)
                                prefs.putFloat("volume", it)
                            },
                            onPrevious = { step(-1) },
                            onNext = { step(1) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackList(
    tracks: List<Track>,
    current: Int,
    onPick: (Int) -> Unit,
    emptyText: String,
    modifier: Modifier = Modifier,
) {
    if (tracks.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text(emptyText, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        }
        return
    }
    LazyColumn(modifier.padding(horizontal = 12.dp)) {
        itemsIndexed(tracks, key = { _, it -> it.path }) { index, track ->
            val active = index == current
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (active) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.background
                    )
                    .clickable { onPick(index) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title,
                        fontSize = 14.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val sub = listOf(track.artist, track.album).filter { it.isNotBlank() }.joinToString(" · ")
                    if (sub.isNotBlank()) {
                        Text(
                            sub,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (track.durationMs > 0) {
                    Text(
                        clock(track.durationMs),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun NowPlaying(
    track: Track?,
    arabic: Boolean,
    playing: Boolean,
    positionMs: Long,
    durationMs: Long,
    volume: Float,
    error: String?,
    onToggle: () -> Unit,
    onScrub: (Float) -> Unit,
    onSeek: (Long) -> Unit,
    onVolume: (Float) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val art = remember(track?.path) { track?.art?.let(::decodeArt) }
        Box(
            modifier = Modifier.size(280.dp).clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (art != null) {
                Image(bitmap = art, contentDescription = null, modifier = Modifier.fillMaxSize())
            } else {
                Text(
                    track?.title?.take(1)?.uppercase() ?: "♪",
                    fontSize = 64.sp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        Spacer(Modifier.height(20.dp))
        Text(
            track?.title ?: t(arabic, "مفيش حاجة شغالة", "Nothing playing"),
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (track != null && track.artist.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                track.artist,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.height(16.dp))
        val max = durationMs.coerceAtLeast(1L).toFloat()
        Slider(
            value = positionMs.coerceIn(0L, durationMs).toFloat(),
            onValueChange = { onScrub(it) },
            onValueChangeFinished = { onSeek(positionMs) },
            valueRange = 0f..max,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(clock(positionMs), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(clock(durationMs), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrevious) {
                Icon(Icons.Filled.SkipPrevious, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
            }
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier.size(64.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable { onToggle() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(34.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            IconButton(onClick = onNext) {
                Icon(Icons.Filled.SkipNext, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(t(arabic, "الصوت", "Volume"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Slider(value = volume, onValueChange = onVolume, modifier = Modifier.weight(1f))
        }

        if (error != null) {
            Spacer(Modifier.height(10.dp))
            Text(error, fontSize = 12.sp, color = MaterialTheme.colorScheme.error, maxLines = 3)
        }
    }
}

private fun clock(ms: Long): String {
    if (ms <= 0) return "0:00"
    val total = ms / 1000
    val m = total / 60
    val s = total % 60
    return "%d:%02d".format(m, s)
}

private fun decodeArt(bytes: ByteArray): ImageBitmap? =
    runCatching { SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

/** The system folder picker, run on the Swing thread it belongs to. */
private fun chooseFolder(start: String): String? {
    var result: String? = null
    val runnable = Runnable {
        val chooser = javax.swing.JFileChooser().apply {
            fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY
            dialogTitle = "Bocchi"
            if (start.isNotBlank()) currentDirectory = File(start)
        }
        if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) {
            result = chooser.selectedFile?.absolutePath
        }
    }
    if (javax.swing.SwingUtilities.isEventDispatchThread()) runnable.run()
    else javax.swing.SwingUtilities.invokeAndWait(runnable)
    return result
}
