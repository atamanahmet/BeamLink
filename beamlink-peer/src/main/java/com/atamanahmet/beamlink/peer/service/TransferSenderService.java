package com.atamanahmet.beamlink.peer.service;

import com.atamanahmet.beamlink.peer.domain.FileTransfer;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.common.dto.InitiateTransferRequest;
import com.atamanahmet.beamlink.common.dto.InitiateTransferResponse;
import com.atamanahmet.beamlink.common.exception.FileTransferException;
import com.atamanahmet.beamlink.common.exception.TransferErrorCodes;
import com.atamanahmet.beamlink.common.exception.TransferProtocolException;
import com.atamanahmet.beamlink.peer.http.TransferHttpClient;
import com.atamanahmet.beamlink.common.util.PathNormalizer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.UUID;

import com.atamanahmet.beamlink.common.service.SessionLostRule;
import com.atamanahmet.beamlink.common.service.SendStopRule;
import com.atamanahmet.beamlink.common.service.RegisterRejectRule;
@Slf4j
@Service
@RequiredArgsConstructor
public class TransferSenderService {

    private final FileTransferService fileTransferService;
    private final TransferHttpClient transferHttpClient;
    private final DeviceService deviceService;

    /**
     * Registers on target first, rollback if it fails
     */
    public InitiateTransferResponse initiate(InitiateTransferRequest request) {
        String cleanedPath = PathNormalizer.normalize(request.getFilePath());
        Path filePath = Paths.get(cleanedPath);

        if (!Files.exists(filePath) || !Files.isRegularFile(filePath)) {
            throw new FileTransferException("File not found: " + cleanedPath, null);
        }

        long fileSize;
        try {
            fileSize = Files.size(filePath);
        } catch (IOException e) {
            throw new FileTransferException("Cannot read file size: " + cleanedPath, e);
        }

        UUID transferId = UUID.randomUUID();
        String fileName = TransferPath.join(filePath.getFileName());

        FileTransfer transfer = FileTransfer.initiate(
                transferId,
                deviceService.getDeviceId(),
                request.getTargetDeviceId(),
                fileName,
                cleanedPath,
                fileSize
        );
        transfer.setTargetIp(request.getTargetIp());
        transfer.setTargetPort(request.getTargetPort());
        transfer.setStatus(TransferStatus.PENDING);
        fileTransferService.save(transfer);

        try {
            transferHttpClient.registerTransfer(
                    request, transferId, deviceService.getDeviceId(), fileName, fileSize);
        } catch (TransferProtocolException e) {
            if (RegisterRejectRule.keepFailed(e.getCode())) {
                fileTransferService.failIfRunning(transferId, e.getMessage(), 0L);
            } else {
                fileTransferService.delete(transfer);
            }
            throw e;
        } catch (FileTransferException e) {
            fileTransferService.delete(transfer);
            throw e;
        }

        if (fileTransferService.activateIfPending(transferId) != 1) {
            notifyCancelIfCancelled(transferId, request.getTargetIp(), request.getTargetPort());
        }
        log.info("Transfer initiated: {} → {} ({})", fileName, request.getTargetDeviceId(), transferId);

        return new InitiateTransferResponse(transferId);
    }

    public void resume(UUID transferId) {
        FileTransfer transfer = fileTransferService.findByTransferId(transferId)
                .orElseThrow(() -> new FileTransferException("Transfer not found: " + transferId, null));

        if (transfer.getStatus() != TransferStatus.PAUSED) {
            throw new FileTransferException("Transfer is not paused, current status: " + transfer.getStatus(), null);
        }

        if (transfer.getTargetIp() == null || transfer.getTargetIp().isBlank()) {
            throw new FileTransferException("Transfer has no target IP stored, cannot resume", null);
        }

        String cleanedPath = PathNormalizer.normalize(transfer.getFilePath());
        if (!Files.exists(Paths.get(cleanedPath))) {
            throw new FileTransferException("Source file no longer exists: " + cleanedPath, null);
        }

        long targetOffset;
        try {
            targetOffset = transferHttpClient.resolveStartOffset(
                    transfer.getTargetIp(), transfer.getTargetPort(), transferId,
                    transfer.getConfirmedOffset());
        } catch (TransferProtocolException e) {
            if (SessionLostRule.isLost(e.getCode())) {
                markFailed(transferId, SessionLostRule.MESSAGE);
            }
            throw e;
        }

        if (fileTransferService.resumeIfPaused(transferId) != 1) {
            requireNotFinished(transferId);
        }

        if (targetOffset != transfer.getConfirmedOffset()) {
            log.info("Correcting offset for {} from {} to {} (target state)",
                    transferId, transfer.getConfirmedOffset(), targetOffset);
            fileTransferService.updateProgress(
                    transferId, targetOffset,
                    transfer.getLastChunkAt(), transfer.getActiveTransferMs());
        }
    }

