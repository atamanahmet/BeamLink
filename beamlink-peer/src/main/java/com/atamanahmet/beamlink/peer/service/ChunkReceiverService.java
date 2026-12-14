package com.atamanahmet.beamlink.peer.service;

import com.atamanahmet.beamlink.common.constants.TransferConstants;
import com.atamanahmet.beamlink.common.service.ConfirmationRule;
import com.atamanahmet.beamlink.peer.domain.BatchTransfer;
import com.atamanahmet.beamlink.peer.domain.DirectoryTransfer;
import com.atamanahmet.beamlink.peer.domain.FileTransfer;
import com.atamanahmet.beamlink.common.domain.enums.GroupTransferStatus;
import com.atamanahmet.beamlink.common.domain.enums.PauseOwner;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.common.dto.ChunkAckResponse;
import com.atamanahmet.beamlink.common.dto.ReceiveBatchRequest;
import com.atamanahmet.beamlink.peer.dto.ReceiveDirectoryRequest;
import com.atamanahmet.beamlink.peer.dto.TransferLogDTO;
import com.atamanahmet.beamlink.common.exception.FileTransferException;
import com.atamanahmet.beamlink.common.exception.InsufficientDiskException;
import com.atamanahmet.beamlink.common.exception.InvalidRequestException;
import com.atamanahmet.beamlink.common.exception.OffsetMismatchException;
import com.atamanahmet.beamlink.common.exception.TransferErrorCodes;
import com.atamanahmet.beamlink.common.exception.TransferProtocolException;
import com.atamanahmet.beamlink.common.config.TransferProperties;
import com.atamanahmet.beamlink.peer.http.TransferHttpClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import com.atamanahmet.beamlink.common.service.DiskReserveRule;
import com.atamanahmet.beamlink.common.service.SourceAddressRule;
import com.atamanahmet.beamlink.common.service.FinalSizeRule;
import com.atamanahmet.beamlink.common.service.ReceiveOffsetRule;
import com.atamanahmet.beamlink.common.service.FileSizeRule;
import com.atamanahmet.beamlink.common.service.ChunkChecksumRule;
import com.atamanahmet.beamlink.common.service.GroupStatusRollup;
import com.atamanahmet.beamlink.common.service.NewIdRule;
import com.atamanahmet.beamlink.common.service.ReceiveFileChannels;
import com.atamanahmet.beamlink.common.service.ReceiveStallTracker;
@Slf4j
@Service
@RequiredArgsConstructor
public class ChunkReceiverService {

    private static final long RECEIVER_SAVE_INTERVAL_MS = 1000L;
    private static final String MOVE_FAILED_REASON = "Could not save the file to the download folder";

    private final FileTransferService fileTransferService;
    private final DirectoryTransferService directoryTransferService;
    private final BatchTransferService batchTransferService;
    private final TransferLogService transferLogService;
    private final DeviceService deviceService;
    private final StorageService storageService;
    private final ReceiveFileChannels receiveFileChannels;
    private final ReceiveStallTracker receiveStallTracker;
    private final TransferHttpClient transferHttpClient;
    private final TransferProperties transferProperties;
    private final DiskReserveProvider diskReserveProvider;
    private final ReceiveConfirmationStore confirmationStore;

    private final ConcurrentHashMap<UUID, Long> liveConfirmedOffset = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> lastReceiverSaveAt = new ConcurrentHashMap<>();

    /**
     * Called by target device when source initiates a transfer.
     * Creates the FileTransfer record and prepares the partial file on disk.
     */
    @Transactional
    public void prepareReceive(FileTransfer transfer, UUID callerDeviceId) {
        TransferPartyGuard.requireSource(callerDeviceId, transfer.getSourceDeviceId());
        FileSizeRule.requireValid(transfer.getFileSize());
        SourceAddressRule.requireValid(transfer.getSourceIp(), transfer.getSourcePort());
        requireNewFiles(Stream.of(transfer.getTransferId()));
        Path partialFile = resolvePartialLogged(
                transfer.getTransferId(), transfer.getFileName(), transfer.getSourceDeviceId());

        long required = transfer.getFileSize() - transfer.getConfirmedOffset();
        if (required < 0L) {
            required = 0L;
        }
        if (confirmationStore.isRequired()) {
            transfer.setFilePath(partialFile.toString());
            holdForAnswer(transfer);
            fileTransferService.save(transfer);
            log.info("Waiting for the user to accept: {}", transfer.getFileName());
            return;
        }
        requireRoom(required);

        storageService.allocatePartialFile(partialFile, transfer.getFileSize());
        transfer.setFilePath(partialFile.toString());
        fileTransferService.save(transfer);
        receiveStallTracker.touch(transfer.getTransferId());
        log.info("Prepared to receive: {} ({} bytes)", transfer.getFileName(), transfer.getFileSize());
        completeReceiveIfEmpty(transfer);
    }

