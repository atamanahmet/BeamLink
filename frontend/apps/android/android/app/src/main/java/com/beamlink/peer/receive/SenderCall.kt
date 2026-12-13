package com.beamlink.peer.receive

import com.beamlink.peer.net.NexusClient
import com.beamlink.peer.security.TokenStore

/**
 * One request to the sender of a receive, at the address stored when the send was registered.
 */
class SenderCall(
    private val tokenStore: TokenStore,
    private val nexusClient: NexusClient = NexusClient(),
) {

    /**
     * False when there is no address or the request fails.
     */
    fun send(
        session: ReceiveSession,
        request: (String, Int, String, String, NexusClient.PeerSummary?) -> Boolean,
    ): Boolean {
        val tokens = tokenStore.load() ?: return false
        val ip = session.sourceIp
        val port = session.sourcePort
        if (ip.isNullOrBlank() || port == null) {
            return false
        }
        return try {
            val peer = SenderLookup.find(nexusClient, ip, port, tokens.publicToken)
            request(ip, port, tokens.publicToken, tokens.publicId, peer)
        } catch (_: Exception) {
            false
        }
    }
}
