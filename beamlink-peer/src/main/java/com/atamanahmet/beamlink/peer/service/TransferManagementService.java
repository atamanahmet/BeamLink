package com.atamanahmet.beamlink.peer.service;

import com.atamanahmet.beamlink.common.constants.TransferConstants;
import com.atamanahmet.beamlink.common.service.ConfirmationRule;
import com.atamanahmet.beamlink.peer.domain.BatchTransfer;
import com.atamanahmet.beamlink.peer.domain.DirectoryTransfer;
import com.atamanahmet.beamlink.peer.domain.FileTransfer;
import com.atamanahmet.beamlink.common.domain.enums.GroupTransferStatus;
import com.atamanahmet.beamlink.common.domain.enums.PauseOwner;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.common.exception.FileTransferException;
import com.atamanahmet.beamlink.common.exception.InsufficientDiskException;
import com.atamanahmet.beamlink.common.exception.InvalidRequestException;
import com.atamanahmet.beamlink.common.exception.TransferErrorCodes;
import com.atamanahmet.beamlink.common.exception.TransferProtocolException;
import com.atamanahmet.beamlink.peer.http.TransferHttpClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.atamanahmet.beamlink.common.service.DiskReserveRule;
import com.atamanahmet.beamlink.common.service.GroupStatusRollup;
import com.atamanahmet.beamlink.common.service.PausedByResolver;
import com.atamanahmet.beamlink.common.service.ResumePolicy;
import com.atamanahmet.beamlink.common.service.SendStopRule;
import com.atamanahmet.beamlink.common.service.ReceiveStallTracker;
@Slf4j
@Service
@RequiredArgsConstructor
public class TransferManagementService {

    private final TransferSenderService transferSenderService;
    private final BatchSenderService batchSenderService;
    private final DirectorySenderService directorySenderService;
    private final BatchTransferService batchTransferService;
    private final DirectoryTransferService directoryTransferService;
    private final FileTransferService fileTransferService;
    private final TransferSender asyncSender;
    private final TransferHttpClient transferHttpClient;
    private final DeviceResumePolicyStore resumePolicyStore;
    private final TransferSideResolver sideResolver;
    private final TransferSpeedLimiter transferSpeedLimiter;
    private final ChunkReceiverService chunkReceiverService;
    private final ReceiveStallTracker receiveStallTracker;
    private final StorageService storageService;
    private final DiskReserveProvider diskReserveProvider;
    private final ReceiveAcceptanceService receiveAcceptanceService;

    public void pauseSingle(UUID id) {
        FileTransfer ft = fileTransferService.findByTransferId(id)
                .orElseThrow(() -> new FileTransferException("Transfer not found: " + id, null));
        pauseFileTransfer(ft, false);
    }

    /**
     * Pauses a receive that got no data, so it can be resumed on its own.
     */
    public void pauseStalled(UUID id) {
        FileTransfer ft = fileTransferService.findByTransferId(id)
                .orElseThrow(() -> new FileTransferException("Transfer not found: " + id, null));
        pauseFileTransfer(ft, true);
    }

    /**
     * Asks the sender to continue a stalled receive. The stall mark stays until data arrives.
     */
    public void retryStalled(UUID id) {
        fileTransferService.findByTransferId(id)
                .filter(ft -> sideResolver.resolve(
                        ft.getSourceDeviceId(), ft.getTargetDeviceId(), ft.getTargetIp())
                        == PauseOwner.TARGET)
                .ifPresent(this::resumeReceive);
    }

    public void resumeSingle(UUID id) {
        FileTransfer ft = fileTransferService.findByTransferId(id)
                .orElseThrow(() -> new FileTransferException("Transfer not found: " + id, null));
        resumeFileTransfer(ft);
    }

    /**
     * Sets or clears the per-file speed override. Null clears.
     */
    @Transactional
    public void setSingleSpeedLimit(UUID id, Double limitMbps) {
        if (limitMbps != null && limitMbps <= 0) {
            throw new TransferProtocolException(
                    "INVALID_SPEED_LIMIT",
                    "Speed limit must be null or a positive Mb/s value",
                    HttpStatus.BAD_REQUEST);
        }
        FileTransfer ft = fileTransferService.findByTransferId(id)
                .orElseThrow(() -> new FileTransferException("Transfer not found: " + id, null));
        fileTransferService.updateSpeedLimit(ft.getTransferId(), limitMbps);
        transferSpeedLimiter.clearTransfer(id);
    }

