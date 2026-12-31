package com.bocchi.player.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.PlaybackParameters
import coil3.compose.AsyncImage
import com.bocchi.player.data.settings.AppSettings
import com.bocchi.player.playback.DjRemix
import com.bocchi.player.playback.DjScratchBuffer
import com.bocchi.player.playback.DjScratchSound
import com.bocchi.player.playback.SmartDj
import com.bocchi.player.playback.rememberMediaController
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * DJ Mode, Bocchi style, built like a real DJ app (djay/edjing):
 * two big vinyl decks stacked portrait — the song playing (deck A)
 * over the remix (deck B) — mixer strip with a full-width crossfader
 * between them, play/cue/sync/hot-cues/loop under the discs.
 *
 * Grabbing a disc scratches it: continuous rotation, full turns
 * forward or back, angle locked to playback position at 33⅓ rpm
 * (200°/s, 1 rev = 1.8s of music, 5ms per degree), real scratch
 * audio from a decoded PCM window dragged by hand velocity, release
 * inertia ramping back to speed — a hard backward flick backspins.
 * The outer ring pitch-bends while held, like nudging the platter.
 *
 * Adding a second song turns the player into this mix page; closing
 * DJ stops deck B, restores deck A, and returns to the normal player
 * of the song that was playing.
 */
@Composable
fun DjMixPlayerPage(onCloseDj: () -> Unit, onMinimize: () -> Unit) {
    BackHandler { onMinimize() }
    Dialog(
        onDismissRequest = onMinimize,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            DjDeckContent(
                fullPage = true,
                onCloseDj = onCloseDj,
                onMinimize = onMinimize,
            )
        }
    }
}

