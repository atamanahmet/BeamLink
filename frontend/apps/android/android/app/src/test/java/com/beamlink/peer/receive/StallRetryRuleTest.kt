package com.beamlink.peer.receive

import com.beamlink.peer.config.DeviceDefaults
import java.time.Instant
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StallRetryRuleTest {

    private val now = Instant.parse("2026-01-01T00:10:00Z")
    private val recent = now.minusSeconds(30)

    @Test
    fun retriesAReceiverStallInsideTheWindow() {
        assertTrue(StallRetryRule.shouldRetry(ReceiveSession.PAUSED, "TARGET", recent, now))
    }

    @Test
    fun stopsWhenTheWindowIsOver() {
        val old = now.minusSeconds(DeviceDefaults.STALL_RETRY_WINDOW_SECONDS)
        assertFalse(StallRetryRule.shouldRetry(ReceiveSession.PAUSED, "TARGET", old, now))
    }

    @Test
    fun leavesOtherRowsAlone() {
        assertFalse(StallRetryRule.shouldRetry(ReceiveSession.PAUSED, "SOURCE", recent, now))
        assertFalse(StallRetryRule.shouldRetry(ReceiveSession.ACTIVE, "TARGET", recent, now))
        assertFalse(StallRetryRule.shouldRetry(ReceiveSession.PAUSED, "TARGET", null, now))
    }
}