     /**
     * Called by target when source registers a directory transfer.
     * Creates DirectoryTransfer record, empty dirs on disk,
     * allocates partial files, saves all in one batch.
     */
    @Transactional
    public void prepareReceiveDirectory(ReceiveDirectoryRequest request, UUID callerDeviceId) {
        TransferPartyGuard.requireSource(callerDeviceId, request.getSourceDeviceId());
        SourceAddressRule.requireValid(request.getSourceIp(), request.getSourcePort());
        NewIdRule.require(List.of(request.getDirectoryTransferId()),
                id -> directoryTransferService.findById(id).isPresent());
        requireNewFiles(request.getFiles().stream().map(ReceiveDirectoryRequest.FileEntry::getTransferId));
        UUID deviceId = request.getSourceDeviceId();
        Path dirRoot = resolveSegmentLogged(
                storageService.getUploadsDir(), request.getDirectoryName(), deviceId);
        List<String> emptyDirectories = request.getEmptyDirectories() != null
                ? request.getEmptyDirectories()
                : Collections.emptyList();
        for (String emptyDir : emptyDirectories) {
            resolveRelativeLogged(dirRoot, emptyDir, deviceId);
        }

        long required = 0L;
        List<Path> partialFiles = new ArrayList<>();
        for (ReceiveDirectoryRequest.FileEntry entry : request.getFiles()) {
            required += FileSizeRule.requireValid(entry.getFileSize());
            resolveRelativeLogged(dirRoot, entry.getRelativePath(), deviceId);
            partialFiles.add(resolvePartialLogged(entry.getTransferId(), entry.getFileName(), deviceId));
        }
        boolean ask = confirmationStore.isRequired();
        if (!ask) {
            requireRoom(required);
        }

        DirectoryTransfer dt = DirectoryTransfer.initiate(
                request.getDirectoryTransferId(),
                request.getDispatchId(),
                request.getSourceDeviceId(),
                null,
                null,
                0,
                request.getDirectoryName(),
                null,
                request.getTotalFiles(),
                request.getTotalSize(),
                emptyDirectories
        );
        dt.setStatus(ask ? GroupTransferStatus.PAUSED : GroupTransferStatus.ACTIVE);
        dt.setPausedBy(ask ? PauseOwner.TARGET : null);
        directoryTransferService.save(dt);

        if (!ask) {
            for (String emptyDir : emptyDirectories) {
                storageService.createDirectory(TransferPath.resolveRelative(dirRoot, emptyDir));
            }
        }

        List<FileTransfer> fileTransfers = new ArrayList<>();
        for (int i = 0; i < request.getFiles().size(); i++) {
            ReceiveDirectoryRequest.FileEntry entry = request.getFiles().get(i);
            long fileSize = FileSizeRule.requireValid(entry.getFileSize());
            FileTransfer ft = FileTransfer.initiate(
                    entry.getTransferId(),
                    request.getSourceDeviceId(),
                    null,
                    entry.getFileName(),
                    null,
                    fileSize
            );
            ft.setDirectoryTransferId(request.getDirectoryTransferId());
            ft.setRelativePath(entry.getRelativePath());
            ft.setDirectoryName(request.getDirectoryName());
            ft.setSourceIp(request.getSourceIp());
            ft.setSourcePort(request.getSourcePort());

            Path partialFile = partialFiles.get(i);
            ft.setFilePath(partialFile.toString());
            if (ask) {
                holdForAnswer(ft);
            } else {
                storageService.allocatePartialFile(partialFile, fileSize);
            }
            fileTransfers.add(ft);
        }

        fileTransferService.saveAll(fileTransfers);
        if (!ask) {
            fileTransfers.forEach(this::completeReceiveIfEmpty);
        }
        log.info("Prepared to receive directory: {} ({} files)", request.getDirectoryName(), fileTransfers.size());
    }

