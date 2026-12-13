package com.beamlink.peer.receive

import com.beamlink.peer.net.PeerTransferClient
import java.util.UUID

/**
 * Applies the user's answer to a waiting send and tells the sender.
 */
class ReceiveAnswer(
    private val store: ReceiveSessionStore,
    private val receiver: ChunkReceiver,
    private val senderCall: SenderCall,
    private val peerClient: PeerTransferClient = PeerTransferClient(),
) {

    /**
     * Starts receiving. Throws when there is no room, the send then stays waiting.
     */
    fun accept(offerId: UUID) {
        for (session in receiver.accept(transferIds(offerId))) {
            senderCall.send(session) { ip, port, publicToken, publicId, peer ->
                peerClient.notifyResume(
                    ip,
                    port,
                    session.transferId,
                    publicToken,
                    publicId,
                    peer?.tlsFingerprint,
                    peer?.tlsPort,
                )
                true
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
            senderCall.send(session) { ip, port, publicToken, publicId, peer ->
                peerClient.notifyCancel(
                    ip,
                    port,
                    id,
                    publicToken,
                    publicId,
                    peer?.tlsFingerprint,
                    peer?.tlsPort,
                )
                true
            }
        }
    }

    private fun transferIds(offerId: UUID): List<UUID> {
        return AwaitingReceiveRule.offers(store.all())
            .find { it.id == offerId }
            ?.transferIds
            ?: emptyList()
    }
}
