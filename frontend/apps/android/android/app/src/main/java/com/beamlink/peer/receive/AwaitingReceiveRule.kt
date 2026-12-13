package com.beamlink.peer.receive

import java.util.UUID

/**
 * One send that waits for an answer. A batch is one offer.
 */
data class IncomingOffer(
    val id: UUID,
    val type: String,
    val name: String,
    val transferIds: List<UUID>,
    val totalSize: Long,
    val sourceDeviceId: String?,
    val sourceIp: String?,
    val sourcePort: Int?,
)

/**
 * Which receive sessions wait for the user, and how they group.
 */
object AwaitingReceiveRule {

    const val REASON = "AWAITING_CONFIRMATION"

    /**
     * True when the session is held until the user answers.
     */
    fun isAwaiting(session: ReceiveSession): Boolean {
        return session.status == ReceiveSession.PAUSED && session.failureReason == REASON
    }

    /**
     * Waiting sessions grouped by batch id, or by transfer id for single files.
     */
    fun offers(sessions: Collection<ReceiveSession>): List<IncomingOffer> {
        return sessions
            .filter(::isAwaiting)
            .groupBy { it.batchTransferId ?: it.transferId }
            .map { (id, group) ->
                val first = group.first()
                IncomingOffer(
                    id = id,
                    type = if (first.batchTransferId != null) "BATCH" else "SINGLE",
                    name = first.fileName,
                    transferIds = group.map { it.transferId },
                    totalSize = group.sumOf { it.fileSize },
                    sourceDeviceId = first.sourceDeviceId,
                    sourceIp = first.sourceIp,
                    sourcePort = first.sourcePort,
                )
            }
    }
}