    /**
     * Called by target when source registers a batch transfer.
     * Creates BatchTransfer record, allocates partial files, saves all in one batch.
     */
    @Transactional
    public void prepareReceiveBatch(ReceiveBatchRequest request, UUID callerDeviceId) {
        TransferPartyGuard.requireSource(callerDeviceId, request.getSourceDeviceId());
        SourceAddressRule.requireValid(request.getSourceIp(), request.getSourcePort());
        NewIdRule.require(List.of(request.getBatchTransferId()),
                id -> batchTransferService.findById(id).isPresent());
        requireNewFiles(request.getFiles().stream().map(ReceiveBatchRequest.FileEntry::getTransferId));
        UUID deviceId = request.getSourceDeviceId();
        long required = 0L;
        List<Path> partialFiles = new ArrayList<>();
        for (ReceiveBatchRequest.FileEntry entry : request.getFiles()) {
            required += FileSizeRule.requireValid(entry.getFileSize());
            partialFiles.add(resolvePartialLogged(entry.getTransferId(), entry.getFileName(), deviceId));
        }
        boolean ask = confirmationStore.isRequired();
        if (!ask) {
            requireRoom(required);
        }

        BatchTransfer bt = BatchTransfer.initiate(
                request.getBatchTransferId(),
                request.getDispatchId(),
                request.getSourceDeviceId(),
                null,
                null,
                0,
                request.getTotalFiles(),
                request.getTotalSize()
        );
        bt.setStatus(ask ? GroupTransferStatus.PAUSED : GroupTransferStatus.ACTIVE);
        bt.setPausedBy(ask ? PauseOwner.TARGET : null);
        batchTransferService.save(bt);

        List<FileTransfer> fileTransfers = new ArrayList<>();
        for (int i = 0; i < request.getFiles().size(); i++) {
            ReceiveBatchRequest.FileEntry entry = request.getFiles().get(i);
            long fileSize = FileSizeRule.requireValid(entry.getFileSize());
            FileTransfer ft = FileTransfer.initiate(
                    entry.getTransferId(),
                    request.getSourceDeviceId(),
                    null,
                    entry.getFileName(),
                    null,
                    fileSize
            );
            ft.setBatchTransferId(request.getBatchTransferId());
            ft.setSourceIp(request.getSourceIp());
            ft.setSourcePort(request.getSourcePort());

            Path partialFile = partialFiles.get(i);
            ft.setFilePath(partialFile.toString());
            if (ask) {
                holdForAnswer(ft);
            } else {
                storageService.allocatePartialFile(partialFile, fileSize);
            }
            fileTransfers.add(ft);
        }

        fileTransferService.saveAll(fileTransfers);
        if (!ask) {
            fileTransfers.forEach(this::completeReceiveIfEmpty);
        }
        log.info("Prepared to receive batch: {} ({} files)", request.getBatchTransferId(), fileTransfers.size());
    }

    private static void holdForAnswer(FileTransfer transfer) {
        transfer.setStatus(TransferStatus.PAUSED);
        transfer.setPausedBy(PauseOwner.TARGET);
        transfer.setFailureReason(ConfirmationRule.AWAITING);
    }

    private void requireNewFiles(Stream<UUID> transferIds) {
        NewIdRule.require(transferIds.toList(),
                id -> fileTransferService.findByTransferId(id).isPresent());
    }

    private Path resolvePartialLogged(UUID transferId, String fileName, UUID deviceId) {
        try {
            return storageService.resolvePartialPath(transferId, fileName);
        } catch (InvalidRequestException e) {
            TransferPath.logReject(log, e, deviceId, fileName);
            throw e;
        }
    }

    private Path resolveSegmentLogged(Path root, String segment, UUID deviceId) {
        try {
            return TransferPath.resolveSegment(root, segment);
        } catch (InvalidRequestException e) {
            TransferPath.logReject(log, e, deviceId, segment);
            throw e;
        }
    }

    private Path resolveRelativeLogged(Path root, String relativeText, UUID deviceId) {
        try {
            return TransferPath.resolveRelative(root, relativeText);
        } catch (InvalidRequestException e) {
            TransferPath.logReject(log, e, deviceId, relativeText);
            throw e;
        }
    }