/** The same decks in a dialog, for Settings / sound sheet entry points. */
@Composable
fun DjRemixSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("DJ Mode") },
        text = {
            DjDeckContent(
                fullPage = false,
                onCloseDj = {
                    DjRemix.turnOff(context)
                    AppSettings.setDjModeEnabled(false)
                    onDismiss()
                },
                onMinimize = onDismiss,
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DjDeckContent(
    fullPage: Boolean,
    onCloseDj: () -> Unit,
    onMinimize: () -> Unit,
) {
    val state by DjRemix.state.collectAsState()
    val djMode by AppSettings.djModeEnabled.collectAsState()
    val smartDj by AppSettings.smartDjEnabled.collectAsState()
    val smartPlan by SmartDj.plan.collectAsState()
    val gesture by SmartDj.gesture.collectAsState()
    val context = LocalContext.current
    val controller = rememberMediaController()
    val scope = rememberCoroutineScope()
    val song = state.song
    var mainTempo by remember { mutableFloatStateOf(1f) }
    var mainPlaying by remember { mutableStateOf(false) }
    var mainTitle by remember { mutableStateOf<String?>(null) }
    var mainArtist by remember { mutableStateOf<String?>(null) }
    var mainArt by remember { mutableStateOf<String?>(null) }
    var mainAngle by remember { mutableFloatStateOf(0f) }
    var deckBAngle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(controller) {
        while (true) {
            mainPlaying = controller?.isPlaying == true
            mainTitle = controller?.mediaMetadata?.title?.toString()
            mainArtist = controller?.mediaMetadata?.artist?.toString()
            mainArt = controller?.mediaMetadata?.artworkUri?.toString()
            // Disc angle locked to playback position: 5ms per degree.
            controller?.currentPosition?.let { mainAngle = it / 5f }
            deckBAngle = DjRemix.positionMs() / 5f
            delay(250)
        }
    }

    fun turnOff() {
        DjRemix.turnOff(context)
        mainTempo = 1f
        AppSettings.setDjModeEnabled(false)
    }

    // ---- Scratch plumbing, shared shape for both decks ----
    var scratchWasPlayingA by remember { mutableStateOf(false) }
    var pendingSeekA by remember { mutableLongStateOf(0L) }
    var lastSeekA by remember { mutableLongStateOf(0L) }
    var scratchWasPlayingB by remember { mutableStateOf(false) }
    var pendingSeekB by remember { mutableLongStateOf(0L) }
    var lastSeekB by remember { mutableLongStateOf(0L) }

    fun scratchSound(velocity: Float) {
        // Real song PCM once decoded; synth covers the decode gap.
        if (DjScratchBuffer.ready) {
            DjScratchSound.stop()
            DjScratchBuffer.updateVelocity(velocity)
        } else {
            DjScratchSound.update(velocity)
        }
    }

    fun releaseInertia(velocity: Float, resume: (Float) -> Unit) {
        DjScratchBuffer.release()
        DjScratchSound.stop()
        if (velocity < -700f) {
            // Hard backward flick: backspin, decaying over ~0.9s.
            scope.launch {
                DjScratchSound.start()
                var v = velocity.coerceAtLeast(-2400f)
                while (v < -150f) {
                    DjScratchSound.update(v)
                    delay(60)
                    v *= 0.82f
                }
                DjScratchSound.stop()
                resume(1f)
            }
        } else {
            resume(velocity)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Real DJ apps give the disc 58–64% of screen width in portrait.
        val discSize: Dp = if (fullPage) {
            (maxWidth * 0.62f).coerceIn(200.dp, 240.dp)
        } else {
            150.dp
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (fullPage) {
                    TextButton(onClick = onMinimize) { Text("⌄") }
                }
                Text(
                    "DJ Mix",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                )
                Switch(
                    checked = djMode,
                    onCheckedChange = { on ->
                        if (on) AppSettings.setDjModeEnabled(true)
                        else { turnOff(); onCloseDj() }
                    },
                )
                if (fullPage) {
                    TextButton(onClick = { turnOff(); onCloseDj() }) { Text("✕") }
                }
            }
            if (!djMode) {
                Text(
                    "Turn DJ Mode on, then long-press any song and choose " +
                        "DJ Remix to play it on top of the song already playing. " +
                        "The player becomes the DJ mix page between the two songs.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                return@Column
            }

            Deck(
                deckIndex = 0,
                gesture = gesture,
                label = "Deck A",
                title = mainTitle ?: "Nothing playing",
                artist = mainArtist ?: "",
                artwork = mainArt,
                spinning = mainPlaying,
                discSize = discSize,
                lockedAngle = mainAngle,
                onScratchStart = {
                    scratchWasPlayingA = controller?.isPlaying == true
                    controller?.pause()
                    pendingSeekA = 0L
                    DjScratchSound.start()
                    DjScratchBuffer.grab(
                        controller?.currentMediaItem?.localConfiguration?.uri?.toString(),
                        emptyMap(),
                        controller?.currentPosition ?: 0L,
                    )
                },
                onScratch = { deltaDeg, velocity ->
                    scratchSound(velocity)
                    pendingSeekA += (deltaDeg * 5f).toLong()
                    val now = System.currentTimeMillis()
                    if (now - lastSeekA > 120) {
                        lastSeekA = now
                        controller?.let {
                            it.seekTo((it.currentPosition + pendingSeekA).coerceAtLeast(0L))
                        }
                        pendingSeekA = 0L
                    }
                },
                onScratchEnd = { velocity ->
                    controller?.let {
                        it.seekTo((it.currentPosition + pendingSeekA).coerceAtLeast(0L))
                    }
                    pendingSeekA = 0L
                    val wasPlaying = scratchWasPlayingA
                    releaseInertia(velocity) {
                        if (wasPlaying) {
                            // Inertia: ramp back to tempo over ~300ms.
                            scope.launch {
                                controller?.play()
                                var speed = 0.35f
                                while (speed < mainTempo) {
                                    controller?.playbackParameters =
                                        PlaybackParameters(speed)
                                    delay(50)
                                    speed += 0.13f
                                }
                                controller?.playbackParameters =
                                    PlaybackParameters(mainTempo)
                            }
                        }
                    }
                },
                onBend = { bend ->
                    controller?.playbackParameters =
                        PlaybackParameters((mainTempo * bend).coerceIn(0.5f, 1.5f))
                },
                onBendEnd = {
                    controller?.playbackParameters = PlaybackParameters(mainTempo)
                },
            )
            Row {
                TextButton(onClick = {
                    if (controller?.isPlaying == true) controller.pause() else controller?.play()
                }) { Text(if (mainPlaying) "Pause A" else "Play A") }
                TextButton(onClick = { controller?.seekTo(0) }) { Text("Cue A") }
            }

            // ---- Mixer strip ----
            Spacer(Modifier.height(4.dp))
            Text("Crossfader — A ⟷ B", style = MaterialTheme.typography.labelLarge)
            Slider(
                value = state.crossfade,
                onValueChange = { value -> controller?.volume = DjRemix.setCrossfade(value) },
                valueRange = -1f..1f,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Smart DJ auto", style = MaterialTheme.typography.labelLarge)
                    Text(
                        if (smartDj) {
                            "Performing — next move: ${smartPlan.move}" +
                                if (smartPlan.fromAi) " (AI plan)" else ""
                        } else {
                            "It scratches, backspins and works the crossfader for you"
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Cut curve", modifier = Modifier.weight(1f))
                Switch(
                    checked = state.cutCurve,
                    onCheckedChange = { DjRemix.setCutCurve(it) },
                )
            }

            Deck(
                deckIndex = 1,
                gesture = gesture,
                label = "Deck B",
                title = song?.title ?: "Pick a song",
                artist = song?.artist ?: "Long-press a song → DJ Remix",
                artwork = song?.thumbnailUrl,
                spinning = state.playing,
                discSize = discSize,
                lockedAngle = deckBAngle,
                onScratchStart = {
                    scratchWasPlayingB = state.playing
                    DjRemix.beginScratch()
                    pendingSeekB = 0L
                    DjScratchSound.start()
                    DjScratchBuffer.grab(
                        DjRemix.streamUri,
                        DjRemix.streamHeaders,
                        DjRemix.positionMs(),
                    )
                },
                onScratch = { deltaDeg, velocity ->
                    scratchSound(velocity)
                    pendingSeekB += (deltaDeg * 5f).toLong()
                    val now = System.currentTimeMillis()
                    if (now - lastSeekB > 120) {
                        lastSeekB = now
                        DjRemix.scratchBy(pendingSeekB)
                        pendingSeekB = 0L
                    }
                },
                onScratchEnd = { velocity ->
                    DjRemix.scratchBy(pendingSeekB)
                    pendingSeekB = 0L
                    val wasPlaying = scratchWasPlayingB
                    releaseInertia(velocity) {
                        if (wasPlaying) {
                            scope.launch {
                                DjRemix.endScratch()
                                var speed = 0.35f
                                while (speed < state.tempo) {
                                    DjRemix.setTempo(speed, keepState = true)
                                    delay(50)
                                    speed += 0.13f
                                }
                                DjRemix.setTempo(state.tempo, keepState = true)
                            }
                        } else {
                            DjRemix.endScratch()
                        }
                    }
                },
                onBend = { bend ->
                    DjRemix.setTempo((state.tempo * bend).coerceIn(0.5f, 1.5f), keepState = true)
                },
                onBendEnd = { DjRemix.setTempo(state.tempo, keepState = true) },
            )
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
            Row {
                TextButton(onClick = { DjRemix.togglePlay() }, enabled = song != null) {
                    Text(if (state.playing) "Pause B" else "Play B")
                }
                TextButton(onClick = { DjRemix.restart() }, enabled = song != null) {
                    Text("Cue B")
                }
                TextButton(
                    onClick = { DjRemix.syncTempo(mainTempo) },
                    enabled = song != null,
                ) { Text("Sync B") }
                TextButton(onClick = { DjRemix.nudge(-500) }, enabled = song != null) {
                    Text("◂◂")
                }
                TextButton(onClick = { DjRemix.nudge(500) }, enabled = song != null) {
                    Text("▸▸")
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Loop deck B", modifier = Modifier.weight(1f))
                Switch(checked = state.loop, onCheckedChange = { DjRemix.setLoop(it) })
            }
            Text(
                "Hot cues — tap to jump, long-press to set",
                style = MaterialTheme.typography.labelLarge,
            )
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
            Text("Deck B volume", style = MaterialTheme.typography.labelLarge)
            Slider(
                value = state.volume,
                onValueChange = { DjRemix.setVolume(it) },
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Deck A tempo ${(mainTempo * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
            Slider(
                value = mainTempo,
                onValueChange = { value ->
                    mainTempo = value
                    controller?.playbackParameters = PlaybackParameters(value)
                },
                valueRange = 0.5f..1.5f,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Deck B tempo ${(state.tempo * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
            Slider(
                value = state.tempo,
                onValueChange = { DjRemix.setTempo(it) },
                valueRange = 0.5f..1.5f,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Deck B pitch ${(state.pitch * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
            Slider(
                value = state.pitch,
                onValueChange = { DjRemix.setPitch(it) },
                valueRange = 0.5f..1.5f,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Effects — deck B", style = MaterialTheme.typography.labelLarge)
            Text("Echo ${(state.echo * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
            Slider(value = state.echo, onValueChange = { DjRemix.setEcho(it) }, modifier = Modifier.fillMaxWidth())
            Text("Filter ${(state.filter * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
            Slider(value = state.filter, onValueChange = { DjRemix.setFilter(it) }, modifier = Modifier.fillMaxWidth())
            Text("Reverb ${(state.reverb * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
            Slider(value = state.reverb, onValueChange = { DjRemix.setReverb(it) }, modifier = Modifier.fillMaxWidth())
            Text(
                "Grab a vinyl to scratch — full turns, either way. " +
                    "Drag its outer ring to pitch-bend.",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(8.dp))
            Row {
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
                if (song != null) {
                    Button(onClick = { turnOff(); onCloseDj() }) { Text("Stop DJ") }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * A big vinyl disc. Angle is locked to playback position (200°/s at
 * 33⅓ rpm); grabbing it scratches with continuous rotation — the
 * hand can turn it a full turn back or forward, and further.
 * Smart DJ gestures animate an extra offset so its hands are visible.
 */
@Composable
private fun Deck(
    deckIndex: Int,
    gesture: SmartDj.Gesture,
    label: String,
    title: String,
    artist: String,
    artwork: String?,
    spinning: Boolean,
    discSize: Dp,
    lockedAngle: Float,
    onScratchStart: () -> Unit = {},
    onScratch: (Float, Float) -> Unit = { _, _ -> },
    onScratchEnd: (Float) -> Unit = {},
    onBend: (Float) -> Unit = {},
    onBendEnd: () -> Unit = {},
) {
    var angle by remember { mutableFloatStateOf(0f) }
    var scratching by remember { mutableStateOf(false) }
    val gestureOffset = remember { Animatable(0f) }
    LaunchedEffect(spinning, scratching) {
        var last = 0L
        while (spinning && !scratching) {
            withFrameMillis { frame ->
                if (last != 0L) angle += (frame - last) * 0.2f // 200°/s
                last = frame
            }
        }
    }
    LaunchedEffect(lockedAngle) {
        if (!scratching && !spinning) angle = lockedAngle
    }
    LaunchedEffect(gesture.id) {
        if (gesture.id == 0L || gesture.deck != deckIndex || scratching) return@LaunchedEffect
        when (gesture.kind) {
            SmartDj.GestureKind.SCRATCH -> gestureOffset.animateTo(
                0f,
                keyframes {
                    durationMillis = 900
                    0f at 0
                    -80f at 180
                    60f at 360
                    -45f at 540
                    25f at 720
                    0f at 900
                },
            )
            SmartDj.GestureKind.BACKSPIN -> {
                gestureOffset.snapTo(0f)
                gestureOffset.animateTo(-720f, tween(850))
                gestureOffset.snapTo(0f)
            }
            SmartDj.GestureKind.SPIN -> {
                gestureOffset.snapTo(0f)
                gestureOffset.animateTo(360f, tween(700))
                gestureOffset.snapTo(0f)
            }
        }
    }
    val shownAngle = angle + gestureOffset.value
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(discSize).pointerInput(Unit) {
                var lastTouchAngle = 0f
                var lastTime = 0L
                var velocity = 0f
                var bending = false
                fun touchAngle(offset: Offset): Float =
                    Math.toDegrees(
                        atan2(
                            (offset.y - size.height / 2f).toDouble(),
                            (offset.x - size.width / 2f).toDouble(),
                        ),
                    ).toFloat()
                detectDragGestures(
                    onDragStart = { offset ->
                        val radius = hypot(
                            offset.x - size.width / 2f,
                            offset.y - size.height / 2f,
                        )
                        // Outer ring = pitch bend, platter = scratch.
                        bending = radius > size.width * 0.42f
                        lastTouchAngle = touchAngle(offset)
                        lastTime = System.currentTimeMillis()
                        velocity = 0f
                        if (!bending) {
                            scratching = true
                            onScratchStart()
                        }
                    },
                    onDragEnd = {
                        if (bending) onBendEnd() else {
                            scratching = false
                            onScratchEnd(velocity)
                        }
                    },
                    onDragCancel = {
                        if (bending) onBendEnd() else {
                            scratching = false
                            onScratchEnd(0f)
                        }
                    },
                ) { change, _ ->
                    change.consume()
                    val nowAngle = touchAngle(change.position)
                    var delta = nowAngle - lastTouchAngle
                    // Unwrap: continuous rotation, full turns either way.
                    while (delta > 180f) delta -= 360f
                    while (delta < -180f) delta += 360f
                    lastTouchAngle = nowAngle
                    val now = System.currentTimeMillis()
                    val dt = (now - lastTime).coerceAtLeast(1L)
                    lastTime = now
                    val instant = delta * 1000f / dt
                    velocity = velocity * 0.6f + instant * 0.4f
                    if (bending) {
                        onBend((1f + velocity / 2500f).coerceIn(0.92f, 1.08f))
                    } else {
                        angle += delta
                        onScratch(delta, velocity)
                    }
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(discSize).rotate(shownAngle)) {
                drawCircle(Color(0xFF111111))
                for (i in 1..6) {
                    drawCircle(
                        Color.White.copy(alpha = 0.10f),
                        radius = size.minDimension / 2f * (0.52f + i * 0.075f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5f),
                    )
                }
                // Marker dot so rotation and backspin read clearly.
                drawCircle(
                    Color.White.copy(alpha = 0.9f),
                    radius = 6f,
                    center = Offset(center.x, center.y - size.minDimension * 0.42f),
                )
            }
            if (artwork != null) {
                AsyncImage(
                    model = artwork,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(discSize * 0.44f).clip(CircleShape)
                        .rotate(shownAngle),
                )
            } else {
                Box(
                    Modifier.size(discSize * 0.44f).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) { Text("♪", color = MaterialTheme.colorScheme.onPrimary) }
            }
            Box(
                Modifier.size(12.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge,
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
