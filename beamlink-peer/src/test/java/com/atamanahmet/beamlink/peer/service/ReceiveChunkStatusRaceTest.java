package com.atamanahmet.beamlink.peer.service;

import com.atamanahmet.beamlink.peer.service.ReceiveConfirmationStore;
import com.atamanahmet.beamlink.common.config.TransferProperties;
import com.atamanahmet.beamlink.common.domain.enums.PauseOwner;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.common.exception.TransferErrorCodes;
import com.atamanahmet.beamlink.common.exception.TransferProtocolException;
import com.atamanahmet.beamlink.common.service.ReceiveFileChannels;
import com.atamanahmet.beamlink.common.service.ReceiveStallTracker;
import com.atamanahmet.beamlink.common.util.FileChecksum;
import com.atamanahmet.beamlink.peer.config.StorageConfig;
import com.atamanahmet.beamlink.peer.domain.FileTransfer;
import com.atamanahmet.beamlink.peer.domain.enums.SettingKey;
import com.atamanahmet.beamlink.peer.http.TransferHttpClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReceiveChunkStatusRaceTest {

    private static final byte[] BODY = new byte[] {1};

    @TempDir
    Path temp;

    private FileTransferService fileTransferService;
    private ReceiveFileChannels receiveFileChannels;
    private TransferHttpClient transferHttpClient;
    private StorageService storageService;
    private DiskReserveProvider reserve;
    private ChunkReceiverService receiver;

    @BeforeEach
    void setUp() throws Exception {
        Path uploads = temp.resolve("uploads");
        SettingsService settings = mock(SettingsService.class);
        when(settings.get(SettingKey.STORAGE_UPLOAD_DIR)).thenReturn(Optional.of(uploads.toString()));
        StorageConfig storageConfig = mock(StorageConfig.class);
        when(storageConfig.getDefaultUploadsDir()).thenReturn(uploads);
        storageService = new StorageService(storageConfig, settings);
        storageService.init();

        fileTransferService = mock(FileTransferService.class);
        receiveFileChannels = mock(ReceiveFileChannels.class);
        transferHttpClient = mock(TransferHttpClient.class);
        reserve = mock(DiskReserveProvider.class);
        when(reserve.getBytes()).thenReturn(0L);
        DeviceService deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceId()).thenReturn(UUID.randomUUID());
        when(deviceService.getDeviceName()).thenReturn("peer");
        TransferProperties props = mock(TransferProperties.class);
        when(props.getChunkSizeBytes()).thenReturn(1024 * 1024);

        receiver = new ChunkReceiverService(
                fileTransferService,
                mock(DirectoryTransferService.class),
                mock(BatchTransferService.class),
                mock(TransferLogService.class),
                deviceService,
                storageService,
                receiveFileChannels,
                mock(ReceiveStallTracker.class),
                transferHttpClient,
                props,
                reserve,
                mock(ReceiveConfirmationStore.class));
    }

    /**
     * Builds a receive row whose partial file exists under the partial dir.
     */
    private FileTransfer row(UUID id, TransferStatus status, long fileSize) throws Exception {
        Path partial = storageService.getPartialDir().resolve(id + ".part");
        if (!Files.exists(partial)) {
            Files.write(partial, new byte[(int) fileSize]);
        }
        FileTransfer ft = FileTransfer.initiate(
                id, UUID.randomUUID(), null, id + ".bin", partial.toString(), fileSize);
        ft.setStatus(status);
        ft.setSourceIp("10.0.0.5");
        ft.setSourcePort(9091);
        return ft;
    }

    private void sendChunk(FileTransfer ft) {
        receiver.receiveChunk(
                ft.getTransferId(),
                0L,
                1L,
                new ByteArrayInputStream(BODY),
                FileChecksum.sha256Hex(BODY),
                ft.getSourceDeviceId());
    }

    private static String codeOf(Throwable error) {
        return ((TransferProtocolException) error).getCode();
    }

    @Test
    void shouldFailTheRowAndKeepThePartialWhenTheFileCannotBeMoved() throws Exception {
        UUID id = UUID.randomUUID();
        FileTransfer ft = row(id, TransferStatus.ACTIVE, 1L);
        ft.setDirectoryName("blocked");
        ft.setRelativePath("a.bin");
        Files.writeString(temp.resolve("uploads/blocked"), "a file, not a folder");
        when(fileTransferService.findByTransferId(id)).thenReturn(Optional.of(ft));
        when(fileTransferService.completeIfRunning(eq(id), anyLong(), any(), anyLong())).thenReturn(1);
        when(receiveFileChannels.write(eq(id), any(), eq(0L), any())).thenReturn(1L);

        assertThatThrownBy(() -> sendChunk(ft))
                .isInstanceOf(TransferProtocolException.class)
                .extracting(ReceiveChunkStatusRaceTest::codeOf)
                .isEqualTo(TransferErrorCodes.TRANSFER_NOT_ACTIVE);

        verify(fileTransferService).failIfCompleted(
                id, "Could not save the file to the download folder");
        assertThat(Path.of(ft.getFilePath())).exists();
    }

    @Test
    void shouldRejectChunkWhenRowCancelledAfterFirstLoadAndWriteNothing() throws Exception {
        UUID id = UUID.randomUUID();
        FileTransfer active = row(id, TransferStatus.ACTIVE, 10L);
        FileTransfer cancelled = row(id, TransferStatus.CANCELLED, 10L);
        when(fileTransferService.findByTransferId(id))
                .thenReturn(Optional.of(active), Optional.of(cancelled));

        assertThatThrownBy(() -> sendChunk(active))
                .isInstanceOf(TransferProtocolException.class)
                .extracting(ReceiveChunkStatusRaceTest::codeOf)
                .isEqualTo(TransferErrorCodes.TRANSFER_NOT_ACTIVE);

        verify(receiveFileChannels, never()).write(any(), any(), anyLong(), any());
    }

    @Test
    void shouldAnswerTransferPausedWhenRowPausedAfterFirstLoad() throws Exception {
        UUID id = UUID.randomUUID();
        FileTransfer active = row(id, TransferStatus.ACTIVE, 10L);
        FileTransfer paused = row(id, TransferStatus.PAUSED, 10L);
        paused.setPausedBy(PauseOwner.SOURCE);
        when(fileTransferService.findByTransferId(id))
                .thenReturn(Optional.of(active), Optional.of(paused));

        assertThatThrownBy(() -> sendChunk(active))
                .isInstanceOf(TransferProtocolException.class)
                .extracting(ReceiveChunkStatusRaceTest::codeOf)
                .isEqualTo("TRANSFER_PAUSED");

        verify(receiveFileChannels, never()).write(any(), any(), anyLong(), any());
    }

    @Test
    void shouldRejectChunkWhenProgressSaveChangesNoRow() throws Exception {
        UUID id = UUID.randomUUID();
        FileTransfer active = row(id, TransferStatus.ACTIVE, 10L);
        when(fileTransferService.findByTransferId(id)).thenReturn(Optional.of(active));
        when(receiveFileChannels.write(any(), any(), anyLong(), any())).thenReturn(1L);
        when(fileTransferService.updateProgress(eq(id), eq(1L), any(), anyLong())).thenReturn(0);

        assertThatThrownBy(() -> sendChunk(active))
                .isInstanceOf(TransferProtocolException.class)
                .extracting(ReceiveChunkStatusRaceTest::codeOf)
                .isEqualTo(TransferErrorCodes.TRANSFER_NOT_ACTIVE);
    }

    @Test
    void shouldKeepPartialWhenCompleteChangesNoRow() throws Exception {
        UUID id = UUID.randomUUID();
        FileTransfer active = row(id, TransferStatus.ACTIVE, 1L);
        when(fileTransferService.findByTransferId(id)).thenReturn(Optional.of(active));
        when(receiveFileChannels.write(any(), any(), anyLong(), any())).thenReturn(1L);
        when(fileTransferService.completeIfRunning(eq(id), eq(1L), any(), anyLong())).thenReturn(0);

        assertThatThrownBy(() -> sendChunk(active))
                .isInstanceOf(TransferProtocolException.class)
                .extracting(ReceiveChunkStatusRaceTest::codeOf)
                .isEqualTo(TransferErrorCodes.TRANSFER_NOT_ACTIVE);

        assertThat(Path.of(active.getFilePath())).exists();
    }

    @Test
    void shouldNotPauseOrNotifyWhenDiskPauseChangesNoRow() throws Exception {
        UUID id = UUID.randomUUID();
        FileTransfer active = row(id, TransferStatus.ACTIVE, 10L);
        when(fileTransferService.findByTransferId(id)).thenReturn(Optional.of(active));
        when(reserve.getBytes()).thenReturn(Long.MAX_VALUE / 2);
        when(fileTransferService.pauseIfRunning(eq(id), eq(PauseOwner.TARGET), anyString(), anyLong()))
                .thenReturn(0);

        assertThatThrownBy(() -> sendChunk(active))
                .isInstanceOf(TransferProtocolException.class)
                .extracting(ReceiveChunkStatusRaceTest::codeOf)
                .isEqualTo(TransferErrorCodes.TRANSFER_NOT_ACTIVE);

        verify(transferHttpClient, never())
                .notifyPauseToPeer(any(), anyInt(), any(), any(), any());
        verify(receiveFileChannels, never()).close(any());
    }

    @Test
    void shouldKeepPartialAndSkipNotifyWhenSizeMismatchChangesNoRow() throws Exception {
        UUID id = UUID.randomUUID();
        FileTransfer active = row(id, TransferStatus.ACTIVE, 10L);
        when(fileTransferService.failIfRunning(eq(id), eq("SIZE_MISMATCH"), anyLong())).thenReturn(0);

        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(
                receiver, "markSizeMismatch", active, id))
                .isInstanceOf(TransferProtocolException.class)
                .extracting(ReceiveChunkStatusRaceTest::codeOf)
                .isEqualTo(TransferErrorCodes.TRANSFER_NOT_ACTIVE);

        assertThat(Path.of(active.getFilePath())).exists();
        verify(transferHttpClient, never()).notifyFailToPeer(any(), anyInt(), any(), any());
    }

    @Test
    void shouldKeepPartialAndChannelWhenFailNotifyChangesNoRow() throws Exception {
        UUID id = UUID.randomUUID();
        FileTransfer cancelled = row(id, TransferStatus.CANCELLED, 10L);
        when(fileTransferService.findByTransferId(id)).thenReturn(Optional.of(cancelled));
        when(fileTransferService.failIfRunning(eq(id), eq("peer-fail"), anyLong())).thenReturn(0);

        receiver.failReceive(id, "peer-fail", cancelled.getSourceDeviceId());

        assertThat(Path.of(cancelled.getFilePath())).exists();
        verify(receiveFileChannels, never()).close(any());
    }

    @Test
    void shouldFlushOffsetWithoutStatusWriteWhenReceivePaused() throws Exception {
        UUID id = UUID.randomUUID();
        FileTransfer cancelled = row(id, TransferStatus.CANCELLED, 10L);
        when(fileTransferService.findByTransferId(id)).thenReturn(Optional.of(cancelled));

        receiver.onReceivePaused(id);

        verify(fileTransferService).updateProgress(eq(id), eq(0L), any(), anyLong());
        verify(fileTransferService, never()).save(any());
    }
}
