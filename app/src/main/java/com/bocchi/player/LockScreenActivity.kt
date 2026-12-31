package com.bocchi.player

import android.app.KeyguardManager
import android.content.ComponentName
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.bocchi.player.playback.PlaybackService
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** BitChord v1.12 style lock-screen player: cover, clock, scrubber, controls. */
class LockScreenActivity : ComponentActivity() {
    private var controller: MediaController? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).setApplicationLooper(android.os.Looper.getMainLooper()).buildAsync()
        future.addListener({
            controller = runCatching { future.get() }.getOrNull()
            setContent { LockScreen(controller) }
        }, androidx.core.content.ContextCompat.getMainExecutor(this))
        setContent { LockScreen(null) }
    }

    override fun onDestroy() {
        controller?.release()
        super.onDestroy()
    }
}

@Composable
private fun LockScreen(controller: MediaController?) {
    var title by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var artwork by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var clock by remember { mutableStateOf("") }

    LaunchedEffect(controller) {
        while (true) {
            clock = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            controller?.let { c ->
                val meta: MediaMetadata = c.mediaMetadata
                title = meta.title?.toString().orEmpty()
                artist = meta.artist?.toString().orEmpty()
                playing = c.isPlaying
                position = c.currentPosition.coerceAtLeast(0)
                duration = c.duration.coerceAtLeast(0)
                artwork = meta.artworkData?.let {
                    runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull()
                }
            }
            delay(500)
        }
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF0B0B10)).padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(36.dp))
        Text(clock, color = Color.White, fontSize = 56.sp, fontWeight = FontWeight.Light)
        Spacer(Modifier.height(28.dp))
        artwork?.let {
            Image(
                it.asImageBitmap(), contentDescription = null,
                Modifier.size(280.dp).clip(RoundedCornerShape(24.dp)),
                contentScale = ContentScale.Crop,
            )
        } ?: Box(Modifier.size(280.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xFF1C1C24)))
        Spacer(Modifier.height(24.dp))
        Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(artist, color = Color(0xFFB8B8C4), fontSize = 16.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(20.dp))
        Slider(
            value = if (duration > 0) position.toFloat() / duration else 0f,
            onValueChange = { if (duration > 0) controller?.seekTo((it * duration).toLong()) },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(fmt(position), color = Color(0xFFB8B8C4), fontSize = 13.sp)
            Text(fmt(duration), color = Color(0xFFB8B8C4), fontSize = 13.sp)
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { controller?.seekToPreviousMediaItem() }) {
                Text("⏮", fontSize = 30.sp, color = Color.White)
            }
            Spacer(Modifier.width(20.dp))
            FilledIconButton(
                onClick = { if (playing) controller?.pause() else controller?.play() },
                modifier = Modifier.size(72.dp),
            ) { Text(if (playing) "⏸" else "▶", fontSize = 30.sp) }
            Spacer(Modifier.width(20.dp))
            TextButton(onClick = { controller?.seekToNextMediaItem() }) {
                Text("⏭", fontSize = 30.sp, color = Color.White)
            }
        }
    }
}

private fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}
