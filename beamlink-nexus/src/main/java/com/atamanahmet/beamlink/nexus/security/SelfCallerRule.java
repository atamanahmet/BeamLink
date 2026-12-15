package com.atamanahmet.beamlink.nexus.security;

import com.atamanahmet.beamlink.common.exception.ForbiddenException;
import org.springframework.security.core.Authentication;

import java.util.UUID;

/**
 * A device may act only on its own record.
 */
public final class SelfCallerRule {

    private SelfCallerRule() {
    }

    /**
     * Throws when the caller is not the device with the given id.
     */
    public static void require(Authentication authentication, UUID deviceId) {
        boolean self = authentication != null
                && deviceId != null
                && deviceId.equals(authentication.getPrincipal());
        if (!self) {
            throw new ForbiddenException("A device can only change itself");
        }
    }
}
