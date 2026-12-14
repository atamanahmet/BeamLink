package com.atamanahmet.beamlink.nexus.service;

import com.atamanahmet.beamlink.common.domain.enums.PauseOwner;
import org.springframework.transaction.annotation.Transactional;
import com.atamanahmet.beamlink.nexus.domain.BatchTransfer;
import com.atamanahmet.beamlink.nexus.domain.FileTransfer;
import com.atamanahmet.beamlink.common.domain.enums.GroupTransferStatus;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.common.exception.FileTransferException;
import com.atamanahmet.beamlink.nexus.repository.BatchTransferRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.atamanahmet.beamlink.common.service.GroupStatusRollup;

@Service
@RequiredArgsConstructor
public class BatchTransferService implements GroupTransferService {

    private final BatchTransferRepository batchTransferRepository;
    private final FileTransferService fileTransferService;

    public BatchTransfer create(
            UUID batchTransferId,
            UUID sourceDeviceId,
            UUID targetDeviceId,
            String targetIp,
            int targetPort,
            int totalFiles,
            long totalSize,
            UUID dispatchId
    ) {
        BatchTransfer bt = BatchTransfer.initiate(
                batchTransferId, dispatchId, sourceDeviceId, targetDeviceId,
                targetIp, targetPort, totalFiles, totalSize);
        return batchTransferRepository.save(bt);
    }

    public Optional<BatchTransfer> findById(UUID batchTransferId) {
        return batchTransferRepository.findById(batchTransferId);
    }

    public BatchTransfer get(UUID batchTransferId) {
        return batchTransferRepository.findByBatchTransferId(batchTransferId)
                .orElseThrow(() -> new FileTransferException(
                        "Batch transfer not found: " + batchTransferId, null));
    }

    public BatchTransfer save(BatchTransfer batchTransfer) {
        return batchTransferRepository.save(batchTransfer);
    }

    public void delete(BatchTransfer batchTransfer) {
        batchTransferRepository.delete(batchTransfer);
    }

    public List<BatchTransfer> findAll() {
        return batchTransferRepository.findAll();
    }

    public List<BatchTransfer> getAll() {
        return batchTransferRepository.findAllByOrderByCreatedAtDesc();
    }

    /**
     * Deletes every batch transfer row.
     */
    public void deleteAll() {
        batchTransferRepository.deleteAll();
    }

    public long countByStatus(GroupTransferStatus status) {
        return batchTransferRepository.countByStatus(status);
    }

    public void saveChildren(List<FileTransfer> fileTransfers) {
        fileTransferService.saveAll(fileTransfers);
    }

    /**
     * Fails the children that are not finished yet.
     */
    public void failChildren(List<FileTransfer> fileTransfers, String reason) {
        fileTransfers.forEach(ft ->
                fileTransferService.failIfRunning(ft.getTransferId(), reason, 0L));
    }

    @Override
    public UUID getGroupId() {
        throw new UnsupportedOperationException(
                "Use getStatus(UUID) and getOrderedQueue(UUID) directly");
    }

    @Override
    public GroupTransferStatus getStatus(UUID groupId) {
        return get(groupId).getStatus();
    }

    @Override
    public List<FileTransfer> getOrderedQueue(UUID groupId) {
        List<FileTransfer> children =
                fileTransferService.findByBatchTransferId(groupId);

        List<FileTransfer> queue = new ArrayList<>();
        children.stream()
                .filter(ft -> ft.getStatus() == TransferStatus.PAUSED)
                .forEach(queue::add);
        children.stream()
                .filter(ft -> ft.getStatus() == TransferStatus.ACTIVE
                        || ft.getStatus() == TransferStatus.PENDING)
                .forEach(queue::add);
        return queue;
    }

    @Override
    public List<FileTransfer> getAllChildren(UUID groupId) {
        return fileTransferService.findByBatchTransferId(groupId);
    }

    @Override
    @Transactional
    public void markActive(UUID groupId) {
        updateStatus(groupId, GroupTransferStatus.ACTIVE);
    }

    @Override
    @Transactional
    public void markFailed(UUID groupId) {
        updateStatus(groupId, GroupTransferStatus.FAILED);
    }

    @Override
    @Transactional
    public void applyChildStatusRollup(UUID groupId) {
        updateStatus(groupId, GroupStatusRollup.fromChildren(
                getAllChildren(groupId).stream().map(FileTransfer::getStatus).toList()));
    }

    /**
     * Sets the group status. A finished group keeps its status.
     */
    @Transactional
    public void updateStatus(UUID groupId, GroupTransferStatus status) {
        batchTransferRepository.updateStatusIfUnfinished(
                groupId, status, status == GroupTransferStatus.COMPLETED ? Instant.now() : null);
    }

    /**
     * Sets or clears the pause owner of an unfinished group.
     */
    @Transactional
    public void updatePausedBy(UUID groupId, PauseOwner pausedBy) {
        batchTransferRepository.updatePausedByIfUnfinished(groupId, pausedBy);
    }
}