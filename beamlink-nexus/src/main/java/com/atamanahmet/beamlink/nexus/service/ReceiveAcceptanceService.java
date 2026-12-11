package com.atamanahmet.beamlink.nexus.service;

import com.atamanahmet.beamlink.common.exception.InsufficientDiskException;
import com.atamanahmet.beamlink.common.service.ConfirmationRule;
import com.atamanahmet.beamlink.common.service.DiskReserveRule;
import com.atamanahmet.beamlink.nexus.domain.FileTransfer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Creates the files of receive requests the user accepted.
 */
@Service
@RequiredArgsConstructor
public class ReceiveAcceptanceService {

    private final StorageService storageService;
    private final DirectoryTransferService directoryTransferService;
    private final DiskReserveProvider diskReserveProvider;

    /**
     * Rows that were not waiting are left alone. Nothing is created without room.
     */
    @Transactional
    public void createFiles(List<FileTransfer> rows) {
        List<FileTransfer> waiting = rows.stream()
                .filter(ft -> ConfirmationRule.isAwaiting(ft.getStatus(), ft.getFailureReason()))
                .toList();
        if (waiting.isEmpty()) {
            return;
        }
        long needed = waiting.stream()
                .filter(ft -> !Files.exists(storageService.storedPartialPath(ft)))
                .mapToLong(FileTransfer::getFileSize)
                .sum();
        if (!DiskReserveRule.allowed(
                storageService.usableBytes(), needed, diskReserveProvider.getBytes())) {
            throw new InsufficientDiskException();
        }
        createEmptyDirectories(waiting.get(0));
        waiting.forEach(ft -> storageService.allocatePartialFile(
                storageService.storedPartialPath(ft), ft.getFileSize()));
    }

    private void createEmptyDirectories(FileTransfer row) {
        if (row.getDirectoryTransferId() == null) {
            return;
        }
        directoryTransferService.findById(row.getDirectoryTransferId()).ifPresent(dt -> {
            Path root = TransferPath.resolveSegment(storageService.getUploadsDir(), dt.getDirectoryName());
            dt.getEmptyDirectories().forEach(dir ->
                    storageService.createDirectory(TransferPath.resolveRelative(root, dir)));
        });
    }
}
