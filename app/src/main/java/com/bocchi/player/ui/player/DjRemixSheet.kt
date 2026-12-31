package com.bocchi.player.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.PlaybackParameters
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.bocchi.player.data.settings.AppSettings
import com.bocchi.player.playback.DjRemix
import com.bocchi.player.playback.DjStems
import com.bocchi.player.playback.DjCue
import com.bocchi.player.playback.DjSounds
import com.bocchi.player.playback.DjScratchBuffer
import com.bocchi.player.playback.DjScratchSound
import com.bocchi.player.playback.DjBrain
import com.bocchi.player.playback.SmartDj
import com.bocchi.player.playback.rememberMediaController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * DJ inside the player itself — not a sheet over it.
 *
 * The normal player transforms in place: its artwork backdrop,
 * typography and controls stay, the single artwork becomes two
 * vinyl decks side by side (A left, B right, like a controller),
 * and the mixer lives under them. Closing DJ returns the same
 * player to single-song form; minimizing is the player's own
 * chevron. Nothing modal, nothing that vanishes with the controls.
 *
 * Colours are Bocchi's identity (ink/coral/cyan), never the current
 * colour theme's primary — the Spotify-green sheet was the bug.
 */
// Bocchi player identity: blurred artwork fills the screen, white
// bold title, muted artist, slim glass pills/circles like the
// player's Best Part pill, 8D bar and star/... circles (white at
// 0.12-0.20 alpha, hairline rim). Accent/selected colours come
// from the app-wide theme (MaterialTheme.colorScheme — the same
// palette applied across the whole app), never DJ-only colours.
private val Ink = Color(0xFF101014)
private val Cloud = Color.White
private val Muted = Color.White.copy(alpha = 0.78f)
private val Glass = Color.White.copy(alpha = 0.13f)
private val GlassLine = Color.White.copy(alpha = 0.18f)

// 8dp grid, refined sizes: page 16, section gap 24, row gap 16/8,
// icon buttons 40, play 52, slider rows 36, pills 34, hot-cues 40.
private val PagePad = 16.dp
private val SectionGap = 24.dp
private val RowGap = 16.dp
private val IconBtn = 40.dp
private val PlayBtn = 48.dp