    /**
     * Hashes chunk bytes then writes. DB progress saved at most once per second, always on complete.
     */
    public ChunkAckResponse receiveChunk(
            UUID transferId,
            long offset,
            long length,
            InputStream chunkStream,
            String chunkSha256Header,
            UUID callerDeviceId) {
        FileTransfer transfer = loadTransfer(transferId);
        TransferPartyGuard.requireSource(callerDeviceId, transfer.getSourceDeviceId());
        transfer = activateIfQueued(transfer);
        requireActive(transfer);

        int maxChunk = transferProperties.getChunkSizeBytes();
        if (length < 0L || length > maxChunk) {
            throw new TransferProtocolException(
                    "INVALID_CHUNK_LENGTH",
                    "Chunk length out of bounds",
                    HttpStatus.BAD_REQUEST);
        }

        byte[] chunkBytes;
        try {
            chunkBytes = readExact(chunkStream, (int) length);
        } catch (IOException e) {
            throw new FileTransferException("Failed to read chunk body", e);
        }

        ChunkChecksumRule.Result hashResult = ChunkChecksumRule.check(chunkSha256Header, chunkBytes);
        if (hashResult == ChunkChecksumRule.Result.MISSING) {
            throw new TransferProtocolException(
                    "MISSING_CHUNK_SHA256",
                    "X-Chunk-SHA256 header required",
                    HttpStatus.BAD_REQUEST);
        }
        if (hashResult == ChunkChecksumRule.Result.MISMATCH) {
            throw new TransferProtocolException(
                    "CHUNK_CHECKSUM_MISMATCH",
                    "Chunk checksum mismatch",
                    HttpStatus.UNPROCESSABLE_ENTITY);
        }

        long expected = liveConfirmedOffset.getOrDefault(transferId, transfer.getConfirmedOffset());
        ReceiveOffsetRule.Decision decision = ReceiveOffsetRule.decide(offset, length, expected);
        if (decision == ReceiveOffsetRule.Decision.DUPLICATE) {
            return new ChunkAckResponse(expected, expected >= transfer.getFileSize());
        }
        if (decision != ReceiveOffsetRule.Decision.ACCEPT) {
            throw new OffsetMismatchException(expected);
        }

        if (!hasRoom(length)) {
            pauseForInsufficientDisk(transfer);
            throw new InsufficientDiskException();
        }

        requireActive(loadTransfer(transferId));

        Path partialFile = storageService.storedPartialPath(transfer);
        long bytesWritten;
        try {
            bytesWritten = receiveFileChannels.write(
                    transferId, partialFile, offset, new ByteArrayInputStream(chunkBytes));
        } catch (RuntimeException e) {
            if (causedByIo(e) && !hasRoom(length)) {
                pauseForInsufficientDisk(transfer);
                throw new InsufficientDiskException();
            }
            receiveFileChannels.close(transferId);
            receiveStallTracker.remove(transferId);
            throw e;
        }
        long newOffset = offset + bytesWritten;
        Instant now = Instant.now();

        if (transfer.getLastChunkAt() != null) {
            long delta = now.toEpochMilli() - transfer.getLastChunkAt().toEpochMilli();
            transfer.setActiveTransferMs(transfer.getActiveTransferMs() + delta);
        }

        transfer.setConfirmedOffset(newOffset);
        transfer.setLastChunkAt(now);
        liveConfirmedOffset.put(transferId, newOffset);
        receiveStallTracker.touch(transferId);
        if (transfer.getStalledAt() != null) {
            transfer.setStalledAt(null);
            fileTransferService.clearStalled(transferId);
        }

        boolean complete = newOffset >= transfer.getFileSize();
        if (complete) {
            receiveFileChannels.close(transferId);
            if (!verifyFinalSizeOrFail(transfer, transferId)) {
                throw new TransferProtocolException(
                        "SIZE_MISMATCH",
                        "Confirmed size does not match expected size",
                        HttpStatus.CONFLICT);
            }
            if (fileTransferService.completeIfRunning(
                    transferId, newOffset, now, transfer.getActiveTransferMs()) != 1
                    || !moveOrFail(transfer)) {
                dropLiveState(transferId);
                throw notActive();
            }
            logCompletedTransfer(transfer);
            log.info("Transfer completed: {}", transfer.getFileName());
            dropLiveState(transferId);
            checkAndCompleteParent(transfer);
        } else {
            long nowMs = System.currentTimeMillis();
            Long last = lastReceiverSaveAt.get(transferId);
            if (last == null || nowMs - last >= RECEIVER_SAVE_INTERVAL_MS) {
                if (fileTransferService.updateProgress(
                        transferId, newOffset, now, transfer.getActiveTransferMs()) != 1) {
                    dropLiveState(transferId);
                    throw notActive();
                }
                lastReceiverSaveAt.put(transferId, nowMs);
            }
        }

        return new ChunkAckResponse(newOffset, complete);
    }

