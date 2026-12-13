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
 * Each theme is a colour for the words and a character for the wipe that
 * crosses them as they are sung, so no two of them are the same screen in a
 * different shade.
 */
enum class LyricsStyle {
    /** White words and the soft edge the panel always had. The one that changes nothing. */
    CLASSIC,

    /** Electric cyan on indigo, with a wide glowing edge and a bar under the line. */
    NEON,

    /** Amber, a warm bloom, and a narrow edge: a candle rather than a lamp. */
    EMBER,

    /** White on near-black with a hard edge and no bloom at all: the wipe, not a glow. */
    INK,

    /** The cover's own colour, washed wide enough to read as light rather than a line. */
    AURORA,
    ;

    companion object {
        /**
         * The theme a stored name means.
         *
         * The first set of these was called PLAIN, ARTWORK and TIMED, and a
         * phone that has been through that build still holds one of those names.
         * They carry over rather than resetting to the default, because a
         * preference the reader chose should not be taken away by an update;
         * anything unrecognised, including nothing at all, is CLASSIC.
         */
        fun fromStored(name: String?): LyricsStyle = when (name) {
            "PLAIN" -> CLASSIC
            "ARTWORK" -> AURORA
            "TIMED" -> NEON
            else -> entries.firstOrNull { it.name == name } ?: CLASSIC
        }
    }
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
