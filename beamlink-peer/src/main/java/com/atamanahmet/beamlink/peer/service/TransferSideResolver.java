package com.atamanahmet.beamlink.peer.service;

import com.atamanahmet.beamlink.common.domain.enums.PauseOwner;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Resolves whether this node is SOURCE or TARGET for a transfer.
 */
@Component
@RequiredArgsConstructor
public class TransferSideResolver {

    private final DeviceService deviceService;

    /**
     * SOURCE when the local id is the sender, else TARGET.
     */
    public PauseOwner resolve(UUID sourceDeviceId) {
        UUID localId = deviceService.getDeviceId();
        return localId != null && localId.equals(sourceDeviceId) ? PauseOwner.SOURCE : PauseOwner.TARGET;
    }

    /**
     * Offline peer is the other side of this node.
     */
    public static PauseOwner opposite(PauseOwner localSide) {
        return localSide == PauseOwner.SOURCE ? PauseOwner.TARGET : PauseOwner.SOURCE;
    }
}