    /**
     * The first chunk of a queued group file makes it ACTIVE and starts the stall timer.
     */
    private FileTransfer activateIfQueued(FileTransfer transfer) {
        if (transfer.getStatus() != TransferStatus.PENDING) {
            return transfer;
        }
        fileTransferService.activateIfPending(transfer.getTransferId());
        receiveStallTracker.touch(transfer.getTransferId());
        return loadTransfer(transfer.getTransferId());
    }

    private FileTransfer loadTransfer(UUID transferId) {
        return fileTransferService.findByTransferId(transferId)
                .orElseThrow(() -> new FileTransferException("Transfer not found: " + transferId, null));
    }

    /**
     * PAUSED answers 409 TRANSFER_PAUSED so the sender holds. Any other non ACTIVE status
     * answers 409 TRANSFER_NOT_ACTIVE so the sender stops.
     */
    private static void requireActive(FileTransfer transfer) {
        if (transfer.getStatus() == TransferStatus.PAUSED) {
            throw TransferProtocolException.paused(
                    "Transfer is paused",
                    transfer.getPausedBy(),
                    transfer.getStalledAt() != null
                            ? TransferConstants.STALL_REASON
                            : transfer.getFailureReason());
        }
        if (transfer.getStatus() != TransferStatus.ACTIVE) {
            throw notActive();
        }
    }

    private static TransferProtocolException notActive() {
        return new TransferProtocolException(
                TransferErrorCodes.TRANSFER_NOT_ACTIVE,
                "Transfer is not active",
                HttpStatus.CONFLICT);
    }

    /**
     * Forgets the live offset, save timer and stall entry of a transfer.
     */
    private void dropLiveState(UUID transferId) {
        liveConfirmedOffset.remove(transferId);
        lastReceiverSaveAt.remove(transferId);
        receiveStallTracker.remove(transferId);
    }

    /**
     * Reads exactly length bytes from the stream into a new buffer.
     */
    private static byte[] readExact(InputStream in, int length) throws IOException {
        byte[] buf = new byte[length];
        int off = 0;
        while (off < length) {
            int n = in.read(buf, off, length - off);
            if (n < 0) {
                throw new IOException("Unexpected end of chunk body at " + off + " of " + length);
            }
            off += n;
        }
        return buf;
    }

    /**
     * Moves a 0 byte receive to COMPLETED. No chunks will arrive.
     */
    void completeReceiveIfEmpty(FileTransfer transfer) {
        if (transfer.getFileSize() != 0L) {
            return;
        }
        fileTransferService.activateIfPending(transfer.getTransferId());
        if (fileTransferService.completeIfRunning(
                transfer.getTransferId(),
                transfer.getConfirmedOffset(),
                transfer.getLastChunkAt(),
                transfer.getActiveTransferMs()) != 1) {
            return;
        }
        if (!moveOrFail(transfer)) {
            return;
        }
        logCompletedTransfer(transfer);
        log.info("Transfer completed: {}", transfer.getFileName());
        receiveStallTracker.remove(transfer.getTransferId());
        checkAndCompleteParent(transfer);
    }

    /**
     * Moves a completed receive into place. A failed move marks the row FAILED and keeps the partial.
     */
    private boolean moveOrFail(FileTransfer transfer) {
        try {
            storageService.moveToFinalLocation(transfer);
            return true;
        } catch (IllegalStateException e) {
            log.error("Could not save received file transferId={}", transfer.getTransferId(), e);
            if (fileTransferService.failIfCompleted(
                    transfer.getTransferId(), MOVE_FAILED_REASON) == 1) {
                checkAndCompleteParent(transfer);
            }
            dropLiveState(transfer.getTransferId());
            return false;
        }
    }

