package com.atamanahmet.beamlink.common.service;

import com.atamanahmet.beamlink.common.exception.InvalidRequestException;

/**
 * Pure check for the sender address of a group registration.
 */
public final class SourceAddressRule {

    private static final int MAX_PORT = 65_535;

    private SourceAddressRule() {}

    /**
     * Rejects a missing IP or a port outside 1 to 65535.
     */
    public static void requireValid(String sourceIp, Integer sourcePort) {
        if (sourceIp == null || sourceIp.isBlank()
                || sourcePort == null || sourcePort < 1 || sourcePort > MAX_PORT) {
            throw new InvalidRequestException("sourceIp and sourcePort required");
        }
    }
}
