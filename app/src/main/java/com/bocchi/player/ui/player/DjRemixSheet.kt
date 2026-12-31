package com.bocchi.player.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.PlaybackParameters
import coil3.compose.AsyncImage
import com.bocchi.player.data.settings.AppSettings
import com.bocchi.player.playback.DjPads
import com.bocchi.player.playback.DjRemix
import com.bocchi.player.playback.SmartDj
import com.bocchi.player.playback.rememberMediaController

/**
 * DJ Mode, Bocchi style: two spinning vinyl decks — the song playing
 * (deck A) and the remix on top of it (deck B) — with a crossfader,
 * per-deck volume and tempo, deck B pitch/loop/nudge. Turning DJ Mode
 * off stops deck B and hands deck A its full volume and speed back.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun DjRemixSheet(onDismiss: () -> Unit) {
    val state by DjRemix.state.collectAsState()
    val djMode by AppSettings.djModeEnabled.collectAsState()
    val smartDj by AppSettings.smartDjEnabled.collectAsState()
    val smartPlan by SmartDj.plan.collectAsState()
    val context = LocalContext.current
    val controller = rememberMediaController()
    val song = state.song
    var mainTempo by remember { mutableFloatStateOf(1f) }
    var mainPlaying by remember { mutableStateOf(false) }
    var mainTitle by remember { mutableStateOf<String?>(null) }
    var mainArtist by remember { mutableStateOf<String?>(null) }
    var mainArt by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(controller) {
        while (true) {
            mainPlaying = controller?.isPlaying == true
            mainTitle = controller?.mediaMetadata?.title?.toString()
            mainArtist = controller?.mediaMetadata?.artist?.toString()
            mainArt = controller?.mediaMetadata?.artworkUri?.toString()
            kotlinx.coroutines.delay(500)
        }
    }

    fun turnOff() {
        // One central off: stops deck B and restores deck A even if this
        // sheet's controller has not connected yet.
        DjRemix.turnOff(context)
        mainTempo = 1f
        AppSettings.setDjModeEnabled(false)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("DJ Mode", modifier = Modifier.weight(1f))
                Switch(
                    checked = djMode,
                    onCheckedChange = { on -> if (on) AppSettings.setDjModeEnabled(true) else turnOff() },
                )
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (!djMode) {
                    Text(
                        "Turn DJ Mode on, then long-press any song and choose " +
                            "DJ Remix to play it on top of the song already playing.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        Deck(
                            label = "Deck A",
                            title = mainTitle ?: "Nothing playing",
                            artist = mainArtist ?: "",
                            artwork = mainArt,
                            spinning = mainPlaying,
                            onScratchStart = { controller?.pause() },
                            onScratch = { millis ->
                                controller?.let {
                                    it.seekTo((it.currentPosition + millis).coerceAtLeast(0L))
                                }
                            },
                            onScratchEnd = { if (mainPlaying) controller?.play() },
                        )
                        Deck(
                            label = "Deck B",
                            title = song?.title ?: "Pick a song",
                            artist = song?.artist ?: "Long-press a song → DJ Remix",
                            artwork = song?.thumbnailUrl,
                            spinning = state.playing,
                            onScratchStart = { DjRemix.beginScratch() },
                            onScratch = { DjRemix.scratchBy(it) },
                            onScratchEnd = { DjRemix.endScratch() },
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    when {
                        state.loading -> Row {
                            CircularProgressIndicator()
                            Text("  Loading deck B…", modifier = Modifier.padding(top = 12.dp))
                        }
                        state.error != null -> Text(
                            state.error.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Crossfader — A ⟷ B", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = state.crossfade,
                        onValueChange = { value ->
                            controller?.volume = DjRemix.setCrossfade(value)
                        },
                        valueRange = -1f..1f,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Deck B volume", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = state.volume,
                        onValueChange = { DjRemix.setVolume(it) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "Deck A tempo ${(mainTempo * 100).toInt()}%",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Slider(
                        value = mainTempo,
                        onValueChange = { value ->
                            mainTempo = value
                            controller?.playbackParameters = PlaybackParameters(value)
                        },
                        valueRange = 0.5f..1.5f,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "Deck B tempo ${(state.tempo * 100).toInt()}%",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Slider(
                        value = state.tempo,
                        onValueChange = { DjRemix.setTempo(it) },
                        valueRange = 0.5f..1.5f,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "Deck B pitch ${(state.pitch * 100).toInt()}%",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Slider(
                        value = state.pitch,
                        onValueChange = { DjRemix.setPitch(it) },
                        valueRange = 0.5f..1.5f,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Loop deck B", modifier = Modifier.weight(1f))
                        Switch(checked = state.loop, onCheckedChange = { DjRemix.setLoop(it) })
                    }
                    Row {
                        TextButton(onClick = {
                            if (controller?.isPlaying == true) controller.pause() else controller?.play()
                        }) { Text(if (mainPlaying) "Pause A" else "Play A") }
                        TextButton(
                            onClick = { DjRemix.togglePlay() },
                            enabled = song != null,
                        ) { Text(if (state.playing) "Pause B" else "Play B") }
                        TextButton(
                            onClick = { DjRemix.restart() },
                            enabled = song != null,
                        ) { Text("Restart B") }
                    }
                    Row {
                        TextButton(
                            onClick = { DjRemix.nudge(-500) },
                            enabled = song != null,
                        ) { Text("◂◂ B") }
                        TextButton(
                            onClick = { DjRemix.nudge(500) },
                            enabled = song != null,
                        ) { Text("B ▸▸") }
                        TextButton(onClick = {
                            mainTempo = 1f
                            controller?.playbackParameters = PlaybackParameters.DEFAULT
                            DjRemix.setTempo(1f)
                            DjRemix.setPitch(1f)
                            DjRemix.setEcho(0f)
                            DjRemix.setFilter(0f)
                            DjRemix.setReverb(0f)
                            controller?.volume = DjRemix.setCrossfade(0f)
                        }) { Text("Reset") }
                        TextButton(
                            onClick = { DjRemix.syncTempo(mainTempo) },
                            enabled = song != null,
                        ) { Text("Sync B") }
                    }
                    Text("Drag a vinyl to scratch", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    Text("Effects — deck B", style = MaterialTheme.typography.labelLarge)
                    Text("Echo ${(state.echo * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
                    Slider(value = state.echo, onValueChange = { DjRemix.setEcho(it) }, modifier = Modifier.fillMaxWidth())
                    Text("Filter ${(state.filter * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
                    Slider(value = state.filter, onValueChange = { DjRemix.setFilter(it) }, modifier = Modifier.fillMaxWidth())
                    Text("Reverb ${(state.reverb * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
                    Slider(value = state.reverb, onValueChange = { DjRemix.setReverb(it) }, modifier = Modifier.fillMaxWidth())
                    Text("Hot cues — tap to jump, long-press to set", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.cues.forEachIndexed { index, cue ->
                            Text(
                                text = if (cue == null) "Cue ${index + 1}" else "Cue ${index + 1} •",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (cue == null) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onPrimary
                                },
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(
                                        if (cue == null) {
                                            MaterialTheme.colorScheme.surfaceVariant
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        },
                                    )
                                    .combinedClickable(
                                        onClick = { DjRemix.jumpCue(index) },
                                        onLongClick = { DjRemix.setCue(index) },
                                    )
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Sample pads", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DjPads.PADS.forEach { pad ->
                            Text(
                                text = pad,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable { DjPads.play(pad) }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Smart DJ auto", style = MaterialTheme.typography.labelLarge)
                            Text(
                                if (smartDj) {
                                    "Mixing for you — next: ${smartPlan.pad}" +
                                        if (smartPlan.fromAi) " (AI plan)" else ""
                                } else {
                                    "Automix transitions with DJ sounds, hands-free"
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Switch(
                            checked = smartDj,
                            onCheckedChange = { on ->
                                AppSettings.setSmartDjEnabled(on)
                                if (on) {
                                    AppSettings.setDjModeEnabled(true)
                                    AppSettings.setSmartFadeEnabled(true)
                                }
                                SmartDj.setEnabled(on)
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (song != null) {
                Button(onClick = {
                    DjRemix.stop()
                    controller?.volume = 1f
                    controller?.playbackParameters = PlaybackParameters.DEFAULT
                    mainTempo = 1f
                }) { Text("Stop deck B") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

/** A vinyl disc that spins while its deck is playing, artwork in the label. */
@Composable
private fun Deck(
    label: String,
    title: String,
    artist: String,
    artwork: String?,
    spinning: Boolean,
    onScratchStart: () -> Unit = {},
    onScratch: (Long) -> Unit = {},
    onScratchEnd: () -> Unit = {},
) {
    var angle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(spinning) {
        var last = 0L
        while (spinning) {
            withFrameMillis { frame ->
                if (last != 0L) angle = (angle + (frame - last) * 0.09f) % 360f
                last = frame
            }
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.size(width = 132.dp, height = 196.dp)) {
        Box(
            Modifier.size(118.dp).pointerInput(Unit) {
                // Dragging the vinyl scrubs the deck: sideways drag seeks
                // back/forward, like a hand rocking the record.
                detectDragGestures(
                    onDragStart = { onScratchStart() },
                    onDragEnd = { onScratchEnd() },
                    onDragCancel = { onScratchEnd() },
                ) { change, drag ->
                    change.consume()
                    angle = (angle + drag.x * 0.6f) % 360f
                    onScratch((drag.x * 12f).toLong())
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(118.dp).rotate(angle)) {
                drawCircle(Color(0xFF111111))
                for (i in 1..5) {
                    drawCircle(
                        Color.White.copy(alpha = 0.10f),
                        radius = size.minDimension / 2f * (0.55f + i * 0.09f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5f),
                    )
                }
                drawCircle(
                    Color.White.copy(alpha = 0.85f),
                    radius = 4f,
                    center = Offset(center.x, center.y - size.minDimension * 0.40f),
                )
            }
            if (artwork != null) {
                AsyncImage(
                    model = artwork,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(52.dp).clip(CircleShape).rotate(angle),
                )
            } else {
                Box(
                    Modifier.size(52.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) { Text("♪", color = MaterialTheme.colorScheme.onPrimary) }
            }
            Box(
                Modifier.size(10.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        Text(
            artist,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}
