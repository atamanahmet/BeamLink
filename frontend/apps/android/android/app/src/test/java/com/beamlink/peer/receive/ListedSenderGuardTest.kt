package com.beamlink.peer.receive

import com.beamlink.peer.exception.ForbiddenException
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.util.UUID

class ListedSenderGuardTest {

    private val sender = UUID.randomUUID()

    private fun guard(
        url: String = "https://nexus:9443",
        token: String? = "public-token",
        fetch: (String, String) -> List<String>,
    ) = ListedSenderGuard(
        nexusUrl = { url },
        publicToken = { token },
        fetchPeerIds = fetch,
        warn = { _, _ -> },
    )

    private fun detailOf(block: () -> Unit): String {
        try {
            block()
        } catch (e: ForbiddenException) {
            assertEquals(ListedSenderGuard.CODE, e.code)
            return e.message ?: ""
        }
        fail("expected ForbiddenException")
        return ""
    }

    @Test
    fun listedSenderPasses() {
        guard { _, _ -> listOf(UUID.randomUUID().toString(), sender.toString().uppercase()) }
            .requireListed(sender)
    }

    @Test
    fun removedSenderIsRefused() {
        val detail = detailOf {
            guard { _, _ -> listOf(UUID.randomUUID().toString()) }.requireListed(sender)
        }
        assertEquals(ListedSenderGuard.NOT_LISTED, detail)
    }

    @Test
    fun unreadableListRefusesTheSender() {
        val detail = detailOf {
            guard { _, _ -> throw IOException("nexus offline") }.requireListed(sender)
        }
        assertEquals(ListedSenderGuard.CANNOT_CHECK, detail)
    }

    @Test
    fun missingNexusAddressOrTokenRefusesWithoutAsking() {
        var asked = false
        val fetch = { _: String, _: String -> asked = true; listOf(sender.toString()) }
        detailOf { guard(url = "", fetch = fetch).requireListed(sender) }
        detailOf { guard(token = null, fetch = fetch).requireListed(sender) }
        assertEquals(false, asked)
    }
}
