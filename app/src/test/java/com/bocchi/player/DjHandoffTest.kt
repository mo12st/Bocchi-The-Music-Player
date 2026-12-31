package com.bocchi.player

import com.bocchi.player.playback.DjHandoff
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DjHandoffTest {
    @Test fun `handoff completes exactly once`() {
        val id = DjHandoff.begin("a", "b")
        assertTrue(DjHandoff.transitionStarted(id))
        assertTrue(DjHandoff.claimHandoff(id))
        assertFalse(DjHandoff.claimHandoff(id))
        assertTrue(DjHandoff.completeHandoff(id))
        assertFalse(DjHandoff.completeHandoff(id))
    }

    @Test fun `cancel blocks handoff (next previous pause failure)`() {
        val id = DjHandoff.begin("a", "b")
        DjHandoff.transitionStarted(id)
        DjHandoff.cancel("user next")
        assertFalse(DjHandoff.claimHandoff(id))
        assertFalse(DjHandoff.isCurrent(id, "a", "b"))
    }

    @Test fun `repeated transitions A B A each hand off once`() {
        val first = DjHandoff.begin("a", "b")
        DjHandoff.transitionStarted(first)
        assertTrue(DjHandoff.claimHandoff(first))
        assertTrue(DjHandoff.completeHandoff(first))
        val second = DjHandoff.begin("b", "a")
        assertFalse(DjHandoff.claimHandoff(first))
        DjHandoff.transitionStarted(second)
        assertTrue(DjHandoff.claimHandoff(second))
        assertTrue(DjHandoff.completeHandoff(second))
    }

    @Test fun `stale transition cannot claim after queue change`() {
        val stale = DjHandoff.begin("a", "b")
        DjHandoff.begin("a", "c")
        assertFalse(DjHandoff.claimHandoff(stale))
    }
}
