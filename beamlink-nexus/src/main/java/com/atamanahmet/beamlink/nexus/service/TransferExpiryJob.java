package com.atamanahmet.beamlink.nexus.service;

import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.common.service.IdleExpiryRule;
import com.atamanahmet.beamlink.nexus.domain.FileTransfer;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Counts idle time and picks the transfers that are due.
 */
@Component
@RequiredArgsConstructor
public class TransferExpiryJob {

    private static final long TICK_MS = IdleExpiryRule.TICK_MINUTES * 60_000L;

    private final FileTransferService fileTransferService;
    private final TransferExpiryStore expiryStore;
    private final TransferExpiryService expiryService;

    /**
     * The first run waits one tick, so a restart adds no idle time.
     */
    @Scheduled(initialDelay = TICK_MS, fixedDelay = TICK_MS)
    public void expireStaleTransfers() {
        fileTransferService.addIdleMinutes(IdleExpiryRule.TICK_MINUTES);
        List<FileTransfer> unfinished = fileTransferService.findByStatusIn(
                List.of(TransferStatus.ACTIVE, TransferStatus.PAUSED, TransferStatus.PENDING));
        Set<UUID> due = IdleExpiryRule.expired(
                withGroupFiles(unfinished).stream().map(TransferExpiryJob::entry).toList(),
                expiryStore.runningHours(),
                expiryStore.pausedHours());
        expiryService.expire(unfinished.stream()
                .filter(ft -> due.contains(ft.getTransferId()))
                .toList());
    }

    /**
     * Adds the finished files of each unfinished group, their activity keeps the group alive.
     */
    private List<FileTransfer> withGroupFiles(List<FileTransfer> unfinished) {
        List<FileTransfer> all = new ArrayList<>(unfinished.stream()
                .filter(ft -> groupId(ft) == null)
                .toList());
        unfinished.stream().map(FileTransfer::getBatchTransferId).filter(Objects::nonNull).distinct()
                .forEach(id -> all.addAll(fileTransferService.findByBatchTransferId(id)));
        unfinished.stream().map(FileTransfer::getDirectoryTransferId).filter(Objects::nonNull).distinct()
                .forEach(id -> all.addAll(fileTransferService.findByDirectoryTransferId(id)));
        return all;
    }

    private static UUID groupId(FileTransfer ft) {
        return ft.getBatchTransferId() != null
                ? ft.getBatchTransferId()
                : ft.getDirectoryTransferId();
    }

    private static IdleExpiryRule.Entry entry(FileTransfer ft) {
        return new IdleExpiryRule.Entry(
                ft.getTransferId(), groupId(ft), ft.getStatus(), ft.getIdleMinutes());
    }
}
