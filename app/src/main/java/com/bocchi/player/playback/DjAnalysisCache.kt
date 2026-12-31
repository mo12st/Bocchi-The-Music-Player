package com.bocchi.player.playback

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Persistent per-track analysis cache: a song is read once, then
 * BPM/key/sections/energy come from disk. Keyed by SHA-256 of the
 * track id/uri (never the raw signed URL in a filename). Capped so
 * it cannot grow without bound on old hardware.
 */
object DjAnalysisCache {

    private const val MAX_ENTRIES = 300
    /** Bump when DjAnalysis changes: old entries invalidate. */
    const val ANALYZER_VERSION = 2
    @Volatile private var dir: File? = null

    fun init(context: Context) {
        dir = File(context.applicationContext.filesDir, "dj-analysis")
            .apply { mkdirs() }
    }

    private fun fileFor(key: String): File? {
        val d = dir ?: return null
        val hash = MessageDigest.getInstance("SHA-256")
            .digest("v$ANALYZER_VERSION:$key".toByteArray()).joinToString("") { "%02x".format(it) }
        return File(d, "$hash.json")
    }

    fun get(key: String?): DjAnalysis.Song? {
        if (key.isNullOrBlank()) return null
        val file = fileFor(key) ?: return null
        if (!file.exists()) return null
        return runCatching {
            val json = JSONObject(file.readText())
            val energyJson = json.optJSONArray("energy") ?: JSONArray()
            DjAnalysis.Song(
                bpm = json.optDouble("bpm"),
                beatMs = json.optDouble("beatMs"),
                confidence = json.optDouble("confidence"),
                loudness = json.optDouble("loudness").toFloat(),
                energy = List(energyJson.length()) { energyJson.optDouble(it).toFloat() },
                analysedMs = json.optLong("analysedMs"),
                dropMs = json.optLong("dropMs", -1),
                outroMs = json.optLong("outroMs", -1),
                introEndMs = json.optLong("introEndMs", -1),
                keyCamelot = json.optInt("keyCamelot", -1),
                keyName = json.optString("keyName"),
                beatOffsetMs = json.optLong("beatOffsetMs"),
                vocalish = json.optDouble("vocalish").toFloat(),
            ).takeIf { it.usable }
        }.getOrNull()
    }

    fun put(key: String?, song: DjAnalysis.Song?) {
        if (key.isNullOrBlank() || song == null || !song.usable) return
        val file = fileFor(key) ?: return
        runCatching {
            val json = JSONObject()
                .put("bpm", song.bpm).put("beatMs", song.beatMs)
                .put("confidence", song.confidence)
                .put("loudness", song.loudness.toDouble())
                .put("energy", JSONArray(song.energy.map { it.toDouble() }))
                .put("analysedMs", song.analysedMs)
                .put("dropMs", song.dropMs).put("outroMs", song.outroMs)
                .put("introEndMs", song.introEndMs)
                .put("keyCamelot", song.keyCamelot).put("keyName", song.keyName)
                .put("beatOffsetMs", song.beatOffsetMs)
                .put("vocalish", song.vocalish.toDouble())
            file.writeText(json.toString())
            prune()
        }
    }

    /** Analyse with cache: hit returns instantly, miss measures+stores. */
    fun analyzeCached(key: String?, uri: String?, headers: Map<String, String>): DjAnalysis.Song? {
        get(key)?.let { return it }
        val song = DjAnalysis.analyze(uri, headers)
        put(key, song)
        return song
    }

    private fun prune() {
        val files = dir?.listFiles()?.sortedBy { it.lastModified() } ?: return
        if (files.size > MAX_ENTRIES) {
            files.take(files.size - MAX_ENTRIES).forEach { it.delete() }
        }
    }
}
