package com.atamanahmet.beamlink.common.service;

import com.atamanahmet.beamlink.common.constants.TransferConstants;
import com.atamanahmet.beamlink.common.domain.enums.PauseOwner;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;

import java.time.Duration;
import java.time.Instant;

/**
 * Pure rule for resuming a stalled receive on its own.
 */
public final class StallRetryRule {

    private StallRetryRule() {}

    /**
     * True while a stall pause of the receiver is younger than the retry window.
     */
    public static boolean shouldRetry(
            TransferStatus status, PauseOwner pausedBy, Instant stalledAt, Instant now) {
        return status == TransferStatus.PAUSED
                && pausedBy == PauseOwner.TARGET
                && stalledAt != null
                && Duration.between(stalledAt, now).getSeconds()
                        < TransferConstants.STALL_RETRY_WINDOW_SECONDS;
    }
}