/** The player, transformed. Hosted inside the player sheet. */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun DjMixPlayerPage(onCloseDj: () -> Unit, onMinimize: () -> Unit) {
    val state by DjRemix.state.collectAsState()
    val gesture by SmartDj.gesture.collectAsState()
    val session by SmartDj.session.collectAsState()
    val analysisA by SmartDj.analysisAFlow.collectAsState()
    val analysisB by SmartDj.analysisBFlow.collectAsState()
    val stemStatus by DjStems.status.collectAsState()
    var djTab by remember { mutableStateOf(0) }
    var stemDeckB by remember { mutableStateOf(true) } // 0 Stems 1 Mix 2 FX 3 EQ 4 Cue
    val cue by DjCue.state.collectAsState()
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val controller = rememberMediaController()
    val scope = rememberCoroutineScope { Dispatchers.Main }
    val song = state.song
    var mainTempo by remember { mutableFloatStateOf(1f) }
    var mainPlaying by remember { mutableStateOf(false) }
    var mainLoaded by remember { mutableStateOf(false) }
    var mainTitle by remember { mutableStateOf<String?>(null) }
    var mainArtist by remember { mutableStateOf<String?>(null) }
    var mainArt by remember { mutableStateOf<String?>(null) }
    var mainAngle by remember { mutableFloatStateOf(0f) }
    var deckBAngle by remember { mutableFloatStateOf(0f) }
    var addHint by remember { mutableStateOf(false) }
    var scratchingAny by remember { mutableStateOf(false) }
    // Live positions for the two seek bars (A = main player,
    // B = remix deck). 250 ms keeps the thumbs honest without
    // recomposing the whole page every frame.
    var posA by remember { mutableLongStateOf(0L) }
    var durA by remember { mutableLongStateOf(0L) }
    var posB by remember { mutableLongStateOf(0L) }
    var durB by remember { mutableLongStateOf(0L) }
    LaunchedEffect(controller) {
        while (true) {
            mainPlaying = controller?.isPlaying == true
            mainLoaded = controller?.currentMediaItem != null
            controller?.mediaMetadata?.title?.toString()?.let { mainTitle = it }
            controller?.mediaMetadata?.artist?.toString()?.let { mainArtist = it }
            controller?.mediaMetadata?.artworkUri?.toString()?.let { mainArt = it }
            posA = controller?.currentPosition?.coerceAtLeast(0L) ?: 0L
            durA = controller?.duration?.takeIf { it > 0 } ?: 0L
            posB = DjRemix.positionMs().coerceAtLeast(0L)
            durB = DjRemix.durationMs()
            delay(250)
        }
    }
    // Pre-decode both decks so the first grab scratches the real song.
    LaunchedEffect(mainArt, song?.videoId) {
        DjScratchBuffer.preload(
            controller?.currentMediaItem?.localConfiguration?.uri?.toString(),
            emptyMap(), controller?.currentPosition ?: 0L,
        )
        DjScratchBuffer.preload(DjRemix.streamUri, DjRemix.streamHeaders, DjRemix.positionMs())
    }

    fun turnOff() {
        DjRemix.turnOff(context)
        mainTempo = 1f
        AppSettings.setDjModeEnabled(false)
        SmartDj.setEnabled(false)
        AppSettings.setSmartDjEnabled(false)
    }

    var scratchWasPlayingA by remember { mutableStateOf(false) }
    var pendingSeekA by remember { mutableLongStateOf(0L) }
    var lastSeekA by remember { mutableLongStateOf(0L) }
    var scratchWasPlayingB by remember { mutableStateOf(false) }
    var pendingSeekB by remember { mutableLongStateOf(0L) }
    var lastSeekB by remember { mutableLongStateOf(0L) }

    fun scratchSound(velocity: Float) {
        // Both layers: real-song PCM when decoded, synth always
        // underneath so a grab is never silent on device.
        DjScratchBuffer.updateVelocity(velocity)
        DjScratchSound.start()
        DjScratchSound.update(velocity)
    }
    fun releaseInertia(velocity: Float, resume: () -> Unit) {
        DjScratchBuffer.release()
        DjScratchSound.stop()
        if (velocity < -700f) {
            scope.launch {
                // Backspin with the real song if decoded, else quiet synth.
                val real = DjScratchBuffer.playBurst(
                    DjRemix.streamUri, DjRemix.streamHeaders,
                    DjRemix.positionMs(), 700,
                )
                if (!real) {
                    DjScratchSound.start()
                    var v = velocity.coerceAtLeast(-2400f)
                    while (v < -150f) { DjScratchSound.update(v); delay(60); v *= 0.82f }
                    DjScratchSound.stop()
                }
                resume()
            }
        } else resume()
    }

    Box(Modifier.fillMaxSize().background(Ink)) {
        // Smooth dark backdrop only: no artwork image at all, so
        // nothing pixelated can show through. A soft accent wash
        // from the app colour, fading to near-black.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(
                        scheme.primary.copy(alpha = 0.16f),
                        Color(0xFF0B0B10),
                        Color(0xFF050507),
                    ),
                ),
            ),
        )
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Clear 24dp gap between discs; never overlap.
            val discSize: Dp = ((maxWidth - PagePad * 2 - 24.dp) / 2).coerceIn(120.dp, 176.dp)
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = !scratchingAny)
                    .padding(horizontal = PagePad, vertical = RowGap),
            ) {
                // Player header: chevron, title, close-DJ.
                Row(Modifier.fillMaxWidth().height(IconBtn), verticalAlignment = Alignment.CenterVertically) {
                    CircleIcon(Icons.Rounded.ExpandMore, "Minimize", onMinimize)
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("DJ MIX", color = Muted, fontSize = 11.sp,
                            fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                        Text(
                            if (song == null) "Add a second song" else "Two songs, one mix",
                            color = Cloud, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        )
                    }
                    CircleIcon(Icons.Rounded.Close, "Close DJ") { turnOff(); onCloseDj() }
                }
                Spacer(Modifier.height(SectionGap))

                // ---- Two decks, side by side ----
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
                ) {
                    DeckColumn(
                        deckIndex = 0, gesture = gesture, accent = scheme.primary, label = "A",
                        title = mainTitle ?: "Nothing playing", artist = mainArtist ?: "",
                        artwork = mainArt, spinning = mainPlaying, discSize = discSize,
                        lockedAngle = mainAngle, empty = false, onEmptyTap = {},
                        onScratchStart = {
                            scratchingAny = true
                            scratchWasPlayingA = controller?.isPlaying == true
                            // Scratch overlays a PLAYING song: never pause,
                            // never seek (seek = buffering = stop). The hand
                            // bends the rate; the real-song PCM scratches
                            // on top; release eases back to tempo.
                            pendingSeekA = 0L
                            DjScratchBuffer.grab(
                                controller?.currentMediaItem?.localConfiguration?.uri?.toString(),
                                emptyMap(), controller?.currentPosition ?: 0L,
                            )
                            DjScratchSound.start()
                        },
                        onScratch = { _, rawVelocity ->
                            val velocity = rawVelocity * cue.sensitivity
                            scratchSound(velocity)
                            if (scratchWasPlayingA) {
                                val bend = (velocity / 200f).coerceIn(0.25f, 2f)
                                controller?.playbackParameters =
                                    PlaybackParameters((mainTempo * bend).coerceIn(0.2f, 2.5f))
                            }
                        },
                        onScratchEnd = { velocity ->
                            scratchingAny = false
                            pendingSeekA = 0L
                            val wasPlaying = scratchWasPlayingA
                            releaseInertia(velocity) {
                                // Song never stopped: just ease the bent
                                // rate back to tempo, seamlessly.
                                if (wasPlaying) scope.launch {
                                    var speed = (mainTempo * (velocity / 200f).coerceIn(0.25f, 2f))
                                        .coerceIn(0.2f, 2.5f)
                                    while (kotlin.math.abs(speed - mainTempo) > 0.03f) {
                                        speed += (mainTempo - speed) * 0.35f
                                        controller?.playbackParameters = PlaybackParameters(speed)
                                        delay(40)
                                    }
                                    controller?.playbackParameters = PlaybackParameters(mainTempo)
                                }
                            }
                        },
                        onBend = { bend ->
                            controller?.playbackParameters =
                                PlaybackParameters((mainTempo * bend).coerceIn(0.5f, 1.5f))
                        },
                        onBendEnd = { controller?.playbackParameters = PlaybackParameters(mainTempo) },
                    )
                    DeckColumn(
                        deckIndex = 1, gesture = gesture, accent = scheme.primary, label = "B",
                        title = song?.title ?: "Empty deck",
                        artist = song?.artist ?: "Tap to add a song",
                        artwork = song?.thumbnailUrl, spinning = state.playing,
                        discSize = discSize, lockedAngle = deckBAngle,
                        empty = song == null, onEmptyTap = { addHint = true },
                        onScratchStart = {
                            scratchingAny = true
                            scratchWasPlayingB = state.playing
                            DjRemix.beginScratch(); pendingSeekB = 0L
                            DjScratchBuffer.grab(
                                DjRemix.streamUri, DjRemix.streamHeaders, DjRemix.positionMs(),
                            )
                            DjScratchSound.start()
                        },
                        onScratch = { _, rawVelocity ->
                            val velocity = rawVelocity * cue.sensitivity
                            scratchSound(velocity)
                            if (scratchWasPlayingB) {
                                val bend = (velocity / 200f).coerceIn(0.25f, 2f)
                                DjRemix.setTempo(
                                    (state.tempo * bend).coerceIn(0.2f, 2.5f),
                                    keepState = true,
                                )
                            }
                        },
                        onScratchEnd = { velocity ->
                            scratchingAny = false
                            pendingSeekB = 0L
                            val wasPlaying = scratchWasPlayingB
                            releaseInertia(velocity) {
                                DjRemix.endScratch()
                                if (wasPlaying) scope.launch {
                                    var speed = (state.tempo * (velocity / 200f).coerceIn(0.25f, 2f))
                                        .coerceIn(0.2f, 2.5f)
                                    while (kotlin.math.abs(speed - state.tempo) > 0.03f) {
                                        speed += (state.tempo - speed) * 0.35f
                                        DjRemix.setTempo(speed, keepState = true)
                                        delay(40)
                                    }
                                    DjRemix.setTempo(state.tempo, keepState = true)
                                }
                            }
                        },
                        onBend = { bend ->
                            DjRemix.setTempo((state.tempo * bend).coerceIn(0.5f, 1.5f), keepState = true)
                        },
                        onBendEnd = { DjRemix.setTempo(state.tempo, keepState = true) },
                    )
                }
                if (addHint && song == null) {
                    Spacer(Modifier.height(RowGap))
                    // Tapping the empty disc explains, step by step, how
                    // the second song gets here. Glass card, dismissible.
                    Column(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .background(Glass)
                            .border(1.dp, GlassLine, RoundedCornerShape(24.dp))
                            .padding(16.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Add the second song",
                                color = Cloud, fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                Modifier.size(28.dp).clip(CircleShape)
                                    .background(Glass)
                                    .border(1.dp, GlassLine, CircleShape)
                                    .clickable { addHint = false },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Rounded.Close, "Dismiss", tint = Cloud,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "1. Go to any song — Home, search, or a playlist.\n" +
                                "2. Long-press the song.\n" +
                                "3. Choose “DJ Remix”.\n" +
                                "It lands on deck B and the mix starts by itself.",
                            color = Muted, fontSize = 14.sp, lineHeight = 20.sp,
                        )
                        Spacer(Modifier.height(RowGap))
                        Box(
                            Modifier.height(36.dp).clip(RoundedCornerShape(18.dp))
                                .background(scheme.primary)
                                .clickable { addHint = false }
                                .padding(horizontal = 20.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "Got it", color = scheme.onPrimary, fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(28.dp), contentAlignment = Alignment.Center) {
                when {
                    state.loading -> Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(color = Cloud, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Loading deck B…", color = Muted, fontSize = 13.sp)
                    }
                    state.error != null -> Text(
                        state.error.orEmpty(), color = Cloud, fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                    else -> Spacer(Modifier.height(1.dp))
                }
                }

                Spacer(Modifier.height(RowGap))
                // Transport: cue 48 / play 64 per deck, sync 48 centre.
                Row(
                    Modifier.fillMaxWidth().height(PlayBtn),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TransportRow(
                        accent = scheme.primary,
                        playing = mainPlaying,
                        enabled = mainLoaded,
                        onPlayPause = {
                            if (controller?.isPlaying == true) controller.pause() else controller?.play()
                        },
                        onCue = { controller?.seekTo(0) },
                    )
                    // Middle sync: a slim glass capsule, accent ring,
                    // icon over a tiny label — centred between decks.
                    Column(
                        Modifier.width(48.dp).height(44.dp)
                            .alpha(if (song != null) 1f else 0.38f)
                            .clip(RoundedCornerShape(16.dp)).background(Glass)
                            .border(1.dp, GlassLine, RoundedCornerShape(16.dp))
                            .clickable(enabled = song != null) { DjRemix.syncToMain(mainTempo) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.Rounded.Sync, "Sync tempo", tint = Cloud,
                            modifier = Modifier.size(18.dp))
                        Text("SYNC", color = Muted, fontSize = 8.sp,
                            fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    }
                    TransportRow(
                        accent = scheme.primary,
                        playing = state.playing,
                        enabled = song != null,
                        onPlayPause = { DjRemix.togglePlay() },
                        onCue = { DjRemix.restart() },
                    )
                }

                Spacer(Modifier.height(RowGap))
                // Progress / seek for BOTH songs, full width so the
                // timing of each deck can be lined up precisely.
                // Dragging previews the target time; the seek lands
                // on release (no buffering storm mid-drag).
                DeckSeekBar(
                    label = "A", positionMs = posA, durationMs = durA,
                    enabled = mainLoaded && durA > 0,
                    onSeek = { target ->
                        controller?.seekTo(target)
                        posA = target
                    },
                )
                DeckSeekBar(
                    label = "B", positionMs = posB, durationMs = durB,
                    enabled = song != null && durB > 0,
                    onSeek = { target ->
                        DjRemix.seekB(target)
                        posB = target
                    },
                )

                Spacer(Modifier.height(RowGap))
                // Crossfader: 48dp row, A/B labels in 24dp columns.
                Row(
                    Modifier.fillMaxWidth().height(40.dp)
                        .alpha(if (song != null) 1f else 0.38f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("A", color = Muted, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.width(24.dp), textAlign = TextAlign.Center)
                    var crossDrag by remember { mutableStateOf<Float?>(null) }
                    Slider(
                        enabled = song != null,
                        value = crossDrag ?: state.crossfade,
                        onValueChange = { crossDrag = it; controller?.volume = DjRemix.setCrossfade(it) },
                        onValueChangeFinished = { crossDrag = null },
                        valueRange = -1f..1f,
                        colors = SliderDefaults.colors(
                            thumbColor = Cloud, activeTrackColor = scheme.primary,
                            inactiveTrackColor = Color.White.copy(alpha = 0.22f),
                        ),
                        thumb = {
                            Box(Modifier.size(18.dp).clip(CircleShape).background(Cloud)
                                .border(1.dp, GlassLine, CircleShape))
                        },
                        track = { pos ->
                            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                                .background(Color.White.copy(alpha = 0.22f))) {
                                Box(Modifier.fillMaxWidth(pos.valueRange.let {
                                    ((pos.value - it.start) / (it.endInclusive - it.start)).coerceIn(0f, 1f)
                                }).height(4.dp).background(scheme.primary))
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    Text("B", color = Muted, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.width(24.dp), textAlign = TextAlign.Center)
                }

                Spacer(Modifier.height(RowGap))
                // START DJ (48) + AI status, one aligned row. No fixed
                // height: the status wraps to two full lines beside the
                // button instead of clipping at the right edge.
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // START DJ: one flat accent pill, icon + text.
                    // No gradient, no glow, no nested circle.
                    Row(
                        Modifier.height(44.dp).clip(RoundedCornerShape(22.dp))
                            .background(scheme.primary)
                            .clickable {
                                if (session.running) SmartDj.stopSession()
                                else {
                                    AppSettings.setDjModeEnabled(true)
                                    AppSettings.setSmartDjEnabled(true)
                                    SmartDj.startSession(context)
                                }
                            }
                            .padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (session.running) Icons.Rounded.Stop
                            else Icons.Rounded.AutoAwesome,
                            if (session.running) "Stop DJ" else "Start DJ",
                            tint = scheme.onPrimary, modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (session.running) "STOP DJ" else "START DJ",
                            color = scheme.onPrimary, fontSize = 13.sp,
                            fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    // AI Remix: performed remix of the two loaded
                    // songs. Calm glass pill; accent only while on.
                    Row(
                        Modifier.height(44.dp).clip(RoundedCornerShape(22.dp))
                            .background(if (session.remixing) scheme.primary else Glass)
                            .border(1.dp, GlassLine, RoundedCornerShape(22.dp))
                            .clickable {
                                if (session.remixing) SmartDj.stopAiRemix()
                                else if (song == null) addHint = true
                                else {
                                    AppSettings.setDjModeEnabled(true)
                                    AppSettings.setSmartDjEnabled(true)
                                    SmartDj.startAiRemix(context)
                                }
                            }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (session.remixing) Icons.Rounded.Stop
                            else Icons.Rounded.AutoAwesome,
                            "AI Remix",
                            tint = if (session.remixing) scheme.onPrimary else Cloud,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "AI Remix",
                            color = if (session.remixing) scheme.onPrimary else Cloud,
                            fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text(
                    when {
                        session.remixing -> "AI Remix — ${session.status.label.lowercase()}"
                        session.running -> buildString {
                            append(session.status.label); append(" · ")
                            append(session.energyStage.label)
                            if (session.nextTitle.isNotBlank()) {
                                append(" · next: ${session.nextTitle}")
                            }
                        }
                        song == null -> "Choose the second song to start the mix"
                        state.loading -> "Loading deck B — blending in…"
                        analysisB == null -> "Mixing — reading both songs…"
                        else -> "Mixing — " +
                            "${analysisA?.bpm?.toInt() ?: "—"} / " +
                            "${analysisB?.bpm?.toInt() ?: "—"} BPM"
                    },
                    color = Muted, fontSize = 13.sp, lineHeight = 18.sp,
                    softWrap = true, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().height(32.dp),
                )
                Spacer(Modifier.height(SectionGap))
                // Personality pills: five equal 40dp pills, 8dp gaps.
                FlowRow(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DjBrain.Personality.entries.forEach { personality ->
                        val selected = session.personality == personality
                        Box(
                            Modifier.height(34.dp).clip(RoundedCornerShape(17.dp))
                                .background(if (selected) scheme.primary else Glass)
                                .border(1.dp, GlassLine, RoundedCornerShape(17.dp))
                                .clickable { SmartDj.setPersonality(personality) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(personality.label,
                                color = if (selected) scheme.onPrimary else Cloud,
                                fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, softWrap = false,
                                modifier = Modifier.padding(horizontal = 14.dp))
                        }
                    }
                }

                Spacer(Modifier.height(SectionGap))
                // Practical one-handed layout: one compact section at
                // a time behind a segmented control — no endless
                // slider list to scroll through mid-mix.
                Row(Modifier.fillMaxWidth().height(40.dp)
                    .clip(RoundedCornerShape(20.dp)).background(Glass)
                    .border(1.dp, GlassLine, RoundedCornerShape(20.dp))
                    .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("Stems", "Mix", "FX", "EQ", "Cue").forEachIndexed { i, label ->
                        Box(Modifier.weight(1f).fillMaxSize()
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (djTab == i) scheme.primary else Color.Transparent)
                            .clickable { djTab = i },
                            contentAlignment = Alignment.Center) {
                            Text(label, color = if (djTab == i) scheme.onPrimary else Cloud,
                                fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.height(RowGap))
                when (djTab) {
                    0 -> SliderCard(if (stemDeckB) "VOCALS / MUSIC \u00b7 B" else "VOCALS / MUSIC \u00b7 A") {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(false to "Deck A", true to "Deck B").forEach { (isB, label) ->
                                Box(Modifier.weight(1f).height(36.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(if (stemDeckB == isB) scheme.primary else Glass)
                                    .border(1.dp, GlassLine, RoundedCornerShape(18.dp))
                                    .clickable { stemDeckB = isB },
                                    contentAlignment = Alignment.Center) {
                                    Text(label, color = if (stemDeckB == isB) scheme.onPrimary else Cloud,
                                        fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        Text(
                            when (val st = stemStatus) {
                                is DjStems.Status.Separating ->
                                    "Separating singer from melody\u2026 ${st.percent}%"
                                DjStems.Status.Ready -> "Real stems ready \u2014 singer and melody apart"
                                is DjStems.Status.Failed -> "Stem separation unavailable \u2014 basic split"
                                DjStems.Status.Idle ->
                                    if (song == null) "Add deck B to separate its stems"
                                    else "Preparing stem separation\u2026"
                            },
                            color = Muted, fontSize = 12.sp,
                        )
                        if (stemDeckB) {
                            MixSlider("Vocals B", state.vocals, 0f..1f, enabled = song != null) { DjRemix.setVocals(it) }
                            MixSlider("Music B", state.music, 0f..1f, enabled = song != null) { DjRemix.setMusic(it) }
                        } else {
                            MixSlider("Vocals A", state.vocalsA, 0f..1f) { DjRemix.setVocalsA(it) }
                            MixSlider("Music A", state.musicA, 0f..1f) { DjRemix.setMusicA(it) }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                "Full" to (1f to 1f),
                                "Karaoke" to (0f to 1f),
                                "Acapella" to (1f to 0f),
                            ).forEach { (label, gains) ->
                                Box(Modifier.weight(1f).height(36.dp)
                                    .alpha(if (song != null) 1f else 0.38f)
                                    .clip(RoundedCornerShape(18.dp)).background(Glass)
                                    .border(1.dp, GlassLine, RoundedCornerShape(18.dp))
                                    .clickable(enabled = song != null || !stemDeckB) {
                                        if (stemDeckB) {
                                            DjRemix.setVocals(gains.first)
                                            DjRemix.setMusic(gains.second)
                                        } else {
                                            DjRemix.setVocalsA(gains.first)
                                            DjRemix.setMusicA(gains.second)
                                        }
                                    },
                                    contentAlignment = Alignment.Center) {
                                    Text(label, color = Cloud, fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                    1 -> {
                        SliderCard("MIX") {
                            MixSlider("Tempo A", mainTempo, 0.5f..1.5f) {
                                mainTempo = it
                                controller?.playbackParameters = PlaybackParameters(it)
                            }
                            MixSlider("Tempo B", state.tempo, 0.5f..1.5f, enabled = song != null) { DjRemix.setTempo(it) }
                            MixSlider("Volume A", state.volumeA, 0f..1f) { DjRemix.setVolumeA(it) }
                            MixSlider("Volume B", state.volume, 0f..1f, enabled = song != null) { DjRemix.setVolume(it) }
                        }
                        ToggleRow("Loop B", state.loop, "Cut curve", state.cutCurve,
                            { DjRemix.setLoop(it) }, { DjRemix.setCutCurve(it) },
                            enabled1 = song != null, enabled2 = song != null)
                        ToggleRow("Keylock", state.keylock, "Slip", state.slip,
                            { DjRemix.setKeylock(it) }, { DjRemix.setSlip(it) },
                            enabled1 = song != null, enabled2 = song != null)
                        Spacer(Modifier.height(8.dp))
                        SectionLabel("LOOP ROLL \u00b7 HOLD")
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth().height(40.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1, 2, 4).forEach { beats ->
                                Box(Modifier.weight(1f).height(40.dp)
                                    .alpha(if (song != null) 1f else 0.38f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (state.loopRollBeats == beats) scheme.primary else Glass)
                                    .border(1.dp, GlassLine, RoundedCornerShape(14.dp))
                                    .pointerInput(song, beats) {
                                        if (song == null) return@pointerInput
                                        detectTapGestures(onPress = {
                                            DjRemix.startLoopRoll(beats)
                                            tryAwaitRelease()
                                            DjRemix.stopLoopRoll()
                                        })
                                    },
                                    contentAlignment = Alignment.Center) {
                                    Text("$beats beat" + if (beats > 1) "s" else "",
                                        color = if (state.loopRollBeats == beats) scheme.onPrimary else Cloud,
                                        fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        SectionLabel("HOT CUES \u00b7 B")
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth().height(40.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.cues.forEachIndexed { index, cue ->
                                Box(Modifier.weight(1f).height(40.dp)
                                    .alpha(if (song != null) 1f else 0.38f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (cue == null) Glass else scheme.primary)
                                    .border(1.dp, GlassLine, RoundedCornerShape(14.dp))
                                    .combinedClickable(
                                        enabled = song != null,
                                        onClick = { DjRemix.jumpCue(index) },
                                        onLongClick = { DjRemix.setCue(index) }),
                                    contentAlignment = Alignment.Center) {
                                    Text("${index + 1}",
                                        color = if (cue == null) Muted else scheme.onPrimary,
                                        fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                }
                            }
                        }
                    }
                    2 -> {
                        SliderCard("EFFECTS \u00b7 B") {
                            MixSlider("Echo", state.echo, 0f..1f, enabled = song != null) { DjRemix.setEcho(it) }
                            MixSlider("Reverb", state.reverb, 0f..1f, enabled = song != null) { DjRemix.setReverb(it) }
                            MixSlider("Filter", state.filter, 0f..1f, enabled = song != null) { DjRemix.setFilter(it) }
                            MixSlider("High-pass", state.highPass, 0f..1f, enabled = song != null) { DjRemix.setHighPass(it) }
                            MixSlider("Flanger", state.flanger, 0f..1f, enabled = song != null) { DjRemix.setFlanger(it) }
                            MixSlider("Beat repeat", state.beatRepeat, 0f..1f, enabled = song != null) { DjRemix.setBeatRepeat(it) }
                        }
                        SliderCard("DJ SOUNDS") {
                            FlowRow(Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                DjSounds.pads.forEach { pad ->
                                    Box(Modifier.height(38.dp)
                                        .clip(RoundedCornerShape(19.dp)).background(Glass)
                                        .border(1.dp, GlassLine, RoundedCornerShape(19.dp))
                                        .clickable { DjSounds.play(pad) },
                                        contentAlignment = Alignment.Center) {
                                        Text(pad, color = Cloud, fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 16.dp))
                                    }
                                }
                            }
                        }
                        ToggleRow("Scratch", session.scratchEnabled, "Effects", session.effectsEnabled,
                            { SmartDj.setScratchEnabled(it) }, { SmartDj.setEffectsEnabled(it) })
                    }
                    3 -> SliderCard("EQ \u00b7 B") {
                        MixSlider("Low", state.eqLow, 0f..1f, enabled = song != null) { DjRemix.setEqLow(it) }
                        MixSlider("Mid", state.eqMid, 0f..1f, enabled = song != null) { DjRemix.setEqMid(it) }
                        MixSlider("High", state.eqHigh, 0f..1f, enabled = song != null) { DjRemix.setEqHigh(it) }
                    }
                    else -> {
                        SliderCard("HEADPHONE CUE") {
                            Text(
                                when (cue.mode) {
                                    DjCue.Mode.OFF -> "Split cue off — both decks in both ears"
                                    DjCue.Mode.SPLIT -> "Left ear: master A \u00b7 Right ear: cue " + if (cue.cueIsB) "B" else "A"
                                    DjCue.Mode.REVERSE -> "Left ear: cue " + (if (cue.cueIsB) "B" else "A") + " \u00b7 Right ear: master"
                                    DjCue.Mode.CUE_ONLY -> "Cue deck only, both ears"
                                    DjCue.Mode.BLEND -> "Master and cue blended in both ears"
                                },
                                color = Muted, fontSize = 12.sp,
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                DjCue.Mode.entries.forEach { mode ->
                                    Box(Modifier.weight(1f).height(36.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(if (cue.mode == mode) scheme.primary else Glass)
                                        .border(1.dp, GlassLine, RoundedCornerShape(18.dp))
                                        .clickable { DjCue.setMode(mode) },
                                        contentAlignment = Alignment.Center) {
                                        Text(mode.label, color = if (cue.mode == mode) scheme.onPrimary else Cloud,
                                            fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(true to "Cue deck B", false to "Cue deck A").forEach { (isB, label) ->
                                    Box(Modifier.weight(1f).height(36.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(if (cue.cueIsB == isB) scheme.primary else Glass)
                                        .border(1.dp, GlassLine, RoundedCornerShape(18.dp))
                                        .clickable { DjCue.setCueIsB(isB) },
                                        contentAlignment = Alignment.Center) {
                                        Text(label, color = if (cue.cueIsB == isB) scheme.onPrimary else Cloud,
                                            fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            MixSlider("Cue volume", cue.cueVolume, 0f..1f) { DjCue.setCueVolume(it) }
                            MixSlider("Blend", cue.blend, 0f..1f) { DjCue.setBlend(it) }
                            MixSlider("Jog sensitivity", cue.sensitivity / 2f, 0.25f..1f) {
                                DjCue.setSensitivity(it * 2f)
                            }
                            Text(
                                "Needs stereo headphones. Mono speakers and some Bluetooth routes mix both ears together.",
                                color = Muted, fontSize = 11.sp,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        SectionLabel("TURNTABLE \u00b7 B")
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth().height(40.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Backspin B" to { DjRemix.backspin() },
                                   "Brake B" to { DjRemix.brake() }).forEach { (label, act) ->
                                Box(Modifier.weight(1f).height(40.dp)
                                    .alpha(if (song != null) 1f else 0.38f)
                                    .clip(RoundedCornerShape(14.dp)).background(Glass)
                                    .border(1.dp, GlassLine, RoundedCornerShape(14.dp))
                                    .clickable(enabled = song != null) { act() },
                                    contentAlignment = Alignment.Center) {
                                    Text(label, color = Cloud, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(RowGap))
                // Reset everything to defaults in one tap.
                Box(Modifier.fillMaxWidth().height(44.dp)
                    .clip(RoundedCornerShape(22.dp)).background(Glass)
                    .border(1.dp, GlassLine, RoundedCornerShape(22.dp))
                    .clickable {
                        DjRemix.resetDefaults()
                        SmartDj.setScratchEnabled(true)
                        SmartDj.setEffectsEnabled(true)
                        mainTempo = 1f
                        controller?.playbackParameters = PlaybackParameters.DEFAULT
                        controller?.volume = 1f
                    },
                    contentAlignment = Alignment.Center) {
                    Text("Reset to defaults", color = Cloud, fontSize = 14.sp,
                        fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(RowGap))
                // BPM / key + take over, one 24dp line.
                Row(Modifier.fillMaxWidth().height(24.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "A ${analysisA?.let { "${it.bpm.toInt()} BPM · ${it.keyName}" } ?: "—"}" +
                            "    B ${analysisB?.let { "${it.bpm.toInt()} BPM · ${it.keyName}" } ?: "—"}",
                        color = Muted, fontSize = 13.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    if (session.running) {
                        Text("Take over", color = Cloud, fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { SmartDj.manualTakeover() })
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Grab a disc to scratch — full turns, real song sound. " +
                        "Outer ring pitch-bends. Long-press a cue pad to set it.",
                    color = Muted, fontSize = 12.sp,
                )
                Spacer(Modifier.height(SectionGap))
            }
        }
    }
}

@Composable
private fun CircleIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(IconBtn).clip(CircleShape).background(Glass)
            .border(1.dp, GlassLine, CircleShape).clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = Cloud, modifier = Modifier.size(20.dp)) }
}

@Composable
private fun DeckTag(letter: String, accent: Color) {
    Box(
        Modifier.size(28.dp).clip(CircleShape).background(Glass)
            .border(1.dp, GlassLine, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Text(letter, color = Cloud, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
}

@Composable
private fun TransportRow(
    accent: Color, playing: Boolean, onPlayPause: () -> Unit, onCue: () -> Unit,
    enabled: Boolean = true,
) {
    // Compact enough that CUE+play, SYNC, CUE+play fit a 320dp screen
    // inside the 16dp page padding (44+8+48 per deck, 48 sync, 8 gaps).
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.alpha(if (enabled) 1f else 0.38f),
    ) {
        Box(
            Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(Glass)
                .border(1.dp, GlassLine, RoundedCornerShape(18.dp))
                .clickable(enabled = enabled) { onCue() }.padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) { Text("CUE", color = Cloud, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.width(8.dp))
        // Calm glass play: one circle, one hairline. Accent only
        // as a faint tint while playing — no ring, no double core.
        Box(
            Modifier.size(PlayBtn).clip(CircleShape)
                .background(
                    if (playing) accent.copy(alpha = 0.20f) else Glass,
                )
                .border(1.dp, GlassLine, CircleShape)
                .clickable(enabled = enabled) { onPlayPause() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (playing) "Pause" else "Play", tint = Cloud,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun ToggleRow(
    label1: String, checked1: Boolean, label2: String, checked2: Boolean,
    onChange1: (Boolean) -> Unit, onChange2: (Boolean) -> Unit,
    enabled1: Boolean = true, enabled2: Boolean = true,
) {
    Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label1, color = Cloud, fontSize = 14.sp,
            modifier = Modifier.width(80.dp).alpha(if (enabled1) 1f else 0.38f))
        Switch(checked = checked1, onCheckedChange = onChange1, enabled = enabled1,
            modifier = Modifier.scale(0.85f),
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                uncheckedThumbColor = Muted, uncheckedTrackColor = Glass,
                uncheckedBorderColor = GlassLine))
        Spacer(Modifier.weight(1f))
        Text(label2, color = Cloud, fontSize = 14.sp,
            modifier = Modifier.width(80.dp).alpha(if (enabled2) 1f else 0.38f))
        Switch(checked = checked2, onCheckedChange = onChange2, enabled = enabled2,
            modifier = Modifier.scale(0.85f),
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                uncheckedThumbColor = Muted, uncheckedTrackColor = Glass,
                uncheckedBorderColor = GlassLine))
    }
}

private fun formatDeckTime(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/**
 * One deck's progress bar: A/B tag, elapsed, seek slider, total.
 * While dragging, the elapsed label previews the target time and
 * the seek is applied once, on release. [compact] is the mini
 * player's slim variant (no total, shorter row).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeckSeekBar(
    label: String,
    positionMs: Long,
    durationMs: Long,
    enabled: Boolean,
    compact: Boolean = false,
    onSeek: (Long) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var dragFraction by remember(label) { mutableStateOf<Float?>(null) }
    val liveFraction = if (durationMs > 0)
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val shownFraction = dragFraction ?: liveFraction
    val shownMs = if (durationMs > 0) (shownFraction * durationMs).toLong() else 0L
    Row(
        Modifier.fillMaxWidth().height(if (compact) 24.dp else 36.dp)
            .alpha(if (enabled) 1f else 0.38f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Muted, fontSize = if (compact) 11.sp else 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(20.dp), textAlign = TextAlign.Center)
        Text(
            formatDeckTime(shownMs), color = Cloud,
            fontSize = if (compact) 11.sp else 12.sp,
            modifier = Modifier.width(if (compact) 36.dp else 44.dp),
            textAlign = TextAlign.End,
        )
        Slider(
            enabled = enabled,
            value = shownFraction,
            onValueChange = { dragFraction = it },
            onValueChangeFinished = {
                dragFraction?.let { fraction ->
                    if (durationMs > 0) onSeek((fraction * durationMs).toLong())
                }
                dragFraction = null
            },
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(
                thumbColor = Cloud, activeTrackColor = scheme.primary,
                inactiveTrackColor = Color.White.copy(alpha = 0.22f),
            ),
            thumb = {
                Box(Modifier.size(if (compact) 12.dp else 16.dp).clip(CircleShape)
                    .background(Cloud).border(1.dp, GlassLine, CircleShape))
            },
            track = { pos ->
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.22f))) {
                    Box(Modifier.fillMaxWidth(pos.value.coerceIn(0f, 1f))
                        .height(4.dp).background(scheme.primary))
                }
            },
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        if (!compact) {
            Text(
                if (durationMs > 0) formatDeckTime(durationMs) else "--:--",
                color = Muted, fontSize = 12.sp,
                modifier = Modifier.width(44.dp),
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    // Generous line height + padding: 11sp in a 16dp box clipped
    // the caps on device.
    Text(
        text, color = Muted, fontSize = 11.sp, letterSpacing = 2.sp,
        lineHeight = 16.sp, maxLines = 1, softWrap = false,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}

@Composable
private fun SliderCard(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(bottom = 8.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Glass.copy(alpha = 0.55f))
            .border(1.dp, GlassLine, RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        SectionLabel(title)
        content()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MixSlider(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>,
    enabled: Boolean = true,
    onChange: (Float) -> Unit,
) {
    var dragValue by remember { mutableStateOf<Float?>(null) }
    val shown = dragValue ?: value
    Row(
        Modifier.fillMaxWidth().height(32.dp).alpha(if (enabled) 1f else 0.38f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Muted, fontSize = 12.sp, maxLines = 1, modifier = Modifier.width(76.dp))
        Slider(
            enabled = enabled,
            value = shown,
            onValueChange = { dragValue = it; onChange(it) },
            onValueChangeFinished = { dragValue = null },
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = Cloud,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = Color.White.copy(alpha = 0.18f),
            ),
            thumb = {
                Box(Modifier.size(16.dp).clip(CircleShape).background(Cloud)
                    .border(1.dp, GlassLine, CircleShape))
            },
            track = { pos ->
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.18f))) {
                    Box(Modifier.fillMaxWidth(pos.valueRange.let {
                        ((pos.value - it.start) / (it.endInclusive - it.start)).coerceIn(0f, 1f)
                    }).height(4.dp).background(MaterialTheme.colorScheme.primary))
                }
            },
            // End padding keeps the thumb at 100% clear of the value.
            modifier = Modifier.weight(1f).padding(end = 8.dp),
        )
        Text("${(shown * 100).toInt()}%", color = Cloud, fontSize = 13.sp,
            modifier = Modifier.width(44.dp).padding(start = 4.dp),
            textAlign = TextAlign.End)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DeckColumn(
    deckIndex: Int, gesture: SmartDj.Gesture, accent: Color, label: String,
    title: String, artist: String, artwork: String?, spinning: Boolean,
    discSize: Dp, lockedAngle: Float, empty: Boolean, onEmptyTap: () -> Unit,
    onScratchStart: () -> Unit, onScratch: (Float, Float) -> Unit,
    onScratchEnd: (Float) -> Unit, onBend: (Float) -> Unit, onBendEnd: () -> Unit,
) {
    var angle by remember { mutableFloatStateOf(0f) }
    var scratching by remember { mutableStateOf(false) }
    // Release velocity (deg/s) decaying to 33rpm (200 deg/s).
    var releaseVel by remember { mutableFloatStateOf(200f) }
    val gestureOffset = remember { Animatable(0f) }
    LaunchedEffect(spinning, scratching) {
        var last = 0L
        // Spin-up from rest / inertia after release: speed eases
        // to 200 deg/s (33⅓ rpm), angle never jumps.
        var speed = if (spinning) releaseVel.coerceIn(-2400f, 2400f) else 0f
        while (!scratching && (spinning || kotlin.math.abs(speed) > 2f)) {
            withFrameMillis { frame ->
                if (last != 0L) {
                    val dt = (frame - last).coerceIn(1L, 100L)
                    val target = if (spinning) 200f else 0f
                    speed += (target - speed) * (dt / 450f).coerceAtMost(1f)
                    angle += speed * dt / 1000f
                }
                last = frame
            }
        }
        releaseVel = 200f
    }
    // Never snap to lockedAngle: pause used to teleport the disc.
    // Angle is continuous; spin-up/inertia below own its speed.
    LaunchedEffect(gesture.id) {
        if (gesture.id == 0L || gesture.deck != deckIndex || scratching) return@LaunchedEffect
        when (gesture.kind) {
            SmartDj.GestureKind.SCRATCH -> gestureOffset.animateTo(
                0f, keyframes {
                    durationMillis = 900
                    0f at 0; -80f at 180; 60f at 360; -45f at 540; 25f at 720; 0f at 900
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
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(discSize)) {
        Box(
            Modifier.size(discSize)
                .then(
                    if (empty) Modifier.clickable { onEmptyTap() } else Modifier.pointerInput(empty, artwork) {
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
                                val radius = hypot(offset.x - size.width / 2f, offset.y - size.height / 2f)
                                bending = radius > size.width * 0.42f
                                lastTouchAngle = touchAngle(offset)
                                lastTime = System.currentTimeMillis()
                                velocity = 0f
                                if (!bending) { scratching = true; onScratchStart() }
                            },
                            onDragEnd = {
                                if (bending) onBendEnd() else {
                                    releaseVel = velocity; scratching = false
                                    onScratchEnd(velocity)
                                }
                            },
                            onDragCancel = {
                                if (bending) onBendEnd() else {
                                    releaseVel = 200f; scratching = false
                                    onScratchEnd(0f)
                                }
                            },
                        ) { change, _ ->
                            change.consume()
                            val nowAngle = touchAngle(change.position)
                            var delta = nowAngle - lastTouchAngle
                            while (delta > 180f) delta -= 360f
                            while (delta < -180f) delta += 360f
                            lastTouchAngle = nowAngle
                            val now = System.currentTimeMillis()
                            val dt = (now - lastTime).coerceAtLeast(1L)
                            lastTime = now
                            velocity = velocity * 0.6f + (delta * 1000f / dt) * 0.4f
                            if (bending) {
                                onBend((1f + velocity / 2500f).coerceIn(0.92f, 1.08f))
                            } else {
                                angle += delta
                                onScratch(delta, velocity)
                            }
                        }
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            // A real LP, like the old record players: black vinyl,
            // fine grooves with track bands, paper label in the
            // middle, small spindle hole dead centre. No dots.
            Canvas(Modifier.size(discSize).graphicsLayer { rotationZ = shownAngle }) {
                val r = size.minDimension / 2f
                val c = center
                // Vinyl body, slightly lighter toward the label.
                drawCircle(
                    Brush.radialGradient(
                        listOf(Color(0xFF1A1A1E), Color(0xFF0B0B0D), Color(0xFF050506)),
                        center = c, radius = r,
                    ),
                    radius = r,
                )
                // Lead-in groove at the edge.
                drawCircle(
                    Color.White.copy(alpha = 0.05f), radius = r * 0.965f,
                    style = Stroke(width = r * 0.012f),
                )
                // Fine grooves between the big artwork label
                // (0.29r) and the edge, wider smooth track bands
                // between songs. Quiet alphas — no harsh lines.
                var groove = 0.37f
                var band = 0
                while (groove < 0.95f) {
                    val inBandGap = band % 9 == 8
                    if (!inBandGap) {
                        drawCircle(
                            Color.White.copy(alpha = if (band % 3 == 0) 0.045f else 0.025f),
                            radius = r * groove,
                            style = Stroke(width = 1f),
                        )
                    }
                    groove += 0.016f
                    band++
                }
                // Run-out / dead wax: smooth ring before the label.
                drawCircle(
                    Color.White.copy(alpha = 0.04f), radius = r * 0.335f,
                    style = Stroke(width = r * 0.04f),
                )
                // Edge: one faint hairline, nothing harsh.
                drawCircle(
                    Color.White.copy(alpha = 0.07f), radius = r * 0.995f,
                    style = Stroke(width = 1f),
                )
            }
            // Artwork label: big, 58% of the disc, song picture clear.
            if (empty) {
                Column(
                    Modifier.size(discSize * 0.58f).clip(CircleShape)
                        .background(Color(0xFF17171B))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(Icons.Rounded.Add, "Add song", tint = Cloud,
                        modifier = Modifier.size(24.dp))
                    Text("Add song", color = Cloud, fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold)
                }
            } else if (artwork != null) {
                AsyncImage(
                    model = artwork, contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(discSize * 0.58f).clip(CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                        .graphicsLayer { rotationZ = shownAngle },
                )
            } else {
                Box(
                    Modifier.size(discSize * 0.58f).clip(CircleShape)
                        .background(Color(0xFF232328))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Text("♪", color = Cloud, fontSize = 22.sp) }
            }
            // Spindle hole: small, clean, exactly in the centre.
            Box(
                Modifier.align(Alignment.Center).size(7.dp).clip(CircleShape)
                    .background(Color.Black)
                    .border(0.5.dp, Color.White.copy(alpha = 0.30f), CircleShape),
            )
            // Tag fully inside disc bounds, above vinyl.
            Box(
                Modifier.align(Alignment.TopStart).padding(4.dp).zIndex(2f),
            ) { DeckTag(label, accent) }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            title, color = Cloud, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().height(32.dp), lineHeight = 24.sp,
        )
        Text(
            artist, color = Muted, fontSize = 13.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().height(26.dp), lineHeight = 20.sp,
        )
    }
}

/** DJ mini replaces the normal mini while DJ mode is on with a deck B. */
@Composable
fun djMiniActive(): Boolean {
    // A loaded deck B *is* DJ mode, whatever the settings toggle says:
    // gating on the toggle left the normal single-song mini showing.
    val state by DjRemix.state.collectAsState()
    return state.song != null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DjMiniPlayer(onExpand: () -> Unit, modifier: Modifier = Modifier, titleA: String? = null, artA: String? = null) {
    val state by DjRemix.state.collectAsState()
    val session by SmartDj.session.collectAsState()
    val scheme = MaterialTheme.colorScheme
    var crossDrag by remember { mutableStateOf<Float?>(null) }
    var polledTitleA by remember { mutableStateOf<String?>(null) }
    var polledArtA by remember { mutableStateOf<String?>(null) }
    // The mini button runs the whole mix, so its icon follows
    // either deck, not just deck B.
    var eitherPlaying by remember { mutableStateOf(false) }
    var miniPosA by remember { mutableLongStateOf(0L) }
    var miniDurA by remember { mutableLongStateOf(0L) }
    var miniPosB by remember { mutableLongStateOf(0L) }
    var miniDurB by remember { mutableLongStateOf(0L) }
    LaunchedEffect(state.song?.videoId) {
        while (true) {
            DjRemix.mainTitle()?.let { polledTitleA = it }
            DjRemix.mainArtwork()?.let { polledArtA = it }
            eitherPlaying = DjRemix.eitherPlaying()
            miniPosA = DjRemix.mainPositionMs().coerceAtLeast(0L)
            miniDurA = DjRemix.mainDurationMs()
            miniPosB = DjRemix.positionMs().coerceAtLeast(0L)
            miniDurB = DjRemix.durationMs()
            delay(500)
        }
    }
    val shownTitleA = titleA ?: polledTitleA
    val shownArtA = artA ?: polledArtA
    Column(
        modifier.fillMaxWidth().padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(24.dp)).background(Ink.copy(alpha = 0.92f))
            .border(1.dp, GlassLine, RoundedCornerShape(24.dp))
            .clickable { DjRemix.openMixPage(); onExpand() }
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Two artworks overlapping: A behind, B front-right.
            Box(Modifier.size(width = 58.dp, height = 44.dp)) {
                AsyncImage(model = shownArtA, contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(40.dp).align(Alignment.CenterStart)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, GlassLine, RoundedCornerShape(10.dp)))
                AsyncImage(model = state.song?.thumbnailUrl, contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(40.dp).align(Alignment.CenterEnd)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.5.dp, Ink, RoundedCornerShape(10.dp)))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("${shownTitleA ?: "Deck A"} × ${state.song?.title ?: "Deck B"}", color = Cloud,
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        session.remixing -> "AI Remix — ${session.status.label}"
                        session.running -> "START DJ — ${session.status.label}"
                        eitherPlaying -> "Mixing two decks"
                        else -> "DJ paused"
                    },
                    color = Muted, fontSize = 12.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(Glass)
                    .border(1.dp, GlassLine, CircleShape)
                    .clickable { eitherPlaying = DjRemix.toggleBoth() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (eitherPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    "Play/pause both decks", tint = Cloud, modifier = Modifier.size(20.dp),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("A", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Slider(
                value = crossDrag ?: state.crossfade,
                onValueChange = { crossDrag = it; DjRemix.setCrossfade(it) },
                onValueChangeFinished = { crossDrag = null },
                valueRange = -1f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = Cloud, activeTrackColor = scheme.primary,
                    inactiveTrackColor = Color.White.copy(alpha = 0.22f),
                ),
                modifier = Modifier.weight(1f).height(28.dp),
            )
            Text("B", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        // Slim seek bars for both decks, so either song's timing
        // can be adjusted without opening the DJ page.
        DeckSeekBar(
            label = "A", positionMs = miniPosA, durationMs = miniDurA,
            enabled = miniDurA > 0, compact = true,
            onSeek = { target -> DjRemix.mainSeek(target); miniPosA = target },
        )
        DeckSeekBar(
            label = "B", positionMs = miniPosB, durationMs = miniDurB,
            enabled = state.song != null && miniDurB > 0, compact = true,
            onSeek = { target -> DjRemix.seekB(target); miniPosB = target },
        )
    }
}
