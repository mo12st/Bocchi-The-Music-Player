package com.bocchi.player.data.settings

/**
 * Stream bitrate ceiling on the YouTube fallback path — MEDIUM, HIGH and
 * LOSSLESS all mean "whatever the best available Opus format is" there; what
 * actually tells them apart is which other sources are allowed to answer
 * *before* YouTube gets asked. That part is [permits], and the rungs read:
 *
 * - [LOSSLESS] — the user's own addons and JioSaavn both asked.
 * - [HIGH] — the addons skipped, JioSaavn asked.
 * - [MEDIUM] and [LOW] — both skipped; YouTube's own Opus ladder is all there
 *   is, capped at [maxKbps].
 *
 * [hourly] is what the ceiling costs in data over an hour of listening, which
 * is the only part of this a user actually cares about on a metered plan.
 */
enum class AudioQuality(
    val maxKbps: Int,
    val label: String,
    val detail: String,
    val hourly: String,
) {
    LOW(64, "Low", "~64 kbps · smallest download", "29 MB/hr"),
    MEDIUM(Int.MAX_VALUE, "Medium", "Best available · ~171 kbps Opus", "77 MB/hr"),
    HIGH(Int.MAX_VALUE, "High", "JioSaavn up to 320kbps, YouTube fallback", "144 MB/hr"),
    LOSSLESS(Int.MAX_VALUE, "Lossless", "Your addons + JioSaavn, bit-exact where available", "300+ MB/hr"),
    ;
}

/**
 * How the words in the lyrics panel are set.
 *
 * A separate axis from the app theme, which is how the app is drawn: this is
 * how the song's words are set, and the two are chosen in two different rows.
 * Three styles rather than one style and a slider, because the point of them is
 * that they read differently at a glance.
 */
enum class LyricsStyle {
    /** White words, the sung part lit, the rest held back. What the panel always did. */
    PLAIN,

    /** The words take their colour from the cover of the song being sung. */
    ARTWORK,

    /**
     * The sung words carry the theme's accent and a heavier bloom, so the eye
     * follows the singing. Where a file has line timings but no word timings the
     * whole line lights at its start, and where it has no timings at all the
     * text simply stays lit: the style follows the words to the resolution the
     * file actually has, and never pretends to a timing it was not given.
     */
    TIMED,
}

/** What the phone's main player stands on, below the artwork. */
enum class PlayerTheme {
    /** The artwork's own colours hung off its bottom edge, as a mesh. */
    DEFAULT,

    /** v1.5's four quantised blobs, drifting behind the whole screen. */
    LEGACY,

    /** The cover blurred across the whole screen, as the lyrics and queue are. */
    SIMPLE,
}

/** The surface that was last open inside the expanded player. */
enum class LastPlayerScreen {
    MAIN,
    LYRICS,
    QUEUE,
}
