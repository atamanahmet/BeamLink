package com.beamlink.peer.util

import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SentSizeRuleTest {

    @Test
    fun acceptsWhenEveryByteWasSent() {
        SentSizeRule.requireComplete(10L, 10L)
        SentSizeRule.requireComplete(0L, 0L)
    }

    @Test
    fun rejectsWhenTheStreamEndedEarly() {
        try {
            SentSizeRule.requireComplete(6L, 10L)
            fail("expected IllegalStateException")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("6 of 10"))
        }
    }

    @Test
    fun rejectsWhenMoreBytesWereSentThanAnnounced() {
        try {
            SentSizeRule.requireComplete(12L, 10L)
            fail("expected IllegalStateException")
        } catch (_: IllegalStateException) {
        }
    }
}
