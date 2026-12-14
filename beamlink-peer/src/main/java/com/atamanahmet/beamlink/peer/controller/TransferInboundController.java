package com.atamanahmet.beamlink.peer.controller;

import com.atamanahmet.beamlink.common.constants.TransferConstants;
import com.atamanahmet.beamlink.peer.service.ListedSenderGuard;
import com.atamanahmet.beamlink.peer.domain.FileTransfer;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.peer.dto.*;
import com.atamanahmet.beamlink.common.exception.FileTransferException;
import com.atamanahmet.beamlink.peer.security.PeerPrincipal;
import com.atamanahmet.beamlink.peer.service.ChunkReceiverService;
import com.atamanahmet.beamlink.common.service.FileSizeRule;
import com.atamanahmet.beamlink.peer.service.TransferExpiryService;
import com.atamanahmet.beamlink.peer.service.TransferManagementService;
import com.atamanahmet.beamlink.peer.service.TransferSenderService;
import com.atamanahmet.beamlink.peer.service.IncomingRequestService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

import com.atamanahmet.beamlink.common.dto.ChunkAckResponse;
import com.atamanahmet.beamlink.common.dto.PrepareReceiveRequest;
import com.atamanahmet.beamlink.common.dto.ReceiveBatchRequest;
import com.atamanahmet.beamlink.common.dto.PauseNotifyRequest;
@Slf4j
@RestController
@RequestMapping("/api/transfers")
@RequiredArgsConstructor
public class TransferInboundController {

    private final ChunkReceiverService receiverService;
    private final TransferSenderService senderService;
    private final TransferManagementService managementService;
    private final TransferExpiryService expiryService;
    private final IncomingRequestService incomingRequestService;
    private final ListedSenderGuard listedSenderGuard;

    /**
     * Source registers the transfer before sending any chunks, target prepares partial file on disk
     */
    @PostMapping("/receive")
    public ResponseEntity<Void> prepareReceive(
            @RequestBody PrepareReceiveRequest request,
            @AuthenticationPrincipal PeerPrincipal principal) {

        listedSenderGuard.requireListed(callerDeviceId(principal));
        long fileSize = FileSizeRule.requireValid(request.getFileSize());
        FileTransfer transfer = FileTransfer.initiate(
                request.getTransferId(),
                request.getSourceDeviceId(),
                null,
                request.getFileName(),
                null,
                fileSize
        );
        transfer.setSourceIp(request.getSourceIp());
        transfer.setSourcePort(request.getSourcePort());
        transfer.setStatus(TransferStatus.ACTIVE);

        receiverService.prepareReceive(transfer, callerDeviceId(principal));
        incomingRequestService.announceChange();

        return ResponseEntity
                .status(HttpStatus.OK)
                .build();
    }

    /**
     * Target receives directory registration, creates records and allocates all partial files
     */
    @PostMapping("/receive-directory")
    public ResponseEntity<Void> prepareReceiveDirectory(
            @RequestBody ReceiveDirectoryRequest request,
            @AuthenticationPrincipal PeerPrincipal principal) {

        listedSenderGuard.requireListed(callerDeviceId(principal));
        receiverService.prepareReceiveDirectory(request, callerDeviceId(principal));
        incomingRequestService.announceChange();

        return ResponseEntity
                .status(HttpStatus.OK)
                .build();
    }

    /**
     * Target receives batch registration, creates records and allocates all partial files
     */
    @PostMapping("/receive-batch")
    public ResponseEntity<Void> prepareReceiveBatch(
            @RequestBody ReceiveBatchRequest request,
            @AuthenticationPrincipal PeerPrincipal principal) {

        listedSenderGuard.requireListed(callerDeviceId(principal));
        receiverService.prepareReceiveBatch(request, callerDeviceId(principal));
        incomingRequestService.announceChange();

        return ResponseEntity
                .status(HttpStatus.OK)
                .build();
    }

    /**
     * Receives a raw chunk, verifies X-Chunk-SHA256, then writes at offset.
     */
    @PatchMapping("/{transferId}/chunk")
    public ResponseEntity<ChunkAckResponse> receiveChunk(
            @PathVariable UUID transferId,
            @RequestHeader("Content-Range") String contentRange,
            @RequestHeader(value = TransferConstants.CHUNK_SHA256_HEADER, required = false)
            String chunkSha256,
            HttpServletRequest request,
            @AuthenticationPrincipal PeerPrincipal principal) throws IOException {

        long[] range = parseContentRange(contentRange);
        ChunkAckResponse ack = receiverService.receiveChunk(
                transferId,
                range[0],
                range[1],
                request.getInputStream(),
                chunkSha256,
                callerDeviceId(principal));

        return ResponseEntity
                .status(HttpStatus.OK)
                .body(ack);
    }