    /**
     * The target registered the transfer after the user cancelled it here.
     */
    private void notifyCancelIfCancelled(UUID transferId, String targetIp, int targetPort) {
        if (getStatus(transferId) == TransferStatus.CANCELLED) {
            transferHttpClient.notifyCancelToPeer(targetIp, targetPort, transferId);
        }
    }

    /**
     * A finished row answers 409 TRANSFER_NOT_ACTIVE.
     */
    private void requireNotFinished(UUID transferId) {
        TransferStatus status = getStatus(transferId);
        if (status == TransferStatus.COMPLETED || SendStopRule.shouldStop(status)) {
            throw new TransferProtocolException(
                    TransferErrorCodes.TRANSFER_NOT_ACTIVE,
                    "Transfer is not active",
                    HttpStatus.CONFLICT);
        }
    }

    public FileTransfer getTransfer(UUID transferId) {
        return fileTransferService.findByTransferId(transferId)
                .orElseThrow(() -> new FileTransferException("Transfer not found: " + transferId, null));
    }

    public TransferStatus getStatus(UUID transferId) {
        return fileTransferService.findStatusByTransferId(transferId)
                .orElseThrow(() -> new FileTransferException("Transfer not found: " + transferId, null));
    }

    public List<FileTransfer> getAll() {
        return fileTransferService.findAllByOrderByCreatedAtDesc();
    }

    @Transactional
    public boolean cancel(UUID transferId) {
        return fileTransferService.findByTransferId(transferId)
                .map(this::cancelUnfinished)
                .orElse(false);
    }

    /**
     * Peer cancel-notify: cancel after a party check.
     */
    @Transactional
    public void applyCancelNotify(UUID transferId, UUID callerDeviceId) {
        fileTransferService.findByTransferId(transferId).ifPresent(transfer -> {
            TransferPartyGuard.requireParty(
                    callerDeviceId, transfer.getSourceDeviceId(), transfer.getTargetDeviceId());
            cancelUnfinished(transfer);
        });
    }

    /**
     * Cancels the row only if it is still unfinished.
     */
    private boolean cancelUnfinished(FileTransfer transfer) {
        if (fileTransferService.cancelIfRunning(
                transfer.getTransferId(), transfer.getConfirmedOffset()) != 1) {
            return false;
        }
        log.info("Transfer cancelled: {}", transfer.getTransferId());
        return true;
    }

    /** Only terminal state transfers can be deleted. */
    @Transactional
    public void delete(UUID transferId) {
        fileTransferService.findByTransferId(transferId).ifPresent(transfer -> {
            TransferStatus s = transfer.getStatus();
            if (s == TransferStatus.COMPLETED
                    || s == TransferStatus.FAILED
                    || s == TransferStatus.CANCELLED
                    || s == TransferStatus.EXPIRED) {
                fileTransferService.delete(transfer);
                log.info("Transfer deleted by user: {}", transferId);
            }
        });
    }

    @Transactional
    public void markFailed(UUID transferId, String reason) {
        fileTransferService.findByTransferId(transferId).ifPresent(transfer -> {
            if (fileTransferService.failIfRunning(
                    transferId, reason, transfer.getConfirmedOffset()) == 1
                    && transfer.getTargetIp() != null && transfer.getTargetPort() != null) {
                transferHttpClient.notifyFailToPeer(
                        transfer.getTargetIp(), transfer.getTargetPort(), transferId, reason);
            }
        });
    }

    /**
     * Peer fail-notify: mark local sender row FAILED without notifying back.
     */
    @Transactional
    public void applyFailNotify(UUID transferId, String reason, UUID callerDeviceId) {
        fileTransferService.findByTransferId(transferId).ifPresent(transfer -> {
            TransferPartyGuard.requireParty(
                    callerDeviceId, transfer.getSourceDeviceId(), transfer.getTargetDeviceId());
            if (fileTransferService.failIfRunning(
                    transferId, reason, transfer.getConfirmedOffset()) == 1) {
                log.info("Transfer failed via peer notify: {} ({})", transferId, reason);
            }
        });
    }
}
