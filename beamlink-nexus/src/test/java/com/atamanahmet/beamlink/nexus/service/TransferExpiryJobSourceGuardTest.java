package com.atamanahmet.beamlink.nexus.service;

import com.atamanahmet.beamlink.nexus.http.TransferHttpClient;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.nexus.config.StorageConfig;
import com.atamanahmet.beamlink.nexus.domain.FileTransfer;
import com.atamanahmet.beamlink.nexus.domain.enums.SettingKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransferExpiryJobSourceGuardTest {

    @TempDir
    Path temp;

    private Path sourceFile;
    private StorageService storageService;
    private FileTransferService fileTransferService;
    private ChunkReceiverService channelCloser;
    private TransferExpiryJob expiryJob;

    @BeforeEach
    void setUp() throws Exception {
        Path uploads = temp.resolve("uploads");
        Path outsideDir = temp.resolve("outside");
        Files.createDirectories(outsideDir);
        sourceFile = outsideDir.resolve("send-source.bin");
        Files.writeString(sourceFile, "source-keep", StandardCharsets.UTF_8);

        SettingsService settings = mock(SettingsService.class);
        when(settings.get(SettingKey.STORAGE_UPLOAD_DIR)).thenReturn(Optional.of(uploads.toString()));
        StorageConfig storageConfig = mock(StorageConfig.class);
        when(storageConfig.getDefaultUploadsDir()).thenReturn(uploads);
        storageService = new StorageService(storageConfig, settings);
        storageService.init();

        fileTransferService = mock(FileTransferService.class);
        channelCloser = mock(ChunkReceiverService.class);
        TransferExpiryStore expiryStore = mock(TransferExpiryStore.class);
        when(expiryStore.runningHours()).thenReturn(24);
        when(expiryStore.pausedHours()).thenReturn(24);
        expiryJob = new TransferExpiryJob(
                fileTransferService, expiryStore, new TransferExpiryService(
                        fileTransferService, storageService, channelCloser,
                        mock(BatchTransferService.class), mock(DirectoryTransferService.class),
                        mock(TransferHttpClient.class)));
    }

    @ParameterizedTest
    @EnumSource(names = {"ACTIVE", "PAUSED"})
    void expiryKeepsSourceFileOfAnExpiredSendRow(TransferStatus status) throws Exception {
        FileTransfer sendRow = FileTransfer.initiate(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "send-source.bin",
                sourceFile.toString(),
                1L);
        sendRow.setStatus(status);
        sendRow.setIdleMinutes(24 * 60);

        when(fileTransferService.findByStatusIn(any())).thenReturn(List.of(sendRow));
        when(fileTransferService.expireIfRunning(sendRow.getTransferId())).thenReturn(1);

        expiryJob.expireStaleTransfers();

        verify(fileTransferService).expireIfRunning(sendRow.getTransferId());
        verify(channelCloser).onReceiveExpired(sendRow.getTransferId());
        assertThat(sourceFile).exists();
        assertThat(Files.readString(sourceFile)).isEqualTo("source-keep");
    }
}
