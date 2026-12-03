package com.atamanahmet.beamlink.common.service;

import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;

import com.atamanahmet.beamlink.common.service.FinalSizeRule;
public final class SendCompleteRule {

    private SendCompleteRule() {}

    /**
     * True when status is ACTIVE and confirmed bytes equal file size.
     */
    public static boolean shouldMarkComplete(
            TransferStatus status, long confirmedOffset, long fileSize) {
        return status == TransferStatus.ACTIVE
                && FinalSizeRule.matches(confirmedOffset, fileSize);
    }
}
