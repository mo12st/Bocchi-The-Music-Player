package com.bocchi.player.desktop.probe

import com.bocchi.player.data.lyrics.LyricsRepository
import kotlinx.coroutines.runBlocking

/**
 * Proves the lyrics path works from inside the packaged desktop app: it asks
 * the app's own [LyricsRepository] for a track that certainly has words and
 * prints which of his providers answered, how many lines came back and the
 * first one. The generated tracks CI plays have no lyrics anywhere, so this is
 * the only way to show the feature reaching a provider rather than only its
 * miss state.
 *
 *     java -cp "the app image's jars" com.bocchi.player.desktop.LyricsProbeKt
 */
fun main(args: Array<String>) {
    runBlocking {
    val title = "Bohemian Rhapsody"
    val artist = "Queen"
    val durationMs = 354_000L
    println("asking for: $title — $artist")
    val result = runCatching {
        LyricsRepository.lyrics(
            videoId = "",
            title = title,
            artist = artist,
            durationMs = durationMs,
            album = "A Night at the Opera",
        )
    }
    result.exceptionOrNull()?.let { println("LYRICS: the repository threw ${it::class.simpleName}: ${it.message}") }
    val found = result.getOrNull()
    if (found == null) {
        println("LYRICS: no provider returned words")
    } else {
        println("LYRICS: ${found.source.name} returned ${found.lines.size} lines")
        found.lines.firstOrNull { it.text.isNotBlank() }?.let { println("LYRICS: first line — ${it.text}") }
    }
}
}