    /**
     * Cancels one transfer. A receive row also loses its partial file.
     */
    public void cancelSingle(UUID id) {
        fileTransferService.findByTransferId(id).ifPresent(ft -> {
            if (cancelLocally(ft)) {
                notifyPeerCancel(ft);
            }
        });
    }

    /**
     * Cancels every unfinished child, then tells the peer about those.
     */
    public void cancelBatch(UUID id) {
        BatchTransfer bt = batchTransferService.findById(id)
                .orElseThrow(() -> new FileTransferException("Batch not found: " + id, null));

        List<FileTransfer> cancelled = cancelAllLocally(fileTransferService.findByBatchTransferId(id));

        List<FileTransfer> children = fileTransferService.findByBatchTransferId(id);
        bt.setStatus(GroupStatusRollup.fromChildren(
                children.stream().map(FileTransfer::getStatus).toList()));
        batchTransferService.save(bt);
        cancelled.forEach(this::notifyPeerCancel);
    }

    /**
     * Cancels every unfinished child, then tells the peer about those.
     */
    public void cancelDirectory(UUID id) {
        DirectoryTransfer dt = directoryTransferService.findById(id)
                .orElseThrow(() -> new FileTransferException("Directory transfer not found: " + id, null));

        List<FileTransfer> cancelled = cancelAllLocally(fileTransferService.findByDirectoryTransferId(id));

        List<FileTransfer> children = fileTransferService.findByDirectoryTransferId(id);
        dt.setStatus(GroupStatusRollup.fromChildren(
                children.stream().map(FileTransfer::getStatus).toList()));
        directoryTransferService.save(dt);
        cancelled.forEach(this::notifyPeerCancel);
    }

    public void deleteSingle(UUID id) {
        transferSenderService.delete(id);
    }

    /**
     * Stops queue loop, stops active child at next chunk boundary.
     */
    @Transactional
    public void pauseBatch(UUID id) {
        BatchTransfer bt = batchTransferService.findById(id)
                .orElseThrow(() -> new FileTransferException("Batch not found: " + id, null));

        if (bt.getStatus() == GroupTransferStatus.PAUSED) {
            throw alreadyPaused();
        }
        if (bt.getStatus() != GroupTransferStatus.ACTIVE) {
            throw new FileTransferException("Batch is not active: " + bt.getStatus(), null);
        }

        PauseOwner side = sideResolver.resolve(
                bt.getSourceDeviceId(), bt.getTargetDeviceId(), bt.getTargetIp());
        if (side == null) {
            throw new IllegalArgumentException("pausedBy required");
        }
        bt.setPausedBy(side);

        fileTransferService.findByBatchTransferId(id).stream()
                .filter(ft -> isPausable(ft, side))
                .filter(ft -> pauseRow(ft.getTransferId(), side, false))
                .forEach(ft -> {
                    chunkReceiverService.onReceivePaused(ft.getTransferId());
                    notifyPeerPause(ft, side, ft.getFailureReason());
                });

        List<FileTransfer> children = fileTransferService.findByBatchTransferId(id);
        bt.setStatus(GroupStatusRollup.fromChildren(
                children.stream().map(FileTransfer::getStatus).toList()));
        batchTransferService.save(bt);
    }

    public void resumeBatch(UUID id) {
        BatchTransfer bt = batchTransferService.findById(id)
                .orElseThrow(() -> new FileTransferException("Batch not found: " + id, null));
        if (bt.getStatus() != GroupTransferStatus.PAUSED) {
            throw new FileTransferException("Batch is not paused: " + bt.getStatus(), null);
        }
        PauseOwner side = sideResolver.resolve(
                bt.getSourceDeviceId(), bt.getTargetDeviceId(), bt.getTargetIp());
        if (!ResumePolicy.canResume(resumePolicyStore.getMode(), side, bt.getPausedBy())) {
            throw resumeForbidden();
        }
        List<FileTransfer> paused =
                fileTransferService.findByBatchTransferIdAndStatus(id, TransferStatus.PAUSED);
        if (side == PauseOwner.TARGET) {
            receiveAcceptanceService.createFiles(paused);
            paused.forEach(this::resumeReceive);
            paused.forEach(ft -> fileTransferService.clearStalled(ft.getTransferId()));
            bt.setPausedBy(null);
            bt.setStatus(GroupTransferStatus.ACTIVE);
            batchTransferService.save(bt);
            paused.forEach(chunkReceiverService::completeReceiveIfEmpty);
            return;
        }
        bt.setPausedBy(null);
        batchTransferService.save(bt);
        paused.forEach(ft -> {
            fileTransferService.resumeIfPaused(ft.getTransferId());
            notifyPeerResume(ft);
        });
        batchSenderService.resume(id);
    }

