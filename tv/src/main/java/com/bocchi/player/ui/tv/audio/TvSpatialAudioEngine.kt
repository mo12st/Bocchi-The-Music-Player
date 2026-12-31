package com.bocchi.player.ui.tv.audio

import android.media.audiofx.AudioEffect
import android.media.audiofx.Virtualizer
import com.bocchi.player.data.DebugLog as Log

/**
 * Spatial Audio & 3D Surround Virtualizer Engine for TV speakers, soundbars, and headphones.
 * Expands stereo audio into a wide, immersive spatial soundstage.
 *
 * The effect is held as its [AudioEffect] base type: Virtualizer is
 * deprecated from compileSdk 37, and referencing the subclass only at
 * construction keeps the rest of this engine on the stable base API
 * (enabled / release) instead of the deprecated subclass surface.
 */
@Suppress("DEPRECATION")
object TvSpatialAudioEngine {
    private const val TAG = "TvSpatialAudioEngine"
    private var effect: AudioEffect? = null
    private var isEnabled = true

    fun attach(audioSessionId: Int) {
        if (audioSessionId == 0) return
        try {
            release()
            effect = Virtualizer(0, audioSessionId).apply {
                if (strengthSupported) {
                    setStrength(1000.toShort()) // Full 3D spatial immersion
                }
                enabled = isEnabled
            }
            Log.d(TAG, "Attached 3D Spatial Audio Virtualizer to session $audioSessionId (enabled=$isEnabled)")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to attach Spatial Audio Virtualizer: ${e.message}")
        }
    }

    fun setEnabled(enabled: Boolean) {
        isEnabled = enabled
        try {
            effect?.enabled = enabled
            Log.d(TAG, "Spatial Audio enabled set to: $enabled")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to set spatial audio state: ${e.message}")
        }
    }

    fun release() {
        try {
            effect?.release()
            effect = null
        } catch (e: Exception) {
            // Ignore
        }
    }
}
