package com.atamanahmet.beamlink.peer.service;

import com.atamanahmet.beamlink.common.domain.enums.PauseOwner;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.peer.config.DeviceConfig;
import com.atamanahmet.beamlink.peer.config.NexusMdnsDiscovery;
import com.atamanahmet.beamlink.peer.domain.FileTransfer;
import com.atamanahmet.beamlink.peer.repository.FileTransferRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
class FileTransferStatusSafeWriteTest {

    private static final Path runtimeDir;
    private static final Path dbFile;

    static {
        try {
            runtimeDir = Files.createTempDirectory("beamlink-peer-status-safe-");
            Files.createDirectories(runtimeDir.resolve("data/database"));
            Files.createDirectories(runtimeDir.resolve("data/uploads"));
            Files.createDirectories(runtimeDir.resolve("logs"));
            dbFile = runtimeDir.resolve("data/database/peer-status-safe.db");
            System.setProperty("beamlink.runtime.dir", runtimeDir.toAbsolutePath().toString());
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @MockitoBean
    private NetworkRegistrationService networkRegistrationService;

    @MockitoBean
    private NexusMdnsDiscovery mdnsDiscovery;

    @DynamicPropertySource
    static void sqliteProps(DynamicPropertyRegistry registry) {
        registry.add("beamlink.runtime.dir", () -> runtimeDir.toAbsolutePath().toString());
        registry.add(
                "spring.datasource.url",
                () -> "jdbc:sqlite:" + dbFile.toAbsolutePath()
                        + "?journal_mode=WAL&busy_timeout=3000&foreign_keys=on");
        registry.add("PEER_UI_SECRET", () -> "test-ui-secret-for-status-safe");
        registry.add("peer.tls.port", () -> 19091);
    }

    @Autowired
    private FileTransferService fileTransferService;

    @Autowired
    private FileTransferRepository fileTransferRepository;

    @Autowired
    private StorageService storageService;

    @MockitoBean
    private ChunkReceiverService chunkReceiverService;

    @BeforeEach
    void cleanRows() {
        fileTransferRepository.deleteAll();
    }

    @Test
    void progressAndCompleteDoNotOverwriteExpired() {
        FileTransfer row = runningRow(TransferStatus.ACTIVE, null);
        fileTransferService.save(row);

        assertThat(fileTransferService.expireIfRunning(row.getTransferId())).isEqualTo(1);

        Instant now = Instant.now();
        assertThat(fileTransferService.updateProgress(
                row.getTransferId(), 42L, now, 7L)).isEqualTo(0);
        assertThat(fileTransferService.completeIfRunning(
                row.getTransferId(), 42L, now, 7L)).isEqualTo(0);

        FileTransfer after = fileTransferService.findByTransferId(row.getTransferId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(TransferStatus.EXPIRED);
        assertThat(after.getConfirmedOffset()).isEqualTo(0L);
    }

    @ParameterizedTest
    @EnumSource(names = {"COMPLETED", "CANCELLED"})
    void expireIfRunningLeavesTerminalRowAndPartial(TransferStatus terminal) throws Exception {
        Path partial = storageService.getPartialDir().resolve("terminal-" + terminal + ".part");
        Files.writeString(partial, "partial-keep", StandardCharsets.UTF_8);

        FileTransfer row = runningRow(terminal, partial.toString());
        fileTransferService.save(row);

        assertThat(fileTransferService.expireIfRunning(row.getTransferId())).isEqualTo(0);

        FileTransfer after = fileTransferService.findByTransferId(row.getTransferId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(terminal);
        assertThat(partial).exists();
    }

    /**
     * Job saw ACTIVE, but DB already terminal: count gate must skip side effects.
     */
    @ParameterizedTest
    @EnumSource(names = {"COMPLETED", "CANCELLED"})
    void expireJobRaceLeavesTerminalRowAndPartial(TransferStatus terminal) throws Exception {
        Path partial = storageService.getPartialDir().resolve("race-" + terminal + ".part");
        Files.writeString(partial, "partial-keep", StandardCharsets.UTF_8);

        FileTransfer dbRow = runningRow(terminal, partial.toString());
        dbRow.setExpiresAt(Instant.now().minusSeconds(60));
        fileTransferService.save(dbRow);

        FileTransfer staleActive = FileTransfer.initiate(
                dbRow.getTransferId(),
                dbRow.getSourceDeviceId(),
                dbRow.getTargetDeviceId(),
                dbRow.getFileName(),
                partial.toString(),
                dbRow.getFileSize());
        staleActive.setStatus(TransferStatus.ACTIVE);
        staleActive.setExpiresAt(dbRow.getExpiresAt());

        FileTransferService fts = mock(FileTransferService.class);
        when(fts.findByStatusAndExpiresAtBefore(eq(TransferStatus.ACTIVE), any()))
                .thenReturn(List.of(staleActive));
        when(fts.findByStatusAndExpiresAtBefore(eq(TransferStatus.PAUSED), any()))
                .thenReturn(List.of());
        when(fts.expireIfRunning(dbRow.getTransferId()))
                .thenAnswer(inv -> fileTransferService.expireIfRunning(inv.getArgument(0)));

        TransferExpiryJob raceJob = new TransferExpiryJob(
                mock(DeviceConfig.class), fts, storageService, chunkReceiverService);
        raceJob.expireStaleTransfers();

        FileTransfer after = fileTransferService.findByTransferId(dbRow.getTransferId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(terminal);
        assertThat(partial).exists();
        verify(chunkReceiverService, never()).onReceiveExpired(any());
    }

    @ParameterizedTest
    @EnumSource(names = {"ACTIVE", "PAUSED"})
    void expireIfRunningMarksExpired(TransferStatus status) {
        FileTransfer row = runningRow(status, null);
        fileTransferService.save(row);

        assertThat(fileTransferService.expireIfRunning(row.getTransferId())).isEqualTo(1);

        FileTransfer after = fileTransferService.findByTransferId(row.getTransferId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(TransferStatus.EXPIRED);
    }

    @ParameterizedTest
    @EnumSource(names = {"ACTIVE", "PAUSED", "PENDING"})
    void failIfRunningMarksFailedWithReasonAndOffset(TransferStatus status) {
        FileTransfer row = runningRow(status, null);
        fileTransferService.save(row);

        assertThat(fileTransferService.failIfRunning(row.getTransferId(), "boom", 9L)).isEqualTo(1);

        FileTransfer after = fileTransferService.findByTransferId(row.getTransferId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(TransferStatus.FAILED);
        assertThat(after.getFailureReason()).isEqualTo("boom");
        assertThat(after.getConfirmedOffset()).isEqualTo(9L);
    }

    @ParameterizedTest
    @EnumSource(names = {"CANCELLED", "COMPLETED", "EXPIRED", "FAILED"})
    void failIfRunningLeavesTerminalRow(TransferStatus terminal) {
        FileTransfer row = runningRow(terminal, null);
        fileTransferService.save(row);

        assertThat(fileTransferService.failIfRunning(row.getTransferId(), "boom", 9L)).isEqualTo(0);

        FileTransfer after = fileTransferService.findByTransferId(row.getTransferId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(terminal);
        assertThat(after.getFailureReason()).isNull();
        assertThat(after.getConfirmedOffset()).isEqualTo(0L);
    }

    @ParameterizedTest
    @EnumSource(names = {"ACTIVE", "PAUSED"})
    void pauseIfRunningSetsOwnerReasonAndOffset(TransferStatus status) {
        FileTransfer row = runningRow(status, null);
        fileTransferService.save(row);

        assertThat(fileTransferService.pauseIfRunning(
                row.getTransferId(), PauseOwner.TARGET, "DISK", 5L)).isEqualTo(1);

        FileTransfer after = fileTransferService.findByTransferId(row.getTransferId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(TransferStatus.PAUSED);
        assertThat(after.getPausedBy()).isEqualTo(PauseOwner.TARGET);
        assertThat(after.getFailureReason()).isEqualTo("DISK");
        assertThat(after.getConfirmedOffset()).isEqualTo(5L);
    }

    @ParameterizedTest
    @EnumSource(names = {"CANCELLED", "COMPLETED", "EXPIRED", "FAILED"})
    void pauseIfRunningLeavesTerminalRow(TransferStatus terminal) {
        FileTransfer row = runningRow(terminal, null);
        fileTransferService.save(row);

        assertThat(fileTransferService.pauseIfRunning(
                row.getTransferId(), PauseOwner.TARGET, "DISK", 5L)).isEqualTo(0);

        FileTransfer after = fileTransferService.findByTransferId(row.getTransferId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(terminal);
        assertThat(after.getPausedBy()).isNull();
    }

    /**
     * Builds a minimal row for status-safe write tests.
     */
    private static FileTransfer runningRow(TransferStatus status, String filePath) {
        FileTransfer ft = FileTransfer.initiate(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "safe.bin",
                filePath,
                1L);
        ft.setStatus(status);
        ft.setExpiresAt(Instant.now().minusSeconds(30));
        return ft;
    }
}
