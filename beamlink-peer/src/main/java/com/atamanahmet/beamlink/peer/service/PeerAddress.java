package com.atamanahmet.beamlink.peer.service;

import com.atamanahmet.beamlink.peer.domain.FileTransfer;

record PeerAddress(String ip, int port) {

    /**
     * Address of the other device, or null when the row has none.
     */
    static PeerAddress from(FileTransfer ft) {
        if (ft.getTargetIp() != null && !ft.getTargetIp().isBlank()
                && ft.getTargetPort() != null) {
            return new PeerAddress(ft.getTargetIp(), ft.getTargetPort());
        }
        if (ft.getSourceIp() != null && !ft.getSourceIp().isBlank()
                && ft.getSourcePort() != null) {
            return new PeerAddress(ft.getSourceIp(), ft.getSourcePort());
        }
        return null;
    }
}
