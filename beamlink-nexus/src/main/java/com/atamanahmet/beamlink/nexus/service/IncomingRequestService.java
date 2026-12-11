package com.atamanahmet.beamlink.nexus.service;

import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.common.domain.enums.TransferType;
import com.atamanahmet.beamlink.common.dto.IncomingRequest;
import com.atamanahmet.beamlink.common.service.ConfirmationRule;
import com.atamanahmet.beamlink.nexus.domain.FileTransfer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Lists the sends that wait for an answer and tells open screens when that list changes.
 */
@Service
@RequiredArgsConstructor
public class IncomingRequestService {

    public static final String CHANGED_EVENT = "incoming_changed";

    private final FileTransferService fileTransferService;
    private final SseEmitters sseEmitters;

    /**
     * One entry per single file, batch or folder, oldest first.
     */
    public List<IncomingRequest> list() {
        return fileTransferService.findByStatus(TransferStatus.PAUSED).stream()
                .filter(row -> ConfirmationRule.isAwaiting(row.getStatus(), row.getFailureReason()))
                .sorted(Comparator.comparing(FileTransfer::getCreatedAt))
                .collect(Collectors.groupingBy(
                        IncomingRequestService::requestId, LinkedHashMap::new, Collectors.toList()))
                .entrySet().stream()
                .map(IncomingRequestService::toRequest)
                .toList();
    }

    public void announceChange() {
        sseEmitters.broadcast(CHANGED_EVENT, Map.of());
    }

    private static UUID requestId(FileTransfer row) {
        if (row.getDirectoryTransferId() != null) {
            return row.getDirectoryTransferId();
        }
        return row.getBatchTransferId() != null ? row.getBatchTransferId() : row.getTransferId();
    }

    private static IncomingRequest toRequest(Map.Entry<UUID, List<FileTransfer>> group) {
        List<FileTransfer> rows = group.getValue();
        FileTransfer first = rows.get(0);
        boolean folder = first.getDirectoryTransferId() != null;
        TransferType type = folder ? TransferType.DIRECTORY
                : first.getBatchTransferId() != null ? TransferType.BATCH : TransferType.SINGLE;
        return new IncomingRequest(
                group.getKey(),
                type,
                folder ? first.getDirectoryName() : first.getFileName(),
                rows.size(),
                rows.stream().mapToLong(FileTransfer::getFileSize).sum(),
                first.getSourceDeviceId());
    }
}
