package com.atamanahmet.beamlink.nexus.service;

import com.atamanahmet.beamlink.nexus.service.ReceiveConfirmationStore;
import com.atamanahmet.beamlink.common.config.TransferProperties;
import com.atamanahmet.beamlink.nexus.domain.FileTransfer;
import com.atamanahmet.beamlink.common.exception.InsufficientDiskException;
import com.atamanahmet.beamlink.nexus.http.TransferHttpClient;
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
                UUID.randomUUID(), UUID.randomUUID(), null, "a.bin", null, 1024L);

        transfer.setSourceIp("10.0.0.5");
        transfer.setSourcePort(9443);
        assertThatThrownBy(() -> receiver.prepareReceive(transfer, transfer.getSourceDeviceId()))
                .isInstanceOf(InsufficientDiskException.class);
        verify(storageService, never()).allocatePartialFile(any(), anyLong());
    }
}
