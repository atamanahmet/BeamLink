package com.atamanahmet.beamlink.nexus.service;

import com.atamanahmet.beamlink.nexus.domain.FileTransfer;

import java.util.UUID;

/**
 * Finds the other device of a transfer row.
 */
final class Counterpart {

    private Counterpart() {
    }

    /**
     * Target device of a send row, else the source device of a receive row. Null when the row has none.
     */
    static UUID of(FileTransfer ft) {
        return ft.getTargetDeviceId() != null ? ft.getTargetDeviceId() : ft.getSourceDeviceId();
    }
}
