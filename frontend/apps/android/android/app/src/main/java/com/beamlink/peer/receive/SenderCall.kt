package com.beamlink.peer.receive

import com.beamlink.peer.net.NexusClient
import com.beamlink.peer.security.TokenStore

/**
 * One request to the sender of a receive, at the address the nexus lists for its device id.
 */
class SenderCall(
    private val tokenStore: TokenStore,
    private val nexusClient: NexusClient = NexusClient(),
) {

    /**
     * False when the sender is not listed or the request fails.
     */
    fun send(
        session: ReceiveSession,
        request: (String, String, NexusClient.PeerSummary) -> Boolean,
    ): Boolean {
        val tokens = tokenStore.load() ?: return false
        return try {
            val peer = SenderLookup.find(nexusClient, session.sourceDeviceId, tokens.publicToken)
                ?: return false
            request(tokens.publicToken, tokens.publicId, peer)
        } catch (_: Exception) {
            false
        }
    }
}
