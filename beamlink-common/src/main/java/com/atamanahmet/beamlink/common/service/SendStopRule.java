package com.atamanahmet.beamlink.common.service;

import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;

/**
 * Pure stop rule for a send loop.
 */
public final class SendStopRule {

    private SendStopRule() {}

    /**
     * True when the send loop must leave this row alone.
     */
    public static boolean shouldStop(TransferStatus status) {
        return status == TransferStatus.CANCELLED
                || status == TransferStatus.FAILED
                || status == TransferStatus.EXPIRED;
    }
}