    /**
     * Last chunk: confirmed bytes must equal file size. Marks FAILED on mismatch.
     */
    private boolean verifyFinalSizeOrFail(FileTransfer transfer, UUID transferId) {
        if (FinalSizeRule.matches(transfer.getConfirmedOffset(), transfer.getFileSize())) {
            return true;
        }
        log.warn("Size mismatch for transfer {}: confirmed={} expected={}",
                transferId, transfer.getConfirmedOffset(), transfer.getFileSize());
        markSizeMismatch(transfer, transferId);
        return false;
    }

    private void markSizeMismatch(FileTransfer transfer, UUID transferId) {
        if (fileTransferService.failIfRunning(
                transferId, "SIZE_MISMATCH", transfer.getConfirmedOffset()) != 1) {
            dropLiveState(transferId);
            throw notActive();
        }
        storageService.deletePartialFile(transfer);
        dropLiveState(transferId);
        if (transfer.getSourceIp() != null && transfer.getSourcePort() != null) {
            transferHttpClient.notifyFailToPeer(
                    transfer.getSourceIp(),
                    transfer.getSourcePort(),
                    transferId,
                    "SIZE_MISMATCH");
        }
        checkAndCompleteParent(transfer);
    }

    /**
     * Flushes live confirmedOffset to DB and closes the receive channel.
     */
    @Transactional
    public void onReceivePaused(UUID transferId) {
        fileTransferService.findByTransferId(transferId).ifPresent(ft -> {
            long live = liveConfirmedOffset.getOrDefault(transferId, ft.getConfirmedOffset());
            fileTransferService.updateProgress(
                    transferId, live, ft.getLastChunkAt(), ft.getActiveTransferMs());
            liveConfirmedOffset.put(transferId, live);
            lastReceiverSaveAt.remove(transferId);
        });
        receiveFileChannels.close(transferId);
        receiveStallTracker.remove(transferId);
    }

    private void logCompletedTransfer(FileTransfer transfer) {
        try {
            double speedMbps = transfer.getActiveTransferMs() > 0
                    ? (double) transfer.getFileSize() * 8.0 / transfer.getActiveTransferMs() / 1000.0
                    : 0.0;

            TransferLogDTO dto = TransferLogDTO.builder()
                    .id(UUID.randomUUID())
                    .filename(transfer.getFileName())
                    .fileSize(transfer.getFileSize())
                    .fromDeviceId(transfer.getSourceDeviceId())
                    .toDeviceId(deviceService.getDeviceId())
                    .toDeviceName(deviceService.getDeviceName())
                    .averageSpeedMbps(speedMbps)
                    .timestamp(Instant.now())
                    .build();

            transferLogService.logTransfer(dto);
        } catch (Exception e) {
            log.warn("Failed to log completed transfer, file was saved successfully", e);
        }

    }

    @Transactional
    protected void checkAndCompleteParent(FileTransfer transfer) {
        if (transfer.getBatchTransferId() != null) {
            UUID batchId = transfer.getBatchTransferId();
            List<FileTransfer> siblings = fileTransferService.findByBatchTransferId(batchId);
            if (hasInProgressChild(siblings)) {
                return;
            }

            GroupTransferStatus status = GroupStatusRollup.fromChildren(
                    siblings.stream().map(FileTransfer::getStatus).toList());
            batchTransferService.updateStatus(batchId, status);
            log.info("Batch rollup on receiver: {} -> {}", batchId, status);
        }

        if (transfer.getDirectoryTransferId() != null) {
            UUID dirId = transfer.getDirectoryTransferId();
            List<FileTransfer> siblings = fileTransferService.findByDirectoryTransferId(dirId);
            if (hasInProgressChild(siblings)) {
                return;
            }

            GroupTransferStatus status = GroupStatusRollup.fromChildren(
                    siblings.stream().map(FileTransfer::getStatus).toList());
            directoryTransferService.updateStatus(dirId, status);
            log.info("Directory rollup on receiver: {} -> {}", dirId, status);
        }
    }