    /**
     * Source queries confirmed offset before resuming a paused transfer
     */
    @GetMapping("/{transferId}/offset")
    public ResponseEntity<Map<String, Long>> getOffset(
            @PathVariable UUID transferId,
            @AuthenticationPrincipal PeerPrincipal principal) {
        long confirmedOffset = receiverService.getConfirmedOffset(
                transferId, callerDeviceId(principal));

        return ResponseEntity
                .status(HttpStatus.OK)
                .body(Map.of("confirmedOffset", confirmedOffset));
    }

    /**
     * Parses offset and length from Content-Range bytes start-end/total.
     */
    private long[] parseContentRange(String contentRange) {
        try {
            String bytesPart = contentRange.replace("bytes ", "");
            int dash = bytesPart.indexOf('-');
            int slash = bytesPart.indexOf('/');
            long start = Long.parseLong(bytesPart.substring(0, dash).trim());
            long end = Long.parseLong(bytesPart.substring(dash + 1, slash).trim());
            long length = end - start + 1L;
            if (length < 0L) {
                throw new FileTransferException("Invalid Content-Range length: " + contentRange, null);
            }
            return new long[] { start, length };
        } catch (FileTransferException e) {
            throw e;
        } catch (Exception e) {
            throw new FileTransferException("Invalid Content-Range header: " + contentRange, e);
        }
    }

    /**
     * Peer notifies us to cancel our side of the transfer
     */
    @DeleteMapping("/{transferId}/cancel-notify")
    public ResponseEntity<Void> cancelNotify(
            @PathVariable UUID transferId,
            @AuthenticationPrincipal PeerPrincipal principal) {
        UUID caller = callerDeviceId(principal);
        receiverService.cancelReceive(transferId, caller);
        senderService.applyCancelNotify(transferId, caller);
        incomingRequestService.announceChange();
        return ResponseEntity.ok().build();
    }

    /**
     * Peer notifies us that the transfer expired on its side
     */
    @PostMapping("/{transferId}/expire-notify")
    public ResponseEntity<Void> expireNotify(
            @PathVariable UUID transferId,
            @AuthenticationPrincipal PeerPrincipal principal) {
        expiryService.applyExpireNotify(transferId, callerDeviceId(principal));
        incomingRequestService.announceChange();
        return ResponseEntity.ok().build();
    }

    /**
     * Peer notifies us to mark our side FAILED with the same reason
     */
    @PostMapping("/{transferId}/fail-notify")
    public ResponseEntity<Void> failNotify(
            @PathVariable UUID transferId,
            @RequestBody Map<String, String> body,
            @AuthenticationPrincipal PeerPrincipal principal) {
        String reason = body != null ? body.get("reason") : null;
        UUID caller = callerDeviceId(principal);
        receiverService.failReceive(transferId, reason, caller);
        senderService.applyFailNotify(transferId, reason, caller);
        return ResponseEntity.ok().build();
    }

    /**
     * Peer notifies us to pause our side of the transfer
     */
    @PostMapping("/{transferId}/pause-notify")
    public ResponseEntity<Void> pauseNotify(
            @PathVariable UUID transferId,
            @RequestBody PauseNotifyRequest request,
            @AuthenticationPrincipal PeerPrincipal principal) {
        managementService.applyPauseNotify(
                transferId, request.getPausedBy(), request.getReason(), callerDeviceId(principal));
        return ResponseEntity.ok().build();
    }

    /**
     * Peer notifies us to resume our side of the transfer
     */
    @PostMapping("/{transferId}/resume-notify")
    public ResponseEntity<Void> resumeNotify(
            @PathVariable UUID transferId,
            @AuthenticationPrincipal PeerPrincipal principal) {
        managementService.applyResumeNotify(transferId, callerDeviceId(principal));
        return ResponseEntity.ok().build();
    }

    private static UUID callerDeviceId(PeerPrincipal principal) {
        return principal == null ? null : principal.deviceId();
    }
}
