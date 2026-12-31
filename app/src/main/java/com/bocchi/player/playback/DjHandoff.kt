package com.bocchi.player.playback

/**
 * Phase 1: atomic queue/handoff state machine for Smart DJ.
 *
 * One transition at a time. A handoff for a given transition id can
 * complete exactly once; recovery events (user next/previous/pause,
 * deck failure, queue change) cancel the pending transition instead
 * of leaving decks and queue disagreeing.
 */
object DjHandoff {
    enum class Phase {
        IDLE, PREPARING, TRANSITION_IN_PROGRESS,
        HANDOFF_PENDING, HANDOFF_COMPLETED, CANCELLED, ERROR,
    }

    data class Snapshot(
        val phase: Phase = Phase.IDLE,
        val transitionId: Long = 0L,
        val fromId: String? = null,
        val toId: String? = null,
    )

    @Volatile var snapshot = Snapshot()
        private set
    private var seq = 0L

    @Synchronized
    fun begin(fromId: String?, toId: String): Long {
        val id = ++seq
        snapshot = Snapshot(Phase.PREPARING, id, fromId, toId)
        return id
    }

    @Synchronized
    fun transitionStarted(id: Long): Boolean {
        if (snapshot.transitionId != id || snapshot.phase != Phase.PREPARING) return false
        snapshot = snapshot.copy(phase = Phase.TRANSITION_IN_PROGRESS)
        return true
    }

    /** Claim the single handoff slot; false if already claimed/done. */
    @Synchronized
    fun claimHandoff(id: Long): Boolean {
        if (snapshot.transitionId != id) return false
        if (snapshot.phase != Phase.TRANSITION_IN_PROGRESS &&
            snapshot.phase != Phase.PREPARING
        ) return false
        snapshot = snapshot.copy(phase = Phase.HANDOFF_PENDING)
        return true
    }

    @Synchronized
    fun completeHandoff(id: Long): Boolean {
        if (snapshot.transitionId != id || snapshot.phase != Phase.HANDOFF_PENDING) return false
        snapshot = snapshot.copy(phase = Phase.HANDOFF_COMPLETED)
        return true
    }

    /** Recovery: cancel whatever is pending (next/prev/pause/failure). */
    @Synchronized
    fun cancel(reason: String): Snapshot {
        if (snapshot.phase == Phase.HANDOFF_COMPLETED) return snapshot
        snapshot = snapshot.copy(phase = Phase.CANCELLED)
        return snapshot
    }

    @Synchronized
    fun fail(id: Long) {
        if (snapshot.transitionId == id) snapshot = snapshot.copy(phase = Phase.ERROR)
    }

    @Synchronized
    fun reset() { snapshot = Snapshot(transitionId = seq) }

    fun isCurrent(id: Long, fromId: String?, toId: String): Boolean =
        snapshot.transitionId == id && snapshot.fromId == fromId &&
            snapshot.toId == toId &&
            snapshot.phase != Phase.CANCELLED && snapshot.phase != Phase.ERROR
}
