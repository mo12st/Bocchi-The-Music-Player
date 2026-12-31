package com.bocchi.player.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.bocchi.player.data.settings.AppSettings
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * Song recognition, Bocchi style: tap, listen for a few seconds, get the
 * title and artist. Identification runs through AudD, which needs a free
 * personal token (audd.io) — there is no keyless Shazam-grade service, so
 * without a token the sheet says so plainly instead of pretending.
 */
@Composable
fun SongRecognitionSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val savedToken by AppSettings.auddToken.collectAsState()
    var token by remember(savedToken) { mutableStateOf(savedToken) }
    var state by remember { mutableStateOf<RecognitionState>(RecognitionState.Idle) }

    fun listen() {
        if (token.isBlank()) {
            state = RecognitionState.NeedsToken
            return
        }
        AppSettings.setAuddToken(token.trim())
        state = RecognitionState.Listening
        scope.launch {
            state = runCatching { recognize(token.trim()) }
                .fold(
                    onSuccess = { it },
                    onFailure = { RecognitionState.Failed(it.message ?: "Recognition failed") },
                )
        }
    }

    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) listen() else state = RecognitionState.Failed("Microphone permission denied")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("What's playing?") },
        text = {
            Column {
                Text(
                    "Hold the phone near the music. Bocchi listens for a few " +
                        "seconds and names the song.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(16.dp))
                when (val current = state) {
                    RecognitionState.Idle, RecognitionState.NeedsToken -> {
                        OutlinedTextField(
                            value = token,
                            onValueChange = { token = it },
                            label = { Text("AudD token (free at audd.io)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (current == RecognitionState.NeedsToken) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Recognition needs a free AudD token — paste it " +
                                    "once and Bocchi remembers it.",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    RecognitionState.Listening -> {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(8.dp))
                        Text("Listening…")
                    }
                    is RecognitionState.Found -> {
                        Text(current.title, style = MaterialTheme.typography.titleLarge)
                        Text(current.artist, style = MaterialTheme.typography.bodyLarge)
                        current.album?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    }
                    RecognitionState.NotFound ->
                        Text("Couldn't name that one. Try closer to the speaker.")
                    is RecognitionState.Failed ->
                        Text(current.message, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            if (state !is RecognitionState.Listening) {
                Button(onClick = {
                    val granted = ContextCompat.checkSelfPermission(
                        context, Manifest.permission.RECORD_AUDIO,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) listen() else permission.launch(Manifest.permission.RECORD_AUDIO)
                }) { Text(if (state is RecognitionState.Found) "Listen again" else "Listen") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
        modifier = Modifier.padding(16.dp),
    )
}

private sealed interface RecognitionState {
    data object Idle : RecognitionState
    data object NeedsToken : RecognitionState
    data object Listening : RecognitionState
    data object NotFound : RecognitionState
    data class Found(val title: String, val artist: String, val album: String?) : RecognitionState
    data class Failed(val message: String) : RecognitionState
}

private suspend fun recognize(token: String): RecognitionState = withContext(Dispatchers.IO) {
    val wav = recordWav(seconds = 8)
    val body = MultipartBody.Builder()
        .setType(MultipartBody.FORM)
        .addFormDataPart("api_token", token)
        .addFormDataPart("return", "apple_music,spotify")
        .addFormDataPart(
            "file", "clip.wav",
            wav.toRequestBody("audio/wav".toMediaType()),
        )
        .build()
    val request = Request.Builder().url("https://api.audd.io/").post(body).build()
    OkHttpClient().newCall(request).execute().use { response ->
        val json = JSONObject(response.body?.string().orEmpty())
        if (json.optString("status") != "success") {
            val error = json.optJSONObject("error")?.optString("error_message")
            return@withContext RecognitionState.Failed(error?.ifBlank { null } ?: "AudD refused the request")
        }
        val result = json.optJSONObject("result")
            ?: return@withContext RecognitionState.NotFound
        RecognitionState.Found(
            title = result.optString("title"),
            artist = result.optString("artist"),
            album = result.optString("album").ifBlank { null },
        )
    }
}

/** 16 kHz mono PCM wrapped in a WAV header — what AudD expects. */
private fun recordWav(seconds: Int): ByteArray {
    val sampleRate = 16_000
    val bufferSize = AudioRecord.getMinBufferSize(
        sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
    ).coerceAtLeast(sampleRate * 2)
    @Suppress("MissingPermission") // checked by the caller before listening
    val recorder = AudioRecord(
        MediaRecorder.AudioSource.MIC, sampleRate,
        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferSize,
    )
    val pcm = ByteArrayOutputStream()
    try {
        recorder.startRecording()
        val chunk = ByteArray(bufferSize)
        val deadline = System.currentTimeMillis() + seconds * 1000L
        while (System.currentTimeMillis() < deadline) {
            val read = recorder.read(chunk, 0, chunk.size)
            if (read > 0) pcm.write(chunk, 0, read)
        }
    } finally {
        runCatching { recorder.stop() }
        recorder.release()
    }
    val data = pcm.toByteArray()
    val header = ByteArray(44)
    fun putInt(offset: Int, value: Int) {
        for (i in 0..3) header[offset + i] = (value shr (8 * i)).toByte()
    }
    fun putShort(offset: Int, value: Int) {
        header[offset] = value.toByte()
        header[offset + 1] = (value shr 8).toByte()
    }
    "RIFF".toByteArray().copyInto(header, 0)
    putInt(4, 36 + data.size)
    "WAVEfmt ".toByteArray().copyInto(header, 8)
    putInt(16, 16)
    putShort(20, 1)
    putShort(22, 1)
    putInt(24, sampleRate)
    putInt(28, sampleRate * 2)
    putShort(32, 2)
    putShort(34, 16)
    "data".toByteArray().copyInto(header, 36)
    putInt(40, data.size)
    return header + data
}
