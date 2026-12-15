package com.beamlink.peer.receive

/**
 * Decides if a written chunk may still be recorded once the session lock is held.
 */
object ChunkCommitRule {

    enum class Result {
        OK,
        NOT_ACTIVE,
        OFFSET_CHANGED,
    }

    /**
     * NOT_ACTIVE when a cancel, pause or fail came in during the write. OFFSET_CHANGED when another chunk moved the offset.
     */
    fun check(status: String, confirmedOffset: Long, expectedOffset: Long): Result {
        if (status != ReceiveSession.ACTIVE) {
            return Result.NOT_ACTIVE
        }
        if (confirmedOffset != expectedOffset) {
            return Result.OFFSET_CHANGED
        }
        return Result.OK
    }
}
