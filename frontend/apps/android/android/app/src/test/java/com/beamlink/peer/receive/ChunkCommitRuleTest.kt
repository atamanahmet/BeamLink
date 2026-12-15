package com.beamlink.peer.receive

import org.junit.Assert.assertEquals
import org.junit.Test

class ChunkCommitRuleTest {

    @Test
    fun activeSessionAtTheExpectedOffsetMayCommit() {
        assertEquals(
            ChunkCommitRule.Result.OK,
            ChunkCommitRule.check(ReceiveSession.ACTIVE, 100L, 100L),
        )
    }

    @Test
    fun cancelDuringTheWriteBlocksTheCommit() {
        listOf(ReceiveSession.CANCELLED, ReceiveSession.FAILED, ReceiveSession.PAUSED).forEach { status ->
            assertEquals(
                ChunkCommitRule.Result.NOT_ACTIVE,
                ChunkCommitRule.check(status, 100L, 100L),
            )
        }
    }

    @Test
    fun movedOffsetBlocksTheCommit() {
        assertEquals(
            ChunkCommitRule.Result.OFFSET_CHANGED,
            ChunkCommitRule.check(ReceiveSession.ACTIVE, 200L, 100L),
        )
    }
}
