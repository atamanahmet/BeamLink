package com.atamanahmet.beamlink.nexus.service;

import com.atamanahmet.beamlink.nexus.domain.FileTransfer;

import java.util.UUID;

record PeerAddress(UUID deviceId, String ip) {

    /**
     * Address of the other device, or null when the row has none.
     */
    static PeerAddress from(FileTransfer ft) {
        if (ft.getTargetDeviceId() != null
                && ft.getTargetIp() != null && !ft.getTargetIp().isBlank()) {
            return new PeerAddress(ft.getTargetDeviceId(), ft.getTargetIp());
        }
        if (ft.getSourceDeviceId() != null
                && ft.getSourceIp() != null && !ft.getSourceIp().isBlank()) {
            return new PeerAddress(ft.getSourceDeviceId(), ft.getSourceIp());
        }
        return null;
    }
}
