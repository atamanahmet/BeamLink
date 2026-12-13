package com.atamanahmet.beamlink.nexus.service;

import com.atamanahmet.beamlink.common.constants.TransferConstants;
import com.atamanahmet.beamlink.common.service.StallRetryRule;
import com.atamanahmet.beamlink.nexus.domain.FileTransfer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Slf4j
@Component
@RequiredArgsConstructor
public class ReceiveStallResumeJob {

    private final FileTransferService fileTransferService;
    private final TransferManagementService transferManagementService;

    /**
     * Asks the sender to continue stalled receives while their retry window is open.
     */
    @Scheduled(fixedDelay = TransferConstants.STALL_RETRY_INTERVAL_MS)
    public void retryStalled() {
        Instant now = Instant.now();
        for (FileTransfer ft : fileTransferService.findStalledPaused()) {
            if (!StallRetryRule.shouldRetry(ft.getStatus(), ft.getPausedBy(), ft.getStalledAt(), now)) {
                continue;
            }
            try {
                transferManagementService.retryStalled(ft.getTransferId());
            } catch (Exception e) {
                log.debug("Stall retry failed for {}: {}", ft.getTransferId(), e.getMessage());
            }
        }
    }
}
