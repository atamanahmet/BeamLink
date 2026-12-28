package com.atamanahmet.beamlink.common.service;

import java.time.Duration;
import java.time.Instant;

/**
 * When a device public token has to be replaced.
 */
public final class TokenRenewRule {

    private static final Duration LEAD = Duration.ofDays(7);

    private TokenRenewRule() {
    }

    /**
     * Seven days before expiry, or half the lifetime for short tokens.
     * A token without both times is due at once.
     */
    public static Instant renewAt(Instant issuedAt, Instant expiresAt) {
        if (issuedAt == null || expiresAt == null) {
            return Instant.EPOCH;
        }
        Duration half = Duration.between(issuedAt, expiresAt).dividedBy(2);
        return expiresAt.minus(half.compareTo(LEAD) < 0 ? half : LEAD);
    }
}
