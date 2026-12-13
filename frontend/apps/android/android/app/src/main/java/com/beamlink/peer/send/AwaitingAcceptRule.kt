package com.beamlink.peer.send

/**
 * Decides when a chunk answer means the receiver holds the transfer and the sender must wait.
 */
object AwaitingAcceptRule {

    const val CODE = "TRANSFER_PAUSED"
    private const val CONFLICT = 409

    /**
     * True for 409 with the paused code.
     */
    fun isAwaiting(status: Int, code: String?): Boolean {
        return status == CONFLICT && code == CODE
    }
}
