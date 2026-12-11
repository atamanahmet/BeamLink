package com.atamanahmet.beamlink.common.dto;

import com.atamanahmet.beamlink.common.domain.enums.TransferType;

import java.util.UUID;

/**
 * One send that waits for the receiver to accept or decline.
 */
public record IncomingRequest(
        UUID id,
        TransferType type,
        String name,
        int fileCount,
        long totalSize,
        UUID sourceDeviceId) {
}
