package com.atamanahmet.beamlink.common.service;

import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;

/**
 * A receive request waiting for the user is a paused row with this reason.
 */
public final class ConfirmationRule {

    public static final String AWAITING = "AWAITING_CONFIRMATION";

    private ConfirmationRule() {}

    /**
     * True while the user has not accepted the request.
     */
    public static boolean isAwaiting(TransferStatus status, String failureReason) {
        return status == TransferStatus.PAUSED && AWAITING.equals(failureReason);
    }
}
