package com.beamlink.peer.receive

import com.beamlink.peer.AppGraph
import com.beamlink.peer.net.NexusClient

/**
 * Finds a sender in the nexus peer list.
 */
object SenderLookup {

    /**
     * TLS pin for the sender comes from the nexus peer list, never from the peer.
     */
    fun find(
        nexusClient: NexusClient,
        ip: String,
        port: Int,
        publicToken: String,
    ): NexusClient.PeerSummary? {
        if (!AppGraph.ready) {
            return null
        }
        val url = AppGraph.prefs.nexusUrl
        if (url.isBlank()) {
            return null
        }
        return try {
            nexusClient.fetchPeerSummaries(url, publicToken).find { peer ->
                peer.ipAddress == ip && (peer.port == port || peer.tlsPort == port)
            }
        } catch (_: Exception) {
            null
        }
    }
}