    private static boolean hasInProgressChild(List<FileTransfer> siblings) {
        return siblings.stream().anyMatch(ft -> {
            TransferStatus s = ft.getStatus();
            return s == TransferStatus.ACTIVE
                    || s == TransferStatus.PAUSED
                    || s == TransferStatus.PENDING;
        });
    }

    public long getConfirmedOffset(UUID transferId, UUID callerDeviceId) {
        FileTransfer transfer = fileTransferService.findByTransferId(transferId)
                .orElseThrow(() -> new FileTransferException("Transfer not found: " + transferId, null));
        TransferPartyGuard.requireSource(callerDeviceId, transfer.getSourceDeviceId());
        Long live = liveConfirmedOffset.get(transferId);
        if (live != null) {
            return live;
        }
        return transfer.getConfirmedOffset();
    }

    @Transactional
    public void cancelReceive(UUID transferId, UUID callerDeviceId) {
        fileTransferService.findByTransferId(transferId).ifPresent(ft -> {
            TransferPartyGuard.requireParty(
                    callerDeviceId, ft.getSourceDeviceId(), ft.getTargetDeviceId());
            cancelRunningReceive(ft);
        });
    }

    /**
     * Cancels an unfinished receive row. Only when the row changed,
     * closes the receive channel, deletes the partial file and returns true.
     */
    public boolean cancelRunningReceive(FileTransfer ft) {
        UUID transferId = ft.getTransferId();
        long live = liveConfirmedOffset.getOrDefault(transferId, ft.getConfirmedOffset());
        if (fileTransferService.cancelIfRunning(transferId, live) != 1) {
            return false;
        }
        receiveFileChannels.close(transferId);
        storageService.deletePartialFile(ft);
        dropLiveState(transferId);
        return true;
    }

    /**
     * Peer fail-notify: mark receive side FAILED and delete partial.
     */
    @Transactional
    public void failReceive(UUID transferId, String reason, UUID callerDeviceId) {
        fileTransferService.findByTransferId(transferId).ifPresent(ft -> {
            TransferPartyGuard.requireParty(
                    callerDeviceId, ft.getSourceDeviceId(), ft.getTargetDeviceId());
            long live = liveConfirmedOffset.getOrDefault(transferId, ft.getConfirmedOffset());
            if (fileTransferService.failIfRunning(transferId, reason, live) != 1) {
                return;
            }
            receiveFileChannels.close(transferId);
            storageService.deletePartialFile(ft);
            dropLiveState(transferId);
            checkAndCompleteParent(ft);
        });
    }

    /**
     * Closes the receive channel before expiry deletes the partial file.
     */
    public void onReceiveExpired(UUID transferId) {
        receiveFileChannels.close(transferId);
        dropLiveState(transferId);
    }

    /**
     * True when usable space covers bytesNeeded plus the reserve.
     */
    private boolean hasRoom(long bytesNeeded) {
        return DiskReserveRule.allowed(
                storageService.usableBytes(),
                bytesNeeded,
                diskReserveProvider.getBytes());
    }

    /**
     * Prepare-time refusal. Does not pause a row.
     */
    private void requireRoom(long bytesNeeded) {
        if (!hasRoom(bytesNeeded)) {
            throw new InsufficientDiskException();
        }
    }

    /**
     * True when an IOException caused this runtime failure.
     */
    private static boolean causedByIo(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof IOException) {
                return true;
            }
        }
        return false;
    }

    /**
     * Pauses the receive row, keeps the partial, tells the sender.
     */
    private void pauseForInsufficientDisk(FileTransfer transfer) {
        UUID transferId = transfer.getTransferId();
        long live = liveConfirmedOffset.getOrDefault(transferId, transfer.getConfirmedOffset());
        if (fileTransferService.pauseIfRunning(
                transferId, PauseOwner.TARGET, DiskReserveRule.CODE, live) != 1) {
            dropLiveState(transferId);
            throw notActive();
        }
        liveConfirmedOffset.put(transferId, live);
        receiveFileChannels.close(transferId);
        receiveStallTracker.remove(transferId);
        lastReceiverSaveAt.remove(transferId);
        if (transfer.getSourceIp() != null && transfer.getSourcePort() != null) {
            transferHttpClient.notifyPauseToPeer(
                    transfer.getSourceIp(),
                    transfer.getSourcePort(),
                    transferId,
                    PauseOwner.TARGET,
                    DiskReserveRule.CODE);
        }
    }
}