    @Transactional
    public void deleteBatch(UUID id) {
        BatchTransfer bt = batchTransferService.findById(id)
                .orElseThrow(() -> new FileTransferException("Batch not found: " + id, null));

        GroupTransferStatus s = bt.getStatus();
        if (s == GroupTransferStatus.ACTIVE || s == GroupTransferStatus.PAUSED) {
            throw new FileTransferException("Cannot delete an in-progress batch", null);
        }

        batchTransferService.delete(bt);
    }

    /**
     * Stops queue loop, stops active child at next chunk boundary.
     */
    @Transactional
    public void pauseDirectory(UUID id) {
        DirectoryTransfer dt = directoryTransferService.findById(id)
                .orElseThrow(() -> new FileTransferException("Directory transfer not found: " + id, null));

        if (dt.getStatus() == GroupTransferStatus.PAUSED) {
            throw alreadyPaused();
        }
        if (dt.getStatus() != GroupTransferStatus.ACTIVE) {
            throw new FileTransferException("Directory transfer is not active: " + dt.getStatus(), null);
        }

        PauseOwner side = sideResolver.resolve(
                dt.getSourceDeviceId(), dt.getTargetDeviceId(), dt.getTargetIp());
        if (side == null) {
            throw new IllegalArgumentException("pausedBy required");
        }
        dt.setPausedBy(side);

        fileTransferService.findByDirectoryTransferId(id).stream()
                .filter(ft -> isPausable(ft, side))
                .filter(ft -> pauseRow(ft.getTransferId(), side, false))
                .forEach(ft -> {
                    chunkReceiverService.onReceivePaused(ft.getTransferId());
                    notifyPeerPause(ft, side, ft.getFailureReason());
                });

        List<FileTransfer> children = fileTransferService.findByDirectoryTransferId(id);
        dt.setStatus(GroupStatusRollup.fromChildren(
                children.stream().map(FileTransfer::getStatus).toList()));
        directoryTransferService.save(dt);
    }

    public void resumeDirectory(UUID id) {
        DirectoryTransfer dt = directoryTransferService.findById(id)
                .orElseThrow(() -> new FileTransferException("Directory transfer not found: " + id, null));
        if (dt.getStatus() != GroupTransferStatus.PAUSED) {
            throw new FileTransferException(
                    "Directory transfer is not paused: " + dt.getStatus(), null);
        }
        PauseOwner side = sideResolver.resolve(
                dt.getSourceDeviceId(), dt.getTargetDeviceId(), dt.getTargetIp());
        if (!ResumePolicy.canResume(resumePolicyStore.getMode(), side, dt.getPausedBy())) {
            throw resumeForbidden();
        }
        List<FileTransfer> paused =
                fileTransferService.findByDirectoryTransferIdAndStatus(id, TransferStatus.PAUSED);
        if (side == PauseOwner.TARGET) {
            receiveAcceptanceService.createFiles(paused);
            paused.forEach(this::resumeReceive);
            paused.forEach(ft -> fileTransferService.clearStalled(ft.getTransferId()));
            dt.setPausedBy(null);
            dt.setStatus(GroupTransferStatus.ACTIVE);
            directoryTransferService.save(dt);
            paused.forEach(chunkReceiverService::completeReceiveIfEmpty);
            return;
        }
        dt.setPausedBy(null);
        directoryTransferService.save(dt);
        paused.forEach(ft -> {
            fileTransferService.resumeIfPaused(ft.getTransferId());
            notifyPeerResume(ft);
        });
        directorySenderService.resume(id);
    }

