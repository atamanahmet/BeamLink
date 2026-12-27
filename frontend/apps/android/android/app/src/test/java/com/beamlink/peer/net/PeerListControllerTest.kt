package com.beamlink.peer.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PeerListControllerTest {

    private var fetched = 0

    private fun controller(
        identity: PeerListController.Identity? = PeerListController.Identity("own", "token"),
        pin: String = "pin",
    ) = PeerListController(
        identity = { identity },
        nexusUrl = { "https://192.168.1.2:7473" },
        tlsPin = { pin },
        fetchPeers = { _, _ ->
            fetched++
            listOf(peer("own"), peer("other"))
        },
    )

    private fun peer(id: String) = NexusClient.PeerSummary(id, id, "192.168.1.3", true)

    @Test
    fun leavesThisPhoneOut() {
        assertEquals(listOf("other"), controller().peers().map { it.id })
    }

    @Test
    fun doesNotCallNexusBeforeApprovalOrPin() {
        assertThrows(IllegalStateException::class.java) { controller(identity = null).peers() }
        assertThrows(IllegalStateException::class.java) { controller(pin = "").peers() }

        assertEquals(0, fetched)
    }
}
