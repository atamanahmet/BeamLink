package com.beamlink.peer.net

/**
 * Loads the peers this phone can send to.
 */
class PeerListController(
    private val identity: () -> Identity?,
    private val nexusUrl: () -> String,
    private val tlsPin: () -> String,
    private val fetchPeers: (url: String, publicToken: String) -> List<NexusClient.PeerSummary>,
) {

    data class Identity(val deviceId: String, val publicToken: String)

    /**
     * Peer list without this phone. Throws with a message for the user when it cannot load.
     */
    fun peers(): List<NexusClient.PeerSummary> {
        val own = checkNotNull(identity()) { "Waiting for approval. Tokens not available." }
        val url = nexusUrl()
        check(url.isNotBlank()) { "Nexus address is not configured" }
        check(tlsPin().isNotBlank()) { com.beamlink.peer.security.NexusTlsPin.MISSING_PIN }
        AddressGuard.requireAllowedNexusUrl(url)
        return fetchPeers(url, own.publicToken).filter { it.id != own.deviceId }
    }
}
