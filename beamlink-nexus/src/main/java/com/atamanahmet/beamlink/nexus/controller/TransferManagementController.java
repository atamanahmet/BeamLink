package com.atamanahmet.beamlink.nexus.controller;

import com.atamanahmet.beamlink.common.dto.InitiateSendRequest;
import com.atamanahmet.beamlink.common.dto.InitiateSendResponse;
import com.atamanahmet.beamlink.common.dto.SpeedLimitRequest;
import com.atamanahmet.beamlink.nexus.dto.TransferListPage;
import com.atamanahmet.beamlink.common.dto.TransferSummary;
import com.atamanahmet.beamlink.common.exception.FileTransferException;
import com.atamanahmet.beamlink.common.exception.TransferProtocolException;
import com.atamanahmet.beamlink.nexus.service.FileTransferErrorRule;
import com.atamanahmet.beamlink.nexus.service.TransferDispatchService;
import com.atamanahmet.beamlink.nexus.service.TransferListPaging;
import com.atamanahmet.beamlink.nexus.service.TransferManagementService;
import com.atamanahmet.beamlink.nexus.service.TransferQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/nexus/admin/transfers")
@RequiredArgsConstructor
public class TransferManagementController {

    private final TransferDispatchService dispatchService;
    private final TransferQueryService queryService;
    private final TransferManagementService managementService;

    @PostMapping("/send")
    public ResponseEntity<InitiateSendResponse> send(
            @RequestBody InitiateSendRequest request) {
        return ResponseEntity.ok(dispatchService.dispatch(request));
    }

    @GetMapping
    public ResponseEntity<TransferListPage> listAll(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        int p = TransferListPaging.clampPage(page);
        int s = TransferListPaging.clampSize(size);
        return ResponseEntity.ok(queryService.listPage(p, s));
    }

    @GetMapping("/single/{id}")
    public ResponseEntity<TransferSummary> getSingle(@PathVariable UUID id) {
        return ResponseEntity.ok(queryService.getSingle(id));
    }

    @GetMapping("/batch/{id}")
    public ResponseEntity<TransferSummary> getBatch(@PathVariable UUID id) {
        return ResponseEntity.ok(queryService.getBatch(id));
    }

    @GetMapping("/directory/{id}")
    public ResponseEntity<TransferSummary> getDirectory(@PathVariable UUID id) {
        return ResponseEntity.ok(queryService.getDirectory(id));
    }

    @GetMapping("/batch/{id}/files")
    public ResponseEntity<List<TransferSummary>> getBatchFiles(@PathVariable UUID id) {
        return ResponseEntity.ok(queryService.getBatchFiles(id));
    }

    @GetMapping("/directory/{id}/files")
    public ResponseEntity<List<TransferSummary>> getDirectoryFiles(@PathVariable UUID id) {
        return ResponseEntity.ok(queryService.getDirectoryFiles(id));
    }

    /**
     * SINGLE management
     */
    @PostMapping("/single/{id}/pause")
    public ResponseEntity<Void> pauseSingle(@PathVariable UUID id) {
        managementService.pauseSingle(id);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/single/{id}/resume")
    public ResponseEntity<Void> resumeSingle(@PathVariable UUID id) {
        return handleResume(() -> managementService.resumeSingle(id));
    }

    @PutMapping("/single/{id}/speed-limit")
    public ResponseEntity<Map<String, Object>> setSingleSpeedLimit(
            @PathVariable UUID id,
            @RequestBody(required = false) SpeedLimitRequest body) {
        Double limit = body == null ? null : body.getLimitMbps();
        managementService.setSingleSpeedLimit(id, limit);
        Map<String, Object> response = new HashMap<>();
        response.put("limitMbps", limit);
        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/single/{id}")
    public ResponseEntity<Void> cancelSingle(@PathVariable UUID id) {
        managementService.cancelSingle(id);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/single/{id}/delete")
    public ResponseEntity<Void> deleteSingle(@PathVariable UUID id) {
        managementService.deleteSingle(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * BATCH management
     */
    @PostMapping("/batch/{id}/pause")
    public ResponseEntity<Void> pauseBatch(@PathVariable UUID id) {
        managementService.pauseBatch(id);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/batch/{id}/resume")
    public ResponseEntity<Void> resumeBatch(@PathVariable UUID id) {
        return handleResume(() -> managementService.resumeBatch(id));
    }

    @DeleteMapping("/batch/{id}")
    public ResponseEntity<Void> cancelBatch(@PathVariable UUID id) {
        managementService.cancelBatch(id);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/batch/{id}/delete")
    public ResponseEntity<Void> deleteBatch(@PathVariable UUID id) {
        managementService.deleteBatch(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * DIRECTORY management
     */
    @PostMapping("/directory/{id}/pause")
    public ResponseEntity<Void> pauseDirectory(@PathVariable UUID id) {
        managementService.pauseDirectory(id);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/directory/{id}/resume")
    public ResponseEntity<Void> resumeDirectory(@PathVariable UUID id) {
        return handleResume(() -> managementService.resumeDirectory(id));
    }

    @DeleteMapping("/directory/{id}")
    public ResponseEntity<Void> cancelDirectory(@PathVariable UUID id) {
        managementService.cancelDirectory(id);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/directory/{id}/delete")
    public ResponseEntity<Void> deleteDirectory(@PathVariable UUID id) {
        managementService.deleteDirectory(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Resume can fail if target is unreachable, handle consistently across all types.
     */
    private ResponseEntity<Void> handleResume(Runnable action) {
        try {
            action.run();
            return ResponseEntity.ok().build();
        } catch (FileTransferException e) {
            if (FileTransferErrorRule.isTargetUnreachable(e)
                    || (e.getMessage() != null && e.getMessage().contains("Cannot reach target"))) {
                throw new TransferProtocolException(
                        FileTransferErrorRule.TARGET_UNREACHABLE,
                        FileTransferErrorRule.TARGET_UNREACHABLE_MESSAGE,
                        HttpStatus.SERVICE_UNAVAILABLE,
                        e);
            }
            String msg = e.getMessage() != null ? e.getMessage() : "";
            if (msg.contains("not paused")) {
                throw new TransferProtocolException(
                        "NOT_PAUSED",
                        "Transfer is not paused",
                        HttpStatus.CONFLICT,
                        e);
            }
            throw new TransferProtocolException(
                    "RESUME_FAILED",
                    "Resume failed",
                    HttpStatus.BAD_REQUEST,
                    e);
        }
    }
}