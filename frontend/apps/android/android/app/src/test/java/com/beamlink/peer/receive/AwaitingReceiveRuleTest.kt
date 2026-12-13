package com.beamlink.peer.receive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID

/**
 * Only held sessions are offers, and a batch is one offer.
 */
class AwaitingReceiveRuleTest {

    private fun session(
        batch: UUID?,
        size: Long,
        status: String = ReceiveSession.PAUSED,
        reason: String? = AwaitingReceiveRule.REASON,
    ): ReceiveSession {
        return ReceiveSession(
            transferId = UUID.randomUUID(),
            fileName = "file",
            fileSize = size,
            sourceDeviceId = "device",
            sourceIp = "192.168.1.5",
            sourcePort = 9090,
            batchTransferId = batch,
            tempFile = File("unused"),
            status = status,
            failureReason = reason,
        )
    }

    @Test
    fun awaitingNeedsPausedAndTheReason() {
        assertTrue(AwaitingReceiveRule.isAwaiting(session(null, 1L)))
        assertFalse(AwaitingReceiveRule.isAwaiting(session(null, 1L, reason = "INSUFFICIENT_DISK")))
        assertFalse(AwaitingReceiveRule.isAwaiting(session(null, 1L, status = ReceiveSession.ACTIVE)))
    }

    @Test
    fun batchFilesMakeOneOffer() {
        val batch = UUID.randomUUID()
        val offers = AwaitingReceiveRule.offers(listOf(session(batch, 10L), session(batch, 5L)))
        assertEquals(1, offers.size)
        assertEquals(batch, offers[0].id)
        assertEquals("BATCH", offers[0].type)
        assertEquals(2, offers[0].transferIds.size)
        assertEquals(15L, offers[0].totalSize)
    }

    @Test
    fun singleFilesStaySeparateAndActiveOnesAreSkipped() {
        val waiting = session(null, 1L)
        val offers = AwaitingReceiveRule.offers(
            listOf(waiting, session(null, 2L, status = ReceiveSession.ACTIVE)),
        )
        assertEquals(1, offers.size)
        assertEquals(waiting.transferId, offers[0].id)
        assertEquals("SINGLE", offers[0].type)
    }
}