    @Transactional
    public void deleteDirectory(UUID id) {
        DirectoryTransfer dt = directoryTransferService.findById(id)
                .orElseThrow(() -> new FileTransferException("Directory transfer not found: " + id, null));

        GroupTransferStatus s = dt.getStatus();
        if (s == GroupTransferStatus.ACTIVE || s == GroupTransferStatus.PAUSED) {
            throw new FileTransferException("Cannot delete an in-progress directory transfer", null);
        }

        directoryTransferService.delete(dt);
    }

    /**
     * Applies pause from peer notify without echoing another notify.
     */
    public void applyPauseNotify(UUID transferId, PauseOwner pausedBy, UUID callerDeviceId) {
        applyPauseNotify(transferId, pausedBy, null, callerDeviceId);
    }

    /**
     * Applies pause from peer notify without echoing another notify.
     */
    public void applyPauseNotify(
            UUID transferId, PauseOwner pausedBy, String reason, UUID callerDeviceId) {
        if (pausedBy == null) {
            throw new InvalidRequestException("pausedBy required");
        }
        fileTransferService.findByTransferId(transferId).ifPresent(ft -> {
            TransferPartyGuard.requireParty(
                    callerDeviceId, ft.getSourceDeviceId(), ft.getTargetDeviceId());
            if (ConfirmationRule.isAwaiting(ft.getStatus(), ft.getFailureReason())) {
                return;
            }
            boolean stalled = TransferConstants.STALL_REASON.equals(reason);
            int paused = fileTransferService.pauseIfUnfinished(
                    transferId,
                    PausedByResolver.resolvePausedBy(ft.getPausedBy(), pausedBy),
                    stalled || reason == null || reason.isBlank() ? null : reason);
            if (paused == 1) {
                if (stalled) {
                    fileTransferService.markStalled(transferId);
                } else {
                    fileTransferService.clearStalled(transferId);
                }
                chunkReceiverService.onReceivePaused(transferId);
            }
        });
    }

    /**
     * Applies resume from peer notify and restarts send when this node is source.
     */
    public void applyResumeNotify(UUID transferId, UUID callerDeviceId) {
        fileTransferService.findByTransferId(transferId).ifPresent(ft -> {
            TransferPartyGuard.requireParty(
                    callerDeviceId, ft.getSourceDeviceId(), ft.getTargetDeviceId());
            PauseOwner side = sideResolver.resolve(
                    ft.getSourceDeviceId(), ft.getTargetDeviceId(), ft.getTargetIp());
            if (side == PauseOwner.TARGET) {
                resumeReceiveFromPeer(ft);
            } else {
                resumeSendFromPeer(ft, side);
            }
        });
    }

    /**
     * A group file goes through its group queue, so files never send in parallel.
     */
    private void restartSend(FileTransfer ft) {
        if (ft.getBatchTransferId() != null) {
            batchSenderService.continueQueue(ft.getBatchTransferId());
        } else if (ft.getDirectoryTransferId() != null) {
            directorySenderService.continueQueue(ft.getDirectoryTransferId());
        } else {
            asyncSender.sendAsync(ft.getTransferId(), ft.getTargetIp(), ft.getTargetPort());
        }
    }

    /**
     * Resumes a paused receive row after the sender asks.
     */
    private void resumeReceiveFromPeer(FileTransfer ft) {
        if (ConfirmationRule.isAwaiting(ft.getStatus(), ft.getFailureReason())) {
            throw resumeForbidden();
        }
        UUID transferId = ft.getTransferId();
        boolean queued = isQueuedReceive(ft);
        int resumed = queued
                ? fileTransferService.requeueIfPaused(transferId)
                : fileTransferService.resumeIfPaused(transferId);
        if (resumed == 0) {
            unfinishedStatus(transferId);
        } else if (!queued) {
            receiveStallTracker.touch(transferId);
        }
    }

    /**
     * Restarts a paused send. A queued group file only needs its queue started.
     */
    private void resumeSendFromPeer(FileTransfer ft, PauseOwner side) {
        boolean resumed = fileTransferService.resumeIfPaused(ft.getTransferId()) == 1;
        boolean queued = !resumed
                && unfinishedStatus(ft.getTransferId()) == TransferStatus.PENDING
                && isInGroup(ft);
        if ((resumed || queued)
                && side == PauseOwner.SOURCE
                && ft.getTargetIp() != null
                && ft.getTargetPort() != null) {
            restartSend(ft);
        }
    }

