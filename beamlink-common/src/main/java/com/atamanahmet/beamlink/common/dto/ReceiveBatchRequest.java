package com.atamanahmet.beamlink.common.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
public class ReceiveBatchRequest {

    private UUID batchTransferId;
    private UUID dispatchId;
    private UUID sourceDeviceId;
    private String sourceIp;
    private Integer sourcePort;
    private int totalFiles;
    private long totalSize;
    private List<FileEntry> files;

    @Getter
    @Setter
    @NoArgsConstructor
    public static class FileEntry {
        private UUID transferId;
        private String fileName;
        private Long fileSize;
    }
}