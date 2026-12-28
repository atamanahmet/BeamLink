package com.atamanahmet.beamlink.common.service;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TokenRenewRuleTest {

    private static final Instant ISSUED = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void longTokenIsRenewedSevenDaysBeforeExpiry() {
        Instant expires = ISSUED.plus(Duration.ofDays(30));

        assertEquals(expires.minus(Duration.ofDays(7)), TokenRenewRule.renewAt(ISSUED, expires));
    }

    @Test
    void shortTokenIsRenewedAtHalfLife() {
        Instant expires = ISSUED.plus(Duration.ofDays(2));

        assertEquals(ISSUED.plus(Duration.ofDays(1)), TokenRenewRule.renewAt(ISSUED, expires));
    }

    @Test
    void tokenWithoutTimesIsDueAtOnce() {
        assertEquals(Instant.EPOCH, TokenRenewRule.renewAt(ISSUED, null));
        assertEquals(Instant.EPOCH, TokenRenewRule.renewAt(null, ISSUED));
    }
}