    /**
     * Current status of a row. A finished row answers 409 TRANSFER_NOT_ACTIVE.
     */
    private TransferStatus unfinishedStatus(UUID transferId) {
        TransferStatus status = fileTransferService.findStatusByTransferId(transferId).orElse(null);
        if (status == TransferStatus.COMPLETED || SendStopRule.shouldStop(status)) {
            throw new TransferProtocolException(
                    TransferErrorCodes.TRANSFER_NOT_ACTIVE,
                    "Transfer is not active",
                    HttpStatus.CONFLICT);
        }
        return status;
    }

    /**
     * Asks the sender first, so the local row stays paused when the peer fails.
     * Returns false when the row is no longer paused.
     */
    private boolean resumeReceive(FileTransfer ft) {
        if (DiskReserveRule.CODE.equals(ft.getFailureReason())) {
            long remaining = Math.max(0L, ft.getFileSize() - ft.getConfirmedOffset());
            if (!DiskReserveRule.allowed(
                    storageService.usableBytes(),
                    remaining,
                    diskReserveProvider.getBytes())) {
                throw new InsufficientDiskException();
            }
        }
        if (ft.getFileSize() > 0L) {
            requestPeerResume(ft);
        }
        return resumeReceiveRow(ft);
    }

    private List<FileTransfer> cancelAllLocally(List<FileTransfer> transfers) {
        List<FileTransfer> cancelled = new ArrayList<>();
        for (FileTransfer ft : transfers) {
            if (cancelLocally(ft)) {
                cancelled.add(ft);
            }
        }
        return cancelled;
    }

    /**
     * Cancels this app's row. True when the row changed.
     */
    private boolean cancelLocally(FileTransfer ft) {
        PauseOwner side = sideResolver.resolve(
                ft.getSourceDeviceId(), ft.getTargetDeviceId(), ft.getTargetIp());
        if (side == PauseOwner.TARGET) {
            return chunkReceiverService.cancelRunningReceive(ft);
        }
        return transferSenderService.cancel(ft.getTransferId());
    }

    /**
     * Receiver group pause also holds queued files, or the sender would start them.
     */
    private static boolean isPausable(FileTransfer ft, PauseOwner side) {
        return ft.getStatus() == TransferStatus.ACTIVE
                || (side == PauseOwner.TARGET && ft.getStatus() == TransferStatus.PENDING);
    }

    private static boolean isInGroup(FileTransfer ft) {
        return ft.getBatchTransferId() != null || ft.getDirectoryTransferId() != null;
    }

    private static boolean isQueuedReceive(FileTransfer ft) {
        return isInGroup(ft) && ft.getConfirmedOffset() == 0L;
    }

    /**
     * A group file with no bytes goes back to PENDING so the stall check ignores it.
     * Returns false when the row is no longer paused.
     */
    private boolean resumeReceiveRow(FileTransfer ft) {
        boolean queued = isQueuedReceive(ft);
        TransferStatus next = queued ? TransferStatus.PENDING : TransferStatus.ACTIVE;
        if (fileTransferService.reopenIfPaused(ft.getTransferId(), next) != 1) {
            return false;
        }
        if (!queued) {
            receiveStallTracker.touch(ft.getTransferId());
        }
        return true;
    }

    /**
     * Pauses an unfinished row and sets or clears its stall mark. False when the row is finished.
     */
    private boolean pauseRow(UUID transferId, PauseOwner side, boolean stalled) {
        if (fileTransferService.pauseIfUnfinished(transferId, side, null) != 1) {
            return false;
        }
        if (stalled) {
            fileTransferService.markStalled(transferId);
        } else {
            fileTransferService.clearStalled(transferId);
        }
        return true;
    }

