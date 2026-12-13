package com.beamlink.peer.send

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Only 409 TRANSFER_PAUSED makes the sender wait.
 */
class AwaitingAcceptRuleTest {

    @Test
    fun pausedConflictWaits() {
        assertTrue(AwaitingAcceptRule.isAwaiting(409, "TRANSFER_PAUSED"))
    }

    @Test
    fun otherConflictsAndStatusesDoNotWait() {
        assertFalse(AwaitingAcceptRule.isAwaiting(409, "TRANSFER_NOT_ACTIVE"))
        assertFalse(AwaitingAcceptRule.isAwaiting(409, "OFFSET_MISMATCH"))
        assertFalse(AwaitingAcceptRule.isAwaiting(409, null))
        assertFalse(AwaitingAcceptRule.isAwaiting(500, "TRANSFER_PAUSED"))
    }
}
