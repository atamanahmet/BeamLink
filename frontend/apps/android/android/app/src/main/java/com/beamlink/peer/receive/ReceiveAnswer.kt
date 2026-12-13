package com.beamlink.peer.receive

import com.beamlink.peer.net.NexusClient
import com.beamlink.peer.net.PeerTransferClient
import com.beamlink.peer.security.TokenStore
import java.util.UUID

/**
 * Applies the user's answer to a waiting send and tells the sender.
 */
class ReceiveAnswer(
    private val store: ReceiveSessionStore,
    private val receiver: ChunkReceiver,
    private val tokenStore: TokenStore,
    private val peerClient: PeerTransferClient = PeerTransferClient(),
    private val nexusClient: NexusClient = NexusClient(),
) {

    /**
     * Starts receiving. Throws when there is no room, the send then stays waiting.
     */
    fun accept(offerId: UUID) {
        for (session in receiver.accept(transferIds(offerId))) {
            tellSender(session) { ip, port, publicToken, publicId, peer ->
                peerClient.notifyResume(
                    ip,
                    port,
                    session.transferId,
                    publicToken,
                    publicId,
                    peer?.tlsFingerprint,
                    peer?.tlsPort,
                )
            }
        }
    }

    /**
     * Drops the waiting send.
     */
    fun decline(offerId: UUID) {
        for (id in transferIds(offerId)) {
            val session = store.get(id) ?: continue
            receiver.cancelLocal(id)
            tellSender(session) { ip, port, publicToken, publicId, peer ->
                peerClient.notifyCancel(
                    ip,
                    port,
                    id,
                    publicToken,
                    publicId,
                    peer?.tlsFingerprint,
                    peer?.tlsPort,
                )
            }
        }
    }

    private fun transferIds(offerId: UUID): List<UUID> {
        return AwaitingReceiveRule.offers(store.all())
            .find { it.id == offerId }
            ?.transferIds
            ?: emptyList()
    }

    /**
     * Best effort notify. The sender address was stored when the send was registered.
     */
    private fun tellSender(
        session: ReceiveSession,
        send: (String, Int, String, String, NexusClient.PeerSummary?) -> Unit,
    ) {
        val tokens = tokenStore.load() ?: return
        val ip = session.sourceIp
        val port = session.sourcePort
        if (ip.isNullOrBlank() || port == null) {
            return
        }
        try {
            val peer = SenderLookup.find(nexusClient, ip, port, tokens.publicToken)
            send(ip, port, tokens.publicToken, tokens.publicId, peer)
        } catch (_: Exception) {
        }
    }
}
