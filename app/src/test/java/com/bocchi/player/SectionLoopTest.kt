package com.bocchi.player

import com.bocchi.player.playback.LoopSection
import com.bocchi.player.playback.SectionLoop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wrap rule behind the section loop. It is the whole behaviour of the
 * feature that is not drawing: a loop that does not wrap at B is a repeat that
 * plays the rest of the song, and one that wraps before B cuts the phrase he
 * set.
 */
class SectionLoopTest {

    private val section = LoopSection(trackKey = "song-a", startMs = 42_000L, endMs = 70_000L)

    @Test
    fun `plays through the section and wraps at its end`() {
        assertFalse(SectionLoop.shouldWrap(section, 42_000L))
        assertFalse(SectionLoop.shouldWrap(section, 55_000L))
        assertFalse(SectionLoop.shouldWrap(section, 69_800L))
    }

    @Test
    fun `wraps a hair before B so the seek is not heard as a gap`() {
        assertTrue(SectionLoop.shouldWrap(section, 70_000L - SectionLoop.WRAP_EARLY_MS))
        assertTrue(SectionLoop.shouldWrap(section, 70_000L))
    }

    @Test
    fun `a playhead left past B is brought back instead of playing the song out`() {
        assertTrue(SectionLoop.shouldWrap(section, 71_000L))
        assertTrue(SectionLoop.shouldWrap(section, 300_000L))
    }

    @Test
    fun `the intro before A plays into the section rather than being cut`() {
        assertFalse(SectionLoop.shouldWrap(section, 0L))
        assertFalse(SectionLoop.shouldWrap(section, 41_000L))
    }

    @Test
    fun `a section shorter than the minimum is not armed at all`() {
        SectionLoop.clear()
        SectionLoop.arm(LoopSection("song-a", 10_000L, 10_400L))
        assertNull(SectionLoop.active.value)
    }

    @Test
    fun `an armed section belongs to its own track only`() {
        SectionLoop.arm(section)
        assertEquals(section, SectionLoop.activeFor("song-a"))
        assertNull(SectionLoop.activeFor("song-b"))
        SectionLoop.clear()
        assertNull(SectionLoop.activeFor("song-a"))
    }

    @Test
    fun `the fraction of the section is clamped to its ends`() {
        assertEquals(0f, section.fractionOf(42_000L))
        assertEquals(0.5f, section.fractionOf(56_000L))
        assertEquals(1f, section.fractionOf(90_000L))
    }
}
