package com.atamanahmet.beamlink.nexus.service;

import com.atamanahmet.beamlink.nexus.service.ReceiveConfirmationStore;
import com.atamanahmet.beamlink.common.config.TransferProperties;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.common.exception.InvalidRequestException;
import com.atamanahmet.beamlink.common.service.ReceiveFileChannels;
import com.atamanahmet.beamlink.common.service.ReceiveStallTracker;
import com.atamanahmet.beamlink.common.util.FileChecksum;
import com.atamanahmet.beamlink.nexus.config.StorageConfig;
import com.atamanahmet.beamlink.nexus.domain.FileTransfer;
import com.atamanahmet.beamlink.nexus.domain.enums.SettingKey;
import com.atamanahmet.beamlink.nexus.http.TransferHttpClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PoisonedPartialCleanupTest {

    @TempDir
    Path temp;

    private Path outsideFile;
    private FileTransferService fileTransferService;
    private ChunkReceiverService receiver;

    @BeforeEach
    void setUp() throws Exception {
        Path uploads = temp.resolve("uploads");
        Path outsideDir = temp.resolve("outside");
        Files.createDirectories(outsideDir);
        outsideFile = outsideDir.resolve("poison.bin");
        Files.writeString(outsideFile, "keep-me", StandardCharsets.UTF_8);

        SettingsService settings = mock(SettingsService.class);
        when(settings.get(SettingKey.STORAGE_UPLOAD_DIR)).thenReturn(Optional.of(uploads.toString()));
        StorageConfig storageConfig = mock(StorageConfig.class);
        when(storageConfig.getDefaultUploadsDir()).thenReturn(uploads);
        StorageService storageService = new StorageService(storageConfig, settings);
        storageService.init();

        fileTransferService = mock(FileTransferService.class);
        when(fileTransferService.save(any())).thenAnswer(inv -> inv.getArgument(0));

        DiskReserveProvider reserve = mock(DiskReserveProvider.class);
        when(reserve.getBytes()).thenReturn(0L);
        TransferProperties props = mock(TransferProperties.class);
        when(props.getChunkSizeBytes()).thenReturn(1024 * 1024);

        receiver = new ChunkReceiverService(
                fileTransferService,
                storageService,
                mock(TransferLogService.class),
                mock(DirectoryTransferService.class),
                mock(BatchTransferService.class),
                mock(ReceiveFileChannels.class),
                mock(ReceiveStallTracker.class),
                mock(TransferHttpClient.class),
                props,
                reserve,
                mock(ReceiveConfirmationStore.class));
    }

    /**
     * Builds a FileTransfer with a chosen stored filePath.
     */
    static FileTransfer transferWithPath(String fileName, String filePath, long fileSize) {
        FileTransfer ft = FileTransfer.initiate(
                UUID.randomUUID(), UUID.randomUUID(), null, fileName, filePath, fileSize);
        ft.setStatus(TransferStatus.ACTIVE);
        ft.setIdleMinutes(24 * 60);
        return ft;
    }

    @Test
    void cancelSkipsPoisonedDeleteAndMarksCancelled() throws Exception {
        FileTransfer ft = transferWithPath("a.bin", outsideFile.toString(), 1L);
        when(fileTransferService.findByTransferId(ft.getTransferId())).thenReturn(Optional.of(ft));
        when(fileTransferService.cancelIfRunning(ft.getTransferId(), 0L)).thenReturn(1);

        receiver.cancelReceive(ft.getTransferId(), ft.getSourceDeviceId());

        verify(fileTransferService).cancelIfRunning(ft.getTransferId(), 0L);
        assertThat(outsideFile).exists();
        assertThat(Files.readString(outsideFile)).isEqualTo("keep-me");
    }

    @Test
    void failSkipsPoisonedDeleteAndMarksFailed() throws Exception {
        FileTransfer ft = transferWithPath("a.bin", outsideFile.toString(), 1L);
        when(fileTransferService.findByTransferId(ft.getTransferId())).thenReturn(Optional.of(ft));
        when(fileTransferService.failIfRunning(ft.getTransferId(), "peer-fail", 0L)).thenReturn(1);

        receiver.failReceive(ft.getTransferId(), "peer-fail", ft.getSourceDeviceId());

        verify(fileTransferService).failIfRunning(ft.getTransferId(), "peer-fail", 0L);
        assertThat(outsideFile).exists();
        assertThat(Files.readString(outsideFile)).isEqualTo("keep-me");
    }

    @Test
    void sizeMismatchSkipsPoisonedDeleteAndMarksFailed() throws Exception {
        FileTransfer ft = transferWithPath("a.bin", outsideFile.toString(), 1L);
        when(fileTransferService.failIfRunning(ft.getTransferId(), "SIZE_MISMATCH", 0L)).thenReturn(1);

        ReflectionTestUtils.invokeMethod(
                receiver, "markSizeMismatch", ft, ft.getTransferId());

        verify(fileTransferService).failIfRunning(ft.getTransferId(), "SIZE_MISMATCH", 0L);
        assertThat(outsideFile).exists();
        assertThat(Files.readString(outsideFile)).isEqualTo("keep-me");
    }

    @Test
    void chunkOnPoisonedRowStillRejectsWithoutTouchingOutsideFile() throws Exception {
        FileTransfer ft = transferWithPath("a.bin", outsideFile.toString(), 10L);
        when(fileTransferService.findByTransferId(ft.getTransferId())).thenReturn(Optional.of(ft));
        long before = Files.size(outsideFile);
        byte[] body = new byte[] {1};
        String sha = FileChecksum.sha256Hex(body);

        assertThatThrownBy(() -> receiver.receiveChunk(
                ft.getTransferId(),
                0L,
                1L,
                new ByteArrayInputStream(body),
                sha,
                ft.getSourceDeviceId()))
                .isInstanceOf(InvalidRequestException.class)
                .extracting(ex -> ((InvalidRequestException) ex).getCode())
                .isIn("PATH_ESCAPE", "PATH_EQUALS_ROOT");

        assertThat(outsideFile).exists();
        assertThat(Files.size(outsideFile)).isEqualTo(before);
        assertThat(Files.readString(outsideFile)).isEqualTo("keep-me");
    }
}
