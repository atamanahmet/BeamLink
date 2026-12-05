package com.atamanahmet.beamlink.nexus.service;

import com.atamanahmet.beamlink.nexus.config.NexusConfig;
import com.atamanahmet.beamlink.nexus.domain.FileTransfer;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class TransferExpiryJob {

    private final FileTransferService fileTransferService;
    private final NexusConfig nexusConfig;
    private final StorageService storageService;
    private final ChunkReceiverService chunkReceiverService;

    @Scheduled(fixedDelay = 3_600_000)
    @Transactional
    public void expireStaleTransfers() {
        Instant now = Instant.now();
        List<FileTransfer> stale = new ArrayList<>();
        stale.addAll(this.fileTransferService.findByStatusAndExpiresAtBefore(TransferStatus.ACTIVE, now));
        stale.addAll(this.fileTransferService.findByStatusAndExpiresAtBefore(TransferStatus.PAUSED, now));
        if (!stale.isEmpty()) {
            for (FileTransfer transfer : stale) {
                int updated = this.fileTransferService.expireIfRunning(transfer.getTransferId());
                if (updated == 1) {
                    chunkReceiverService.onReceiveExpired(transfer.getTransferId());
                    this.storageService.deletePartialFile(transfer);
                    log.info("Transfer expired: {} ({})", transfer.getFileName(), transfer.getTransferId());
                }
            }
        }
    }
}