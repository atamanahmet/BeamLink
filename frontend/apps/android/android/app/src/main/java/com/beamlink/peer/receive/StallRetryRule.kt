package com.beamlink.peer.receive

import com.beamlink.peer.config.DeviceDefaults
import java.time.Duration
import java.time.Instant

/**
 * Pure rule for resuming a stalled receive on its own.
 */
object StallRetryRule {

    /**
     * True while a stall pause of the receiver is younger than the retry window.
     */
    fun shouldRetry(status: String, pausedBy: String?, stalledAt: Instant?, now: Instant): Boolean {
        return status == ReceiveSession.PAUSED &&
            pausedBy == "TARGET" &&
            stalledAt != null &&
            Duration.between(stalledAt, now).seconds < DeviceDefaults.STALL_RETRY_WINDOW_SECONDS
    }
}
