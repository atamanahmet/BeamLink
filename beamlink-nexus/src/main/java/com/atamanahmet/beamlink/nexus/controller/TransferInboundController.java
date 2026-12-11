package com.atamanahmet.beamlink.nexus.controller;

import com.atamanahmet.beamlink.common.constants.TransferConstants;
import com.atamanahmet.beamlink.nexus.domain.FileTransfer;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.nexus.dto.*;
import com.atamanahmet.beamlink.common.exception.FileTransferException;
import com.atamanahmet.beamlink.nexus.service.ChunkReceiverService;
import com.atamanahmet.beamlink.common.service.FileSizeRule;
import com.atamanahmet.beamlink.nexus.service.TransferExpiryService;
import com.atamanahmet.beamlink.nexus.service.TransferManagementService;
import com.atamanahmet.beamlink.nexus.service.TransferSenderService;
import com.atamanahmet.beamlink.nexus.service.IncomingRequestService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

import com.atamanahmet.beamlink.common.dto.ChunkAckResponse;
import com.atamanahmet.beamlink.common.dto.PrepareReceiveRequest;
import com.atamanahmet.beamlink.common.dto.ReceiveBatchRequest;
import com.atamanahmet.beamlink.common.dto.PauseNotifyRequest;
@RestController
@RequestMapping("/api/transfers")
@RequiredArgsConstructor
public class TransferInboundController {

    private static final Logger log = LoggerFactory.getLogger(TransferInboundController.class);

    private final ChunkReceiverService receiverService;
    private final TransferSenderService senderService;
    private final TransferManagementService managementService;
    private final TransferExpiryService expiryService;
    private final IncomingRequestService incomingRequestService;

    /**
     * Source registers the transfer before sending any chunks, target prepares partial file on disk
     */
    @PostMapping("/receive")
    public ResponseEntity<Void> prepareReceive(
            @RequestBody PrepareReceiveRequest request,
            Authentication authentication) {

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

        receiverService.prepareReceive(transfer, principal(authentication));
        incomingRequestService.announceChange();
        return ResponseEntity.status(HttpStatus.OK).build();
    }

    /**
     * Target receives directory registration, creates records and allocates all partial files
     */
    @PostMapping("/receive-directory")
    public ResponseEntity<Void> prepareReceiveDirectory(
            @RequestBody ReceiveDirectoryRequest request,
            Authentication authentication) {

        receiverService.prepareReceiveDirectory(request, principal(authentication));
        incomingRequestService.announceChange();
        return ResponseEntity.status(HttpStatus.OK).build();
    }

    /**
     * Target receives batch registration, creates records and allocates all partial files
     */
    @PostMapping("/receive-batch")
    public ResponseEntity<Void> prepareReceiveBatch(
            @RequestBody ReceiveBatchRequest request,
            Authentication authentication) {

        receiverService.prepareReceiveBatch(request, principal(authentication));
        incomingRequestService.announceChange();
        return ResponseEntity.status(HttpStatus.OK).build();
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
            Authentication authentication) throws IOException {

        long[] range = parseContentRange(contentRange);
        ChunkAckResponse ack = receiverService.receiveChunk(
                transferId,
                range[0],
                range[1],
                request.getInputStream(),
                chunkSha256,
                principal(authentication));

        return ResponseEntity.status(HttpStatus.OK).body(ack);
    }

    /**
     * Source queries confirmed offset before resuming a paused transfer
     */
    @GetMapping("/{transferId}/offset")
    public ResponseEntity<Map<String, Long>> getOffset(
            @PathVariable UUID transferId,
            Authentication authentication) {
        long confirmedOffset = receiverService.getConfirmedOffset(
                transferId, principal(authentication));
        return ResponseEntity.ok(Map.of("confirmedOffset", confirmedOffset));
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
            Authentication authentication) {
        Object principal = principal(authentication);
        receiverService.cancelReceive(transferId, principal);
        senderService.cancel(transferId, principal);
        incomingRequestService.announceChange();
        return ResponseEntity.ok().build();
    }

    /**
     * Peer notifies us that the transfer expired on its side
     */
    @PostMapping("/{transferId}/expire-notify")
    public ResponseEntity<Void> expireNotify(
            @PathVariable UUID transferId,
            Authentication authentication) {
        expiryService.applyExpireNotify(transferId, principal(authentication));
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
            Authentication authentication) {
        Object principal = principal(authentication);
        String reason = body != null ? body.get("reason") : null;
        receiverService.failReceive(transferId, reason, principal);
        senderService.applyFailNotify(transferId, reason, principal);
        return ResponseEntity.ok().build();
    }

    /**
     * Peer notifies us to pause our side of the transfer
     */
    @PostMapping("/{transferId}/pause-notify")
    public ResponseEntity<Void> pauseNotify(
            @PathVariable UUID transferId,
            @RequestBody PauseNotifyRequest request,
            Authentication authentication) {
        managementService.applyPauseNotify(
                transferId, request.getPausedBy(), request.getReason(), principal(authentication));
        return ResponseEntity.ok().build();
    }

    /**
     * Peer notifies us to resume our side of the transfer
     */
    @PostMapping("/{transferId}/resume-notify")
    public ResponseEntity<Void> resumeNotify(
            @PathVariable UUID transferId,
            Authentication authentication) {
        managementService.applyResumeNotify(transferId, principal(authentication));
        return ResponseEntity.ok().build();
    }

    private static Object principal(Authentication authentication) {
        return authentication != null ? authentication.getPrincipal() : null;
    }
}
