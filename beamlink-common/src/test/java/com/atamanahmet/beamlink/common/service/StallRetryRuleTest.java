package com.atamanahmet.beamlink.common.service;

import com.atamanahmet.beamlink.common.constants.TransferConstants;
import com.atamanahmet.beamlink.common.domain.enums.PauseOwner;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class StallRetryRuleTest {

    private final Instant now = Instant.parse("2026-01-01T00:10:00Z");
    private final Instant recent = now.minusSeconds(30);

    @Test
    void retriesAReceiverStallInsideTheWindow() {
        assertThat(StallRetryRule.shouldRetry(
                TransferStatus.PAUSED, PauseOwner.TARGET, recent, now)).isTrue();
    }

    @Test
    void stopsWhenTheWindowIsOver() {
        Instant old = now.minusSeconds(TransferConstants.STALL_RETRY_WINDOW_SECONDS);
        assertThat(StallRetryRule.shouldRetry(
                TransferStatus.PAUSED, PauseOwner.TARGET, old, now)).isFalse();
    }

    @Test
    void leavesOtherRowsAlone() {
        assertThat(StallRetryRule.shouldRetry(
                TransferStatus.PAUSED, PauseOwner.SOURCE, recent, now)).isFalse();
        assertThat(StallRetryRule.shouldRetry(
                TransferStatus.ACTIVE, PauseOwner.TARGET, recent, now)).isFalse();
        assertThat(StallRetryRule.shouldRetry(
                TransferStatus.PAUSED, PauseOwner.TARGET, null, now)).isFalse();
    }
}
