package com.beamlink.peer.send

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.UUID

/**
 * A saved job reads back the same.
 */
class SendJobTest {

    private fun job(tlsFingerprint: String?, tlsPort: Int?, transferId: UUID?): SendJob {
        return SendJob(
            uris = arrayListOf("content://a/1", "content://a/2"),
            names = arrayListOf("one.zip", "two.zip"),
            sizes = longArrayOf(10L, 20L),
            targetIp = "192.168.1.5",
            targetPort = 9090,
            targetDeviceId = "11111111-1111-1111-1111-111111111111",
            tlsFingerprint = tlsFingerprint,
            tlsPort = tlsPort,
            fileIndex = 1,
            transferId = transferId,
        )
    }

    @Test
    fun roundTripKeepsEveryField() {
        val id = UUID.randomUUID()
        val back = SendJob.fromJson(job("ab:cd", 9091, id).toJson())!!
        assertEquals(arrayListOf("content://a/1", "content://a/2"), back.uris)
        assertEquals(arrayListOf("one.zip", "two.zip"), back.names)
        assertArrayEquals(longArrayOf(10L, 20L), back.sizes)
        assertEquals("192.168.1.5", back.targetIp)
        assertEquals(9090, back.targetPort)
        assertEquals("ab:cd", back.tlsFingerprint)
        assertEquals(9091, back.tlsPort)
        assertEquals(1, back.fileIndex)
        assertEquals(id, back.transferId)
    }

    @Test
    fun missingOptionalFieldsStayNull() {
        val back = SendJob.fromJson(job(null, null, null).toJson())!!
        assertNull(back.tlsFingerprint)
        assertNull(back.tlsPort)
        assertNull(back.transferId)
    }

    @Test
    fun badTextGivesNull() {
        assertNull(SendJob.fromJson("not json"))
        assertNull(SendJob.fromJson("{}"))
    }
}
