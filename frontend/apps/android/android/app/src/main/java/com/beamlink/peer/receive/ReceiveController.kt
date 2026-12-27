package com.beamlink.peer.receive

import java.util.UUID

/**
 * Receive actions asked by the web view.
 */
class ReceiveController(
    private val sessions: () -> Collection<ReceiveSession>,
    private val accept: (UUID) -> Unit,
    private val decline: (UUID) -> Unit,
    private val cancelFromPhone: () -> Unit,
    private val resumeTransfer: (UUID) -> Unit,
    private val saveEnabled: (Boolean) -> Unit,
    private val startService: () -> Unit,
    private val stopService: () -> Unit,
) {

    fun setEnabled(enabled: Boolean) {
        saveEnabled(enabled)
        if (enabled) {
            startService()
        } else {
            stopService()
        }
    }

    /**
     * Sends that wait for the user's answer.
     */
    fun incoming(): List<IncomingOffer> = AwaitingReceiveRule.offers(sessions())

    fun accept(offerId: UUID) = accept.invoke(offerId)

    fun decline(offerId: UUID) = decline.invoke(offerId)

    fun cancel() = cancelFromPhone()

    /**
     * Resumes the first paused receive that does not wait for an answer.
     * Stays paused without an error when the disk is still short.
     */
    fun resume() {
        val paused = sessions().firstOrNull {
            it.status == ReceiveSession.PAUSED && !AwaitingReceiveRule.isAwaiting(it)
        } ?: return
        try {
            resumeTransfer(paused.transferId)
        } catch (e: ProtocolException) {
            if (e.code != DiskReserve.CODE) {
                throw e
            }
        }
    }
}
