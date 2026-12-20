package com.bocchi.player.desktop

import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.stream.Collectors

/** One file in the library, with what its tags say and its cover already in hand. */
data class Track(
    val path: String,
    val title: String,
    val artist: String,
    val album: String,
    val trackNumber: Int?,
    val durationMs: Long,
    val art: ByteArray?,
    /** The embedded cover written out where Coil can read it, or null. */
    val artUri: String? = null,
) {
    val fileName: String get() = File(path).name

    // ByteArray in a data class: compare by content, so a recomposition that
    // rebuilds a Track does not look like a different song to Compose.
    override fun equals(other: Any?): Boolean = other is Track &&
        path == other.path && title == other.title && artist == other.artist &&
        album == other.album && durationMs == other.durationMs

    override fun hashCode(): Int = path.hashCode() * 31 + title.hashCode()
}

object Library {
    /** Extensions this build can actually decode; see the audio stack note in build.gradle.kts. */
    private val PLAYABLE = setOf("mp3", "flac", "ogg", "oga", "opus", "wav", "aif", "aiff")

    /**
     * Every playable file under [root], tags first and the file name as the
     * fallback. Sorted by album then track number then title, which is the
     * order a library is read in rather than the order the disk returns.
     */
    fun scan(root: File, onProgress: (Int) -> Unit = {}): List<Track> {
        if (!root.isDirectory) return emptyList()
        val files: List<Path> = Files.walk(root.toPath()).use { stream ->
            stream.filter { Files.isRegularFile(it) }
                .filter { it.fileName.toString().substringAfterLast('.', "").lowercase() in PLAYABLE }
                .collect(Collectors.toList())
        }
        val out = ArrayList<Track>(files.size)
        files.forEachIndexed { i, p ->
            read(p.toFile())?.let(out::add)
            if (i % 25 == 0) onProgress(i)
        }
        onProgress(files.size)
        return out.sortedWith(
            compareBy({ it.album.lowercase() }, { it.trackNumber ?: Int.MAX_VALUE }, { it.title.lowercase() })
        )
    }

    /**
     * Puts the embedded cover where Coil can fetch it: a file of its own in the
     * cache, named from the track's path so the same cover is written once.
     */
    private fun writeArt(track: File, bytes: ByteArray): String? = try {
        val dir = File(System.getProperty("java.io.tmpdir"), "bocchi-art").apply { mkdirs() }
        val out = File(dir, track.absolutePath.hashCode().toString(16) + ".img")
        if (!out.exists() || out.length() != bytes.size.toLong()) out.writeBytes(bytes)
        out.toURI().toString()
    } catch (_: Throwable) {
        null
    }

    /**
     * Puts the embedded cover somewhere Coil can fetch it: a file of its own in
     * the temp folder, named from the track's path so it is written once.
     */
    private fun writeArt(track: File, bytes: ByteArray): String? = try {
        val dir = File(System.getProperty("java.io.tmpdir"), "bocchi-art").apply { mkdirs() }
        val out = File(dir, Integer.toHexString(track.absolutePath.hashCode()) + ".img")
        if (!out.exists() || out.length() != bytes.size.toLong()) out.writeBytes(bytes)
        out.toURI().toString()
    } catch (_: Throwable) {
        null
    }

    private fun read(file: File): Track? = try {
        val audio = AudioFileIO.read(file)
        val tag = audio.tag
        val title = tag?.getFirst(FieldKey.TITLE)?.takeIf { it.isNotBlank() }
            ?: file.nameWithoutExtension
        val artist = tag?.getFirst(FieldKey.ARTIST)?.takeIf { it.isNotBlank() } ?: ""
        val album = tag?.getFirst(FieldKey.ALBUM)?.takeIf { it.isNotBlank() } ?: ""
        val number = tag?.getFirst(FieldKey.TRACK)?.trim()?.toIntOrNull()
        val ms = (audio.audioHeader?.trackLength ?: 0) * 1000L
        val art = runCatching { tag?.firstArtwork?.binaryData }.getOrNull()
        Track(file.absolutePath, title, artist, album, number, ms, art, art?.let { writeArt(file, it) })
    } catch (_: Throwable) {
        // A file whose tags cannot be read is still a file worth listing.
        Track(file.absolutePath, file.nameWithoutExtension, "", "", null, 0, null)
    }
}
