package com.atamanahmet.beamlink.nexus.service;

import com.atamanahmet.beamlink.nexus.domain.FileTransfer;
import com.atamanahmet.beamlink.common.domain.enums.PauseOwner;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.nexus.repository.FileTransferRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class FileTransferService {

    private final FileTransferRepository fileTransferRepository;

    public FileTransfer save(FileTransfer transfer) {
        return fileTransferRepository.save(transfer);
    }

    public List<FileTransfer> saveAll(Iterable<FileTransfer> transfers) {
        return fileTransferRepository.saveAll(transfers);
    }

    public void delete(FileTransfer transfer) {
        fileTransferRepository.delete(transfer);
    }

    /**
     * Deletes every file transfer row.
     */
    public void deleteAll() {
        fileTransferRepository.deleteAll();
    }

    public Optional<FileTransfer> findByTransferId(UUID transferId) {
        return fileTransferRepository.findByTransferId(transferId);
    }

    public Optional<TransferStatus> findStatusByTransferId(UUID transferId) {
        return fileTransferRepository.findStatusByTransferId(transferId);
    }

    public List<FileTransfer> findByStatus(TransferStatus status) {
        return fileTransferRepository.findByStatus(status);
    }

    public long countByStatus(TransferStatus status) {
        return fileTransferRepository.countByStatus(status);
    }

    public List<FileTransfer> findByStatusIn(Collection<TransferStatus> statuses) {
        return fileTransferRepository.findByStatusIn(statuses);
    }

    public List<FileTransfer> findAllByOrderByCreatedAtDesc() {
        return fileTransferRepository.findAllByOrderByCreatedAtDesc();
    }

    public List<FileTransfer> findByTargetDeviceIdAndStatus(UUID deviceId, TransferStatus status) {
        return fileTransferRepository.findByTargetDeviceIdAndStatus(deviceId, status);
    }

    public List<FileTransfer> findByDirectoryTransferId(UUID directoryTransferId) {
        return fileTransferRepository.findByDirectoryTransferId(directoryTransferId);
    }

    public List<FileTransfer> findByDirectoryTransferIdAndStatus(
            UUID directoryTransferId, TransferStatus status) {
        return fileTransferRepository.findByDirectoryTransferIdAndStatus(directoryTransferId, status);
    }

    public List<FileTransfer> findByBatchTransferId(UUID batchTransferId) {
        return fileTransferRepository.findByBatchTransferId(batchTransferId);
    }

    public List<FileTransfer> findByBatchTransferIdAndStatus(
            UUID batchTransferId, TransferStatus status) {
        return fileTransferRepository.findByBatchTransferIdAndStatus(batchTransferId, status);
    }

    /**
     * Writes progress without changing status.
     */
    @Transactional
    public int updateProgress(
            UUID transferId, long offset, Instant lastChunkAt, long activeTransferMs) {
        return fileTransferRepository.updateProgress(
                transferId, offset, lastChunkAt, activeTransferMs);
    }

    /**
     * Completes an ACTIVE or PAUSED row with final progress.
     */
    @Transactional
    public int completeIfRunning(
            UUID transferId, long offset, Instant lastChunkAt, long activeTransferMs) {
        return fileTransferRepository.completeIfRunning(
                transferId, offset, lastChunkAt, activeTransferMs);
    }

    /**
     * Expires an ACTIVE, PAUSED or PENDING row.
     */
    @Transactional
    public int expireIfRunning(UUID transferId) {
        return fileTransferRepository.expireIfRunning(transferId);
    }

    /**
     * Activates a PENDING row.
     */
    @Transactional
    public int activateIfPending(UUID transferId) {
        return fileTransferRepository.activateIfPending(transferId);
    }

    /**
     * Resumes a PAUSED row.
     */
    @Transactional
    public int resumeIfPaused(UUID transferId) {
        return fileTransferRepository.resumeIfPaused(transferId);
    }

    /**
     * Cancels an ACTIVE, PAUSED or PENDING row with final offset.
     */
    @Transactional
    public int cancelIfRunning(UUID transferId, long offset) {
        return fileTransferRepository.cancelIfRunning(transferId, offset);
    }

    /**
     * Fails an ACTIVE, PAUSED or PENDING row with reason and offset.
     */
    @Transactional
    public int failIfRunning(UUID transferId, String reason, long offset) {
        return fileTransferRepository.failIfRunning(transferId, reason, offset);
    }

    /**
     * Fails a completed row whose file could not be saved.
     */
    @Transactional
    public int failIfCompleted(UUID transferId, String reason) {
        return fileTransferRepository.failIfCompleted(transferId, reason);
    }

    /**
     * Pauses an ACTIVE or PAUSED row with owner, reason and offset.
     */
    @Transactional
    public int pauseIfRunning(UUID transferId, PauseOwner pausedBy, String reason, long offset) {
        return fileTransferRepository.pauseIfRunning(transferId, pausedBy, reason, offset);
    }

    /**
     * Puts a PAUSED row back to PENDING.
     */
    @Transactional
    public int requeueIfPaused(UUID transferId) {
        return fileTransferRepository.requeueIfPaused(transferId);
    }

    /**
     * Pauses an ACTIVE, PAUSED or PENDING row.
     */
    @Transactional
    public int pauseIfUnfinished(UUID transferId, PauseOwner pausedBy, String reason) {
        return fileTransferRepository.pauseIfUnfinished(transferId, pausedBy, reason);
    }

    /**
     * Reopens a PAUSED receive with the given status.
     */
    @Transactional
    public int reopenIfPaused(UUID transferId, TransferStatus status) {
        return fileTransferRepository.reopenIfPaused(transferId, status);
    }

    @Transactional
    public int updateSpeedLimit(UUID transferId, Double limitMbps) {
        return fileTransferRepository.updateSpeedLimit(transferId, limitMbps);
    }

    @Transactional
    public int markStalled(UUID transferId) {
        return fileTransferRepository.markStalled(transferId, Instant.now());
    }

    @Transactional
    public int clearStalled(UUID transferId) {
        return fileTransferRepository.clearStalled(transferId);
    }

    public List<FileTransfer> findStalledPaused() {
        return fileTransferRepository.findByStatusAndStalledAtIsNotNull(TransferStatus.PAUSED);
    }

    @Transactional
    public int addIdleMinutes(int minutes) {
        return fileTransferRepository.addIdleMinutes(minutes);
    }
}
