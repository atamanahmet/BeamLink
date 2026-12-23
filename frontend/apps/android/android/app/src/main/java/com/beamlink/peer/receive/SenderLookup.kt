package com.beamlink.peer.receive

import com.beamlink.peer.AppGraph
import com.beamlink.peer.net.NexusClient

/**
 * Finds a sender in the nexus peer list by device id.
 */
object SenderLookup {

    /**
     * TLS pin for the sender comes from the nexus peer list, never from the peer.
     */
    fun find(
        nexusClient: NexusClient,
        deviceId: String,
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
                peer.id.equals(deviceId, ignoreCase = true)
            }
        } catch (_: Exception) {
            null
        }
    }
}
