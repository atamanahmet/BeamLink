package com.atamanahmet.beamlink.peer.service;

import com.atamanahmet.beamlink.peer.domain.FileTransfer;
import com.atamanahmet.beamlink.peer.http.TransferHttpClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Expires transfers: row, partial file, group status and the other device.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TransferExpiryService {

    private final FileTransferService fileTransferService;
    private final StorageService storageService;
    private final ChunkReceiverService chunkReceiverService;
    private final BatchTransferService batchTransferService;
    private final DirectoryTransferService directoryTransferService;
    private final TransferHttpClient transferHttpClient;

    /**
     * Expires the rows that are still unfinished, then tells the other device about those.
     */
    public void expire(List<FileTransfer> transfers) {
        List<FileTransfer> expired = transfers.stream().filter(this::expireLocally).toList();
        rollUpGroups(expired);
        expired.forEach(this::notifyPeer);
    }

    /**
     * Applies expiry from the other device without echoing another notify.
     */
    public void applyExpireNotify(UUID transferId, UUID callerDeviceId) {
        fileTransferService.findByTransferId(transferId).ifPresent(ft -> {
            TransferPartyGuard.requireParty(
                    callerDeviceId, ft.getSourceDeviceId(), ft.getTargetDeviceId());
            if (expireLocally(ft)) {
                rollUpGroups(List.of(ft));
            }
        });
    }

    private boolean expireLocally(FileTransfer transfer) {
        if (fileTransferService.expireIfRunning(transfer.getTransferId()) != 1) {
            return false;
        }
        chunkReceiverService.onReceiveExpired(transfer.getTransferId());
        storageService.deletePartialFile(transfer);
        log.info("Transfer expired: {} ({})", transfer.getFileName(), transfer.getTransferId());
        return true;
    }

    private void rollUpGroups(List<FileTransfer> expired) {
        expired.stream().map(FileTransfer::getBatchTransferId).filter(Objects::nonNull).distinct()
                .forEach(batchTransferService::applyChildStatusRollup);
        expired.stream().map(FileTransfer::getDirectoryTransferId).filter(Objects::nonNull).distinct()
                .forEach(directoryTransferService::applyChildStatusRollup);
    }

    private void notifyPeer(FileTransfer transfer) {
        PeerAddress peer = PeerAddress.from(transfer);
        if (peer == null) {
            log.warn("No peer address stored for transfer {}, skipping expire notify",
                    transfer.getTransferId());
            return;
        }
        transferHttpClient.notifyExpireToPeer(peer.ip(), peer.port(), transfer.getTransferId());
    }
}
