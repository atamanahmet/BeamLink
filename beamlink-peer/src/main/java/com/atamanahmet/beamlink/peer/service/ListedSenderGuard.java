package com.atamanahmet.beamlink.peer.service;

import com.atamanahmet.beamlink.common.exception.ForbiddenException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Refuses senders that are no longer in the device list.
 */
@Service
@RequiredArgsConstructor
public class ListedSenderGuard {

    private final PeerCacheService peerCacheService;
    private final DeviceService deviceService;

    /**
     * A removed device keeps a valid token until it expires, so the list decides.
     */
    public void requireListed(UUID senderDeviceId) {
        boolean listed = peerCacheService
                .getAllPeers(deviceService.getDeviceId(), deviceService.getPublicToken())
                .stream()
                .anyMatch(peer -> peer.getDeviceId().equals(senderDeviceId));
        if (!listed) {
            throw new ForbiddenException("This device is not in the device list", "SENDER_NOT_LISTED");
        }
    }
}
