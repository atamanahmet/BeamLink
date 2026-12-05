package com.atamanahmet.beamlink.common.service;

import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SendStopRuleTest {

    @Test
    void shouldStopOnlyForCancelledFailedExpired() {
        assertThat(SendStopRule.shouldStop(TransferStatus.PENDING)).isFalse();
        assertThat(SendStopRule.shouldStop(TransferStatus.ACTIVE)).isFalse();
        assertThat(SendStopRule.shouldStop(TransferStatus.PAUSED)).isFalse();
        assertThat(SendStopRule.shouldStop(TransferStatus.COMPLETED)).isFalse();
        assertThat(SendStopRule.shouldStop(TransferStatus.CANCELLED)).isTrue();
        assertThat(SendStopRule.shouldStop(TransferStatus.FAILED)).isTrue();
        assertThat(SendStopRule.shouldStop(TransferStatus.EXPIRED)).isTrue();
    }
}
