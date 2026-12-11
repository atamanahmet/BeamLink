package com.atamanahmet.beamlink.peer.service;

import com.atamanahmet.beamlink.peer.service.ReceiveConfirmationStore;
import com.atamanahmet.beamlink.common.config.TransferProperties;
import com.atamanahmet.beamlink.peer.domain.FileTransfer;
import com.atamanahmet.beamlink.common.exception.InsufficientDiskException;
import com.atamanahmet.beamlink.peer.http.TransferHttpClient;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import com.atamanahmet.beamlink.common.service.ReceiveFileChannels;
import com.atamanahmet.beamlink.common.service.ReceiveStallTracker;

class ChunkReceiverDiskSpaceTest {

    @Test
    void prepareReceiveRejectsWhenDiskFull() {
        StorageService storageService = mock(StorageService.class);
        when(storageService.usableBytes()).thenReturn(100L);
        DiskReserveProvider provider = mock(DiskReserveProvider.class);
        when(provider.getBytes()).thenReturn(1073741824L);

        ChunkReceiverService receiver = new ChunkReceiverService(
                mock(FileTransferService.class),
                mock(DirectoryTransferService.class),
                mock(BatchTransferService.class),
                mock(TransferLogService.class),
                mock(DeviceService.class),
                storageService,
                mock(ReceiveFileChannels.class),
                mock(ReceiveStallTracker.class),
                mock(TransferHttpClient.class),
                mock(TransferProperties.class),
                provider,
                mock(ReceiveConfirmationStore.class));

        UUID source = UUID.randomUUID();
        FileTransfer transfer = FileTransfer.initiate(
                UUID.randomUUID(), source, null, "a.bin", null, 1024L);

        transfer.setSourceIp("10.0.0.5");
        transfer.setSourcePort(9443);
        assertThatThrownBy(() -> receiver.prepareReceive(transfer, source))
                .isInstanceOf(InsufficientDiskException.class);
        verify(storageService, never()).allocatePartialFile(any(), anyLong());
    }
}
