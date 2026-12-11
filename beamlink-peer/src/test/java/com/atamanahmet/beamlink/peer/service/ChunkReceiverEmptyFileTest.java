package com.atamanahmet.beamlink.peer.service;

import com.atamanahmet.beamlink.peer.service.ReceiveConfirmationStore;
import com.atamanahmet.beamlink.common.config.TransferProperties;
import com.atamanahmet.beamlink.peer.domain.FileTransfer;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.peer.http.TransferHttpClient;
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
        DeviceService deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceId()).thenReturn(UUID.randomUUID());
        when(deviceService.getDeviceName()).thenReturn("device");
        DiskReserveProvider provider = mock(DiskReserveProvider.class);
        when(provider.getBytes()).thenReturn(1073741824L);

        FileTransferService fileTransferService = mock(FileTransferService.class);
        when(fileTransferService.completeIfRunning(any(), eq(0L), any(), eq(0L))).thenReturn(1);

        ChunkReceiverService receiver = new ChunkReceiverService(
                fileTransferService,
                mock(DirectoryTransferService.class),
                mock(BatchTransferService.class),
                mock(TransferLogService.class),
                deviceService,
                storageService,
                mock(ReceiveFileChannels.class),
                mock(ReceiveStallTracker.class),
                mock(TransferHttpClient.class),
                mock(TransferProperties.class),
                provider,
                mock(ReceiveConfirmationStore.class));

        UUID source = UUID.randomUUID();
        FileTransfer transfer = FileTransfer.initiate(
                UUID.randomUUID(), source, null, "empty.bin", null, 0L);
        transfer.setStatus(TransferStatus.ACTIVE);

        transfer.setSourceIp("10.0.0.5");
        transfer.setSourcePort(9443);
        receiver.prepareReceive(transfer, source);

        verify(fileTransferService).completeIfRunning(transfer.getTransferId(), 0L, null, 0L);
        verify(storageService).allocatePartialFile(any(), eq(0L));
        verify(storageService).moveToFinalLocation(transfer);
    }
}
