package com.atamanahmet.beamlink.nexus.service;

import com.atamanahmet.beamlink.nexus.service.ReceiveConfirmationStore;
import com.atamanahmet.beamlink.common.config.TransferProperties;
import com.atamanahmet.beamlink.nexus.domain.FileTransfer;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.nexus.http.TransferHttpClient;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import com.atamanahmet.beamlink.common.service.ReceiveFileChannels;
import com.atamanahmet.beamlink.common.service.ReceiveStallTracker;

class ChunkReceiverEmptyFileTest {

    @Test
    void prepareReceiveCompletesZeroByteFile() {
        StorageService storageService = mock(StorageService.class);
        when(storageService.usableBytes()).thenReturn(10_000_000_000L);
        when(storageService.resolvePartialPath(any(), any())).thenReturn(Path.of("empty.bin.part"));
        DiskReserveProvider provider = mock(DiskReserveProvider.class);
        when(provider.getBytes()).thenReturn(1073741824L);

        FileTransferService fileTransferService = mock(FileTransferService.class);
        when(fileTransferService.completeIfRunning(any(), eq(0L), any(), eq(0L))).thenReturn(1);

        ChunkReceiverService receiver = new ChunkReceiverService(
                fileTransferService,
                storageService,
                mock(TransferLogService.class),
                mock(DirectoryTransferService.class),
                mock(BatchTransferService.class),
                mock(ReceiveFileChannels.class),
                mock(ReceiveStallTracker.class),
                mock(TransferHttpClient.class),
                mock(TransferProperties.class),
                provider,
                mock(ReceiveConfirmationStore.class));

        FileTransfer transfer = FileTransfer.initiate(
                UUID.randomUUID(), UUID.randomUUID(), null, "empty.bin", null, 0L);
        transfer.setStatus(TransferStatus.ACTIVE);

        transfer.setSourceIp("10.0.0.5");
        transfer.setSourcePort(9443);
        receiver.prepareReceive(transfer, transfer.getSourceDeviceId());

        verify(fileTransferService).completeIfRunning(transfer.getTransferId(), 0L, null, 0L);
        verify(storageService).allocatePartialFile(any(), eq(0L));
        verify(storageService).moveToFinalLocation(transfer);
    }
}
