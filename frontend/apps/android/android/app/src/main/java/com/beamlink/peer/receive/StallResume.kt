package com.beamlink.peer.receive

import com.beamlink.peer.net.PeerTransferClient
import java.time.Instant
import java.util.UUID

/**
 * Resumes a paused receive and asks its sender to continue.
 */
class StallResume(
    private val store: ReceiveSessionStore,
    private val receiver: ChunkReceiver,
    private val senderCall: SenderCall,
    private val peerClient: PeerTransferClient = PeerTransferClient(),
    private val clock: () -> Instant = { Instant.now() },
) {

    /**
     * Retries stalled receives. A sender that cannot be reached leaves the row paused.
     * A resume refused by the receiver, for example no disk room, also leaves it paused.
     */
    fun retryStalled() {
        for (session in store.all().toList()) {
            val due = StallRetryRule.shouldRetry(
                session.status,
                session.pausedBy,
                session.stalledAt,
                clock(),
            )
            if (due && askSender(session)) {
                try {
                    receiver.resumeStalled(session.transferId)
                } catch (_: ProtocolException) {
                }
            }
        }
    }

    /**
     * The user's resume. Continues here first, then tells the sender.
     */
    fun resume(transferId: UUID) {
        receiver.resumeLocal(transferId)
        store.get(transferId)?.let { askSender(it) }
    }

    private fun askSender(session: ReceiveSession): Boolean {
        return senderCall.send(session) { ip, port, publicToken, publicId, peer ->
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
