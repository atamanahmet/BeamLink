package com.beamlink.peer.send

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SendControllerTest {

    private val started = mutableListOf<SendController.Request>()
    private var resumed = 0

    private fun controller(
        hasTokens: Boolean = true,
        isSending: Boolean = false,
        hasPausedJob: Boolean = false,
    ) = SendController(
        hasTokens = { hasTokens },
        isSending = { isSending },
        hasPausedJob = { hasPausedJob },
        requireAllowedHost = { require(it == "192.168.1.5") { "Peer address refused" } },
        startSend = { started.add(it) },
        cancelSend = {},
        resumeSend = { resumed++ },
    )

    private fun request(
        uri: String = "content://media/1",
        targetIp: String = "192.168.1.5",
        targetDeviceId: String? = "11111111-1111-1111-1111-111111111111",
    ) = SendController.Request(
        files = listOf(SendController.File(uri, "a.txt", 3L)),
        targetIp = targetIp,
        targetDeviceId = targetDeviceId,
        tlsFingerprint = null,
        tlsPort = 9091,
    )

    @Test
    fun startsAValidSend() {
        controller().send(request())

        assertEquals(listOf(request()), started)
    }

    @Test
    fun refusesWithoutStartingAnything() {
        val refused = listOf(
            controller(hasTokens = false) to request(),
            controller(isSending = true) to request(),
            controller() to request().copy(files = emptyList()),
            controller() to request(targetDeviceId = "not-a-uuid"),
            controller() to request(targetIp = "8.8.8.8"),
            controller() to request(uri = "file:///data/data/com.beamlink.peer/x"),
        )

        for ((controller, request) in refused) {
            assertThrows(RuntimeException::class.java) { controller.send(request) }
        }
        assertEquals(emptyList<SendController.Request>(), started)
    }

    @Test
    fun resumesOnlyWhenAJobIsPaused() {
        assertThrows(IllegalStateException::class.java) { controller().resume() }
        controller(hasPausedJob = true).resume()

        assertEquals(1, resumed)
    }
}