    private void pauseFileTransfer(FileTransfer ft, boolean stalled) {
        if (ft.getStatus() == TransferStatus.PAUSED) {
            throw alreadyPaused();
        }
        if (ft.getStatus() != TransferStatus.ACTIVE) {
            throw new FileTransferException(
                    "Transfer is not active: " + ft.getStatus(), null);
        }
        PauseOwner side = sideResolver.resolve(
                ft.getSourceDeviceId(), ft.getTargetDeviceId(), ft.getTargetIp());
        if (side == null) {
            throw new IllegalArgumentException("pausedBy required");
        }
        if (!pauseRow(ft.getTransferId(), side, stalled)) {
            unfinishedStatus(ft.getTransferId());
            return;
        }
        chunkReceiverService.onReceivePaused(ft.getTransferId());
        notifyPeerPause(ft, side, stalled ? TransferConstants.STALL_REASON : ft.getFailureReason());
    }

    private void resumeFileTransfer(FileTransfer ft) {
        if (ft.getStatus() != TransferStatus.PAUSED) {
            throw new FileTransferException(
                    "Transfer is not paused, current status: " + ft.getStatus(), null);
        }
        PauseOwner side = sideResolver.resolve(
                ft.getSourceDeviceId(), ft.getTargetDeviceId(), ft.getTargetIp());
        if (!ResumePolicy.canResume(resumePolicyStore.getMode(), side, ft.getPausedBy())) {
            throw resumeForbidden();
        }
        if (side == PauseOwner.TARGET) {
            receiveAcceptanceService.createFiles(List.of(ft));
            if (!resumeReceive(ft)) {
                unfinishedStatus(ft.getTransferId());
                return;
            }
            fileTransferService.clearStalled(ft.getTransferId());
            chunkReceiverService.completeReceiveIfEmpty(ft);
            return;
        }
        transferSenderService.resume(ft.getTransferId());
        notifyPeerResume(ft);
        if (ft.getTargetIp() != null && ft.getTargetPort() != null) {
            asyncSender.sendAsync(ft.getTransferId(), ft.getTargetIp(), ft.getTargetPort());
        }
    }

    /**
     * Asks the sender to continue. Leaves local row unchanged when the peer fails.
     */
    private void requestPeerResume(FileTransfer ft) {
        PeerAddress peer = PeerAddress.from(ft);
        if (peer == null) {
            throw new TransferProtocolException(
                    "PEER_UNREACHABLE",
                    "No peer address stored for resume",
                    HttpStatus.SERVICE_UNAVAILABLE);
        }
        transferHttpClient.requestResumeFromPeer(peer.ip(), peer.port(), ft.getTransferId());
    }

    private TransferProtocolException alreadyPaused() {
        return new TransferProtocolException(
                "TRANSFER_ALREADY_PAUSED",
                "Transfer is already paused",
                HttpStatus.CONFLICT);
    }

    private TransferProtocolException resumeForbidden() {
        return new TransferProtocolException(
                "RESUME_FORBIDDEN",
                "Resume is not allowed for this side",
                HttpStatus.FORBIDDEN);
    }

    /**
     * Notifies peer node to pause their side. Http client already swallows failures.
     */
    private void notifyPeerPause(FileTransfer ft, PauseOwner pausedBy, String reason) {
        PeerAddress peer = PeerAddress.from(ft);
        if (peer == null) {
            log.warn("No peer address stored for transfer {}, skipping pause notify",
                    ft.getTransferId());
            return;
        }
        transferHttpClient.notifyPauseToPeer(
                peer.ip(), peer.port(), ft.getTransferId(), pausedBy, reason);
    }

    /**
     * Notifies peer node to resume their side. Http client already swallows failures.
     */
    private void notifyPeerResume(FileTransfer ft) {
        PeerAddress peer = PeerAddress.from(ft);
        if (peer == null) {
            log.warn("No peer address stored for transfer {}, skipping resume notify",
                    ft.getTransferId());
            return;
        }
        transferHttpClient.notifyResumeToPeer(peer.ip(), peer.port(), ft.getTransferId());
    }

    /**
     * Notifies peer node to cancel their side. Fire-and-forget, local cancel already done.
     */
    private void notifyPeerCancel(FileTransfer ft) {
        PeerAddress peer = PeerAddress.from(ft);
        if (peer == null) {
            log.warn("No peer address stored for transfer {}, skipping cancel notify",
                    ft.getTransferId());
            return;
        }
        transferHttpClient.notifyCancelToPeer(peer.ip(), peer.port(), ft.getTransferId());
    }
}
