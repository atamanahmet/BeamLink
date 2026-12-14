package com.atamanahmet.beamlink.peer.service;

import com.atamanahmet.beamlink.common.exception.ForbiddenException;
import com.atamanahmet.beamlink.common.domain.enums.GroupTransferStatus;
import com.atamanahmet.beamlink.common.domain.enums.PauseOwner;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.common.dto.InitiateTransferRequest;
import com.atamanahmet.beamlink.peer.config.NexusMdnsDiscovery;
import com.atamanahmet.beamlink.peer.domain.BatchTransfer;
import com.atamanahmet.beamlink.peer.domain.DirectoryTransfer;
import com.atamanahmet.beamlink.peer.domain.FileTransfer;
import com.atamanahmet.beamlink.peer.http.TransferHttpClient;
import com.atamanahmet.beamlink.peer.repository.FileTransferRepository;
import com.atamanahmet.beamlink.common.exception.TransferErrorCodes;
import com.atamanahmet.beamlink.common.exception.TransferProtocolException;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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

    @Autowired
    private TransferSender transferSender;

    @MockitoBean
    private TransferHttpClient transferHttpClient;

    @Autowired
    private TransferManagementService transferManagementService;

    @Autowired
    private TransferExpiryJob expiryJob;

    @Autowired
    private TransferSenderService transferSenderService;

    @MockitoBean
    private DeviceService deviceService;

    @Autowired
    private TransferExpiryService expiryService;

    @Autowired
    private BatchTransferService batchTransferService;

    @Autowired
    private DirectoryTransferService directoryTransferService;

    @MockitoBean
    private GroupTransferAsyncSender groupTransferAsyncSender;

    @MockitoBean
    private TransferSideResolver sideResolver;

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
        fileTransferService.save(dbRow);

        FileTransfer staleActive = FileTransfer.initiate(
                dbRow.getTransferId(),
                dbRow.getSourceDeviceId(),
                dbRow.getTargetDeviceId(),
                dbRow.getFileName(),
                partial.toString(),
                dbRow.getFileSize());
        staleActive.setStatus(TransferStatus.ACTIVE);
        staleActive.setIdleMinutes(24 * 60);

        FileTransferService fts = mock(FileTransferService.class);
        when(fts.findByStatusIn(any())).thenReturn(List.of(staleActive));
        when(fts.expireIfRunning(dbRow.getTransferId()))
                .thenAnswer(inv -> fileTransferService.expireIfRunning(inv.getArgument(0)));

        TransferExpiryStore store = mock(TransferExpiryStore.class);
        when(store.runningHours()).thenReturn(24);
        when(store.pausedHours()).thenReturn(24);
        TransferExpiryJob raceJob = new TransferExpiryJob(
                fts, store, new TransferExpiryService(
                        fts, storageService, chunkReceiverService, batchTransferService,
                        directoryTransferService, transferHttpClient));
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
     * Group send children start PENDING. Sending one must end it COMPLETED.
     */
    @Test
    @SuppressWarnings("unchecked")
    void sendingPendingRowEndsCompleted(@TempDir Path tempDir) throws Exception {
        Path source = Files.write(tempDir.resolve("a.bin"), new byte[] {1});
        FileTransfer row = runningRow(TransferStatus.PENDING, source.toString());
        fileTransferService.save(row);
        when(transferHttpClient.baseUrl(eq("10.0.0.2"), eq(9000))).thenReturn("https://10.0.0.2:9000");
        HttpResponse<String> ack = mock(HttpResponse.class);
        when(ack.statusCode()).thenReturn(200);
        when(ack.body()).thenReturn("{\"confirmedOffset\":1,\"complete\":true}");
        when(transferHttpClient.exchange(any(), eq("10.0.0.2"), eq(9000))).thenReturn(ack);

        transferSender.sendBlocking(row.getTransferId(), "10.0.0.2", 9000);

        FileTransfer after = fileTransferService.findByTransferId(row.getTransferId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(TransferStatus.COMPLETED);
        assertThat(after.getConfirmedOffset()).isEqualTo(1L);
    }

    @ParameterizedTest
    @EnumSource(names = {"CANCELLED", "FAILED", "EXPIRED"})
    void sendingStoppedRowDoesNotContactPeer(TransferStatus stopped, @TempDir Path tempDir)
            throws Exception {
        Path source = Files.write(tempDir.resolve("a.bin"), new byte[] {1});
        FileTransfer row = runningRow(stopped, source.toString());
        fileTransferService.save(row);

        transferSender.sendBlocking(row.getTransferId(), "10.0.0.2", 9000);

        FileTransfer after = fileTransferService.findByTransferId(row.getTransferId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(stopped);
        verifyNoInteractions(transferHttpClient);
    }

    @ParameterizedTest
    @EnumSource(names = {"CANCELLED", "COMPLETED", "EXPIRED", "FAILED"})
    void resumeIfPausedLeavesTerminalRow(TransferStatus terminal) {
        FileTransfer row = runningRow(terminal, null);
        fileTransferService.save(row);

        assertThat(fileTransferService.resumeIfPaused(row.getTransferId())).isEqualTo(0);

        assertThat(fileTransferService.findStatusByTransferId(row.getTransferId()))
                .contains(terminal);
    }

    @Test
    void resumeBatchReactivatesPausedSenderRow() {
        UUID batchId = UUID.randomUUID();
        batchTransferService.create(
                batchId, UUID.randomUUID(), UUID.randomUUID(), "10.0.0.2", 9000, 1, 1L, null);
        BatchTransfer batch = batchTransferService.findById(batchId).orElseThrow();
        batch.setStatus(GroupTransferStatus.PAUSED);
        batchTransferService.save(batch);
        FileTransfer row = pausedBySource();
        row.setBatchTransferId(batchId);
        fileTransferService.save(row);
        when(sideResolver.resolve(any(), any(), any())).thenReturn(PauseOwner.SOURCE);

        transferManagementService.resumeBatch(batchId);

        assertResumed(row.getTransferId());
    }

    @Test
    void resumeDirectoryReactivatesPausedSenderRow() {
        UUID directoryId = UUID.randomUUID();
        directoryTransferService.create(
                directoryId, UUID.randomUUID(), UUID.randomUUID(), "10.0.0.2", 9000,
                "dir", "dir", 1, 1L, List.of(), null);
        DirectoryTransfer directory = directoryTransferService.findById(directoryId).orElseThrow();
        directory.setStatus(GroupTransferStatus.PAUSED);
        directoryTransferService.save(directory);
        FileTransfer row = pausedBySource();
        row.setDirectoryTransferId(directoryId);
        fileTransferService.save(row);
        when(sideResolver.resolve(any(), any(), any())).thenReturn(PauseOwner.SOURCE);

        transferManagementService.resumeDirectory(directoryId);

        assertResumed(row.getTransferId());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void resumeNotifyForGroupFileContinuesTheGroupQueue(boolean directory) {
        UUID groupId = UUID.randomUUID();
        FileTransfer row = pausedBySource();
        row.setTargetIp("10.0.0.2");
        row.setTargetPort(9000);
        if (directory) {
            directoryTransferService.create(
                    groupId, row.getSourceDeviceId(), row.getTargetDeviceId(), "10.0.0.2", 9000,
                    "dir", "dir", 1, 1L, List.of(), null);
            row.setDirectoryTransferId(groupId);
        } else {
            batchTransferService.create(
                    groupId, row.getSourceDeviceId(), row.getTargetDeviceId(), "10.0.0.2", 9000,
                    1, 1L, null);
            row.setBatchTransferId(groupId);
        }
        fileTransferService.save(row);
        when(sideResolver.resolve(any(), any(), any())).thenReturn(PauseOwner.SOURCE);
        clearInvocations(groupTransferAsyncSender);

        transferManagementService.applyResumeNotify(row.getTransferId(), row.getTargetDeviceId());

        verify(groupTransferAsyncSender).sendAsync(argThat(ctx -> ctx.groupId().equals(groupId)));
        assertResumed(row.getTransferId());
    }

    @ParameterizedTest
    @EnumSource(names = {"ACTIVE", "PAUSED", "PENDING"})
    void pauseNotifyPausesUnfinishedRowAndKeepsReason(TransferStatus status) {
        FileTransfer row = runningRow(status, null);
        row.setFailureReason("DISK");
        fileTransferService.save(row);

        transferManagementService.applyPauseNotify(
                row.getTransferId(), PauseOwner.TARGET, null, row.getTargetDeviceId());

        FileTransfer after = fileTransferService.findByTransferId(row.getTransferId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(TransferStatus.PAUSED);
        assertThat(after.getPausedBy()).isEqualTo(PauseOwner.TARGET);
        assertThat(after.getFailureReason()).isEqualTo("DISK");
    }

    @ParameterizedTest
    @EnumSource(names = {"CANCELLED", "COMPLETED", "EXPIRED", "FAILED"})
    void pauseNotifyLeavesFinishedRow(TransferStatus terminal) {
        FileTransfer row = runningRow(terminal, null);
        fileTransferService.save(row);
        clearInvocations(chunkReceiverService);

        transferManagementService.applyPauseNotify(
                row.getTransferId(), PauseOwner.TARGET, "DISK", row.getTargetDeviceId());

        assertThat(fileTransferService.findStatusByTransferId(row.getTransferId()))
                .contains(terminal);
        verify(chunkReceiverService, never()).onReceivePaused(any());
    }

    @ParameterizedTest
    @CsvSource({
            "CANCELLED, SOURCE", "COMPLETED, SOURCE", "EXPIRED, SOURCE", "FAILED, SOURCE",
            "CANCELLED, TARGET", "COMPLETED, TARGET", "EXPIRED, TARGET", "FAILED, TARGET"})
    void resumeNotifyRejectsFinishedRow(TransferStatus terminal, PauseOwner side) {
        FileTransfer row = runningRow(terminal, null);
        row.setBatchTransferId(UUID.randomUUID());
        fileTransferService.save(row);
        when(sideResolver.resolve(any(), any(), any())).thenReturn(side);
        clearInvocations(groupTransferAsyncSender);

        assertThatThrownBy(() -> transferManagementService.applyResumeNotify(
                row.getTransferId(), row.getTargetDeviceId()))
                .isInstanceOfSatisfying(TransferProtocolException.class, e ->
                        assertThat(e.getCode()).isEqualTo(TransferErrorCodes.TRANSFER_NOT_ACTIVE));

        assertThat(fileTransferService.findStatusByTransferId(row.getTransferId()))
                .contains(terminal);
        verifyNoInteractions(groupTransferAsyncSender);
    }

    /**
     * The sender holds its own copy of the row while the chunk is in flight.
     */
    @Test
    @SuppressWarnings("unchecked")
    void cancelDuringPausedAnswerStaysCancelled(@TempDir Path tempDir) throws Exception {
        Path source = Files.write(tempDir.resolve("a.bin"), new byte[] {1});
        FileTransfer row = runningRow(TransferStatus.ACTIVE, source.toString());
        fileTransferService.save(row);
        when(transferHttpClient.baseUrl(eq("10.0.0.2"), eq(9000))).thenReturn("https://10.0.0.2:9000");
        HttpResponse<String> paused = mock(HttpResponse.class);
        when(paused.statusCode()).thenReturn(409);
        when(paused.body()).thenReturn("{\"code\":\"TRANSFER_PAUSED\",\"pausedBy\":\"TARGET\"}");
        when(transferHttpClient.exchange(any(), eq("10.0.0.2"), eq(9000))).thenAnswer(inv -> {
            cancel(row);
            return paused;
        });

        transferSender.sendBlocking(row.getTransferId(), "10.0.0.2", 9000);

        assertCancelled(row);
    }

    @Test
    void cancelDuringPauseStaysCancelled() {
        FileTransfer row = runningRow(TransferStatus.ACTIVE, null);
        fileTransferService.save(row);
        when(sideResolver.resolve(any(), any(), any())).thenAnswer(inv -> {
            cancel(row);
            return PauseOwner.SOURCE;
        });

        assertThatThrownBy(() -> transferManagementService.pauseSingle(row.getTransferId()))
                .isInstanceOfSatisfying(TransferProtocolException.class, e ->
                        assertThat(e.getCode()).isEqualTo(TransferErrorCodes.TRANSFER_NOT_ACTIVE));

        assertCancelled(row);
    }

    @Test
    void cancelDuringGroupPauseStaysCancelled() {
        UUID batchId = UUID.randomUUID();
        batchTransferService.create(
                batchId, UUID.randomUUID(), UUID.randomUUID(), "10.0.0.2", 9000, 2, 2L, null);
        batchTransferService.markActive(batchId);
        List<FileTransfer> rows = List.of(
                runningRow(TransferStatus.ACTIVE, null), runningRow(TransferStatus.ACTIVE, null));
        rows.forEach(row -> {
            row.setBatchTransferId(batchId);
            row.setTargetIp("10.0.0.2");
            row.setTargetPort(9000);
        });
        fileTransferService.saveAll(rows);
        when(sideResolver.resolve(any(), any(), any())).thenReturn(PauseOwner.SOURCE);
        List<UUID> notified = new ArrayList<>();
        doAnswer(inv -> {
            UUID pausedId = inv.getArgument(2);
            notified.add(pausedId);
            rows.stream()
                    .filter(row -> !notified.contains(row.getTransferId()))
                    .forEach(this::cancel);
            return null;
        }).when(transferHttpClient).notifyPauseToPeer(any(), anyInt(), any(), any(), any());

        transferManagementService.pauseBatch(batchId);

        assertThat(rows)
                .extracting(row -> fileTransferService
                        .findStatusByTransferId(row.getTransferId()).orElseThrow())
                .containsExactlyInAnyOrder(TransferStatus.PAUSED, TransferStatus.CANCELLED);
    }

    @Test
    void cancelWhileAskingSenderToResumeStaysCancelled() {
        FileTransfer row = runningRow(TransferStatus.PAUSED, null);
        row.setPausedBy(PauseOwner.TARGET);
        row.setSourceIp("10.0.0.2");
        row.setSourcePort(9000);
        fileTransferService.save(row);
        when(sideResolver.resolve(any(), any(), any())).thenReturn(PauseOwner.TARGET);
        doAnswer(inv -> {
            cancel(row);
            return null;
        }).when(transferHttpClient).requestResumeFromPeer(any(), anyInt(), any());

        assertThatThrownBy(() -> transferManagementService.resumeSingle(row.getTransferId()))
                .isInstanceOfSatisfying(TransferProtocolException.class, e ->
                        assertThat(e.getCode()).isEqualTo(TransferErrorCodes.TRANSFER_NOT_ACTIVE));

        assertCancelled(row);
    }

    @Test
    void cancelDuringRegisterStaysCancelled(@TempDir Path tempDir) throws Exception {
        Path source = Files.write(tempDir.resolve("a.bin"), new byte[] {1});
        InitiateTransferRequest request = new InitiateTransferRequest();
        request.setFilePath(source.toString());
        request.setTargetDeviceId(UUID.randomUUID());
        request.setTargetIp("10.0.0.2");
        request.setTargetPort(9000);
        when(deviceService.getDeviceId()).thenReturn(UUID.randomUUID());
        doAnswer(inv -> {
            fileTransferService.cancelIfRunning(inv.getArgument(1), 0L);
            return null;
        }).when(transferHttpClient).registerTransfer(any(), any(), any(), any(), anyLong());

        UUID transferId = transferSenderService.initiate(request).getTransferId();

        assertThat(fileTransferService.findStatusByTransferId(transferId))
                .contains(TransferStatus.CANCELLED);
        verify(transferHttpClient).notifyCancelToPeer("10.0.0.2", 9000, transferId);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void cancelWhileResumingGroupStaysCancelled(boolean directory) {
        UUID groupId = UUID.randomUUID();
        createGroup(groupId, directory);
        setGroupStatus(groupId, directory, GroupTransferStatus.PAUSED);
        FileTransfer row = runningRow(TransferStatus.PAUSED, null);
        row.setPausedBy(PauseOwner.TARGET);
        row.setSourceIp("10.0.0.2");
        row.setSourcePort(9000);
        if (directory) {
            row.setDirectoryTransferId(groupId);
        } else {
            row.setBatchTransferId(groupId);
        }
        fileTransferService.save(row);
        when(sideResolver.resolve(any(), any(), any())).thenReturn(PauseOwner.TARGET);
        doAnswer(inv -> {
            cancel(row);
            groupService(directory).applyChildStatusRollup(groupId);
            return null;
        }).when(transferHttpClient).requestResumeFromPeer(any(), anyInt(), any());

        if (directory) {
            transferManagementService.resumeDirectory(groupId);
        } else {
            transferManagementService.resumeBatch(groupId);
        }

        assertThat(groupService(directory).getStatus(groupId))
                .isEqualTo(GroupTransferStatus.CANCELLED);
    }

    @ParameterizedTest
    @CsvSource({"false, CANCELLED", "false, COMPLETED", "true, CANCELLED", "true, COMPLETED"})
    void finishedGroupIsNotReopened(boolean directory, GroupTransferStatus finished) {
        UUID groupId = UUID.randomUUID();
        createGroup(groupId, directory);
        setGroupStatus(groupId, directory, finished);

        groupService(directory).markActive(groupId);
        groupService(directory).markFailed(groupId);

        assertThat(groupService(directory).getStatus(groupId)).isEqualTo(finished);
    }

    private void createGroup(UUID groupId, boolean directory) {
        if (directory) {
            directoryTransferService.create(
                    groupId, UUID.randomUUID(), UUID.randomUUID(), "10.0.0.2", 9000,
                    "dir", "dir", 1, 1L, List.of(), null);
        } else {
            batchTransferService.create(
                    groupId, UUID.randomUUID(), UUID.randomUUID(), "10.0.0.2", 9000, 1, 1L, null);
        }
    }

    private void setGroupStatus(UUID groupId, boolean directory, GroupTransferStatus status) {
        if (directory) {
            DirectoryTransfer group = directoryTransferService.findById(groupId).orElseThrow();
            group.setStatus(status);
            directoryTransferService.save(group);
        } else {
            BatchTransfer group = batchTransferService.findById(groupId).orElseThrow();
            group.setStatus(status);
            batchTransferService.save(group);
        }
    }

    private GroupTransferService groupService(boolean directory) {
        return directory ? directoryTransferService : batchTransferService;
    }

    private void cancel(FileTransfer row) {
        fileTransferService.cancelIfRunning(row.getTransferId(), 0L);
    }

    private void assertCancelled(FileTransfer row) {
        assertThat(fileTransferService.findStatusByTransferId(row.getTransferId()))
                .contains(TransferStatus.CANCELLED);
    }

    @ParameterizedTest
    @CsvSource({"PENDING, 1", "ACTIVE, 0"})
    void resumeNotifyOnUnpausedGroupFileStartsQueueOnlyWhenQueued(
            TransferStatus status, int queueStarts) {
        UUID batchId = UUID.randomUUID();
        FileTransfer row = runningRow(status, null);
        row.setTargetIp("10.0.0.2");
        row.setTargetPort(9000);
        row.setBatchTransferId(batchId);
        batchTransferService.create(
                batchId, row.getSourceDeviceId(), row.getTargetDeviceId(), "10.0.0.2", 9000,
                1, 1L, null);
        fileTransferService.save(row);
        when(sideResolver.resolve(any(), any(), any())).thenReturn(PauseOwner.SOURCE);
        clearInvocations(groupTransferAsyncSender);

        transferManagementService.applyResumeNotify(row.getTransferId(), row.getTargetDeviceId());

        verify(groupTransferAsyncSender, times(queueStarts)).sendAsync(any());
        assertThat(fileTransferService.findStatusByTransferId(row.getTransferId()))
                .contains(status);
    }

    @Test
    void idleTimeCountsForUnfinishedRowsAndFinishedFilesOfRunningGroups() {
        UUID batchId = UUID.randomUUID();
        FileTransfer queued = runningRow(TransferStatus.PENDING, null);
        queued.setBatchTransferId(batchId);
        FileTransfer doneInGroup = runningRow(TransferStatus.COMPLETED, null);
        doneInGroup.setBatchTransferId(batchId);
        FileTransfer doneAlone = runningRow(TransferStatus.COMPLETED, null);
        fileTransferService.saveAll(List.of(queued, doneInGroup, doneAlone));

        fileTransferService.addIdleMinutes(15);

        assertThat(idleOf(queued)).isEqualTo(15);
        assertThat(idleOf(doneInGroup)).isEqualTo(15);
        assertThat(idleOf(doneAlone)).isZero();
    }

    @Test
    void progressAndResumeResetIdleTime() {
        FileTransfer moving = runningRow(TransferStatus.ACTIVE, null);
        FileTransfer paused = runningRow(TransferStatus.PAUSED, null);
        fileTransferService.saveAll(List.of(moving, paused));
        fileTransferService.addIdleMinutes(15);

        fileTransferService.updateProgress(moving.getTransferId(), 1L, Instant.now(), 1L);
        fileTransferService.resumeIfPaused(paused.getTransferId());

        assertThat(idleOf(moving)).isZero();
        assertThat(idleOf(paused)).isZero();
    }

    @Test
    void savingAStaleEntityKeepsTheIdleTime() {
        FileTransfer row = runningRow(TransferStatus.ACTIVE, null);
        fileTransferService.save(row);
        FileTransfer stale = fileTransferService.findByTransferId(row.getTransferId()).orElseThrow();
        fileTransferService.addIdleMinutes(15);

        stale.setStatus(TransferStatus.PAUSED);
        fileTransferService.save(stale);

        assertThat(idleOf(row)).isEqualTo(15);
    }

    @Test
    void sweepExpiresDueRowAndTellsTheOtherDevice() {
        FileTransfer row = runningRow(TransferStatus.PAUSED, null);
        row.setTargetIp("10.0.0.2");
        row.setTargetPort(9000);
        row.setIdleMinutes(24 * 60 - 15);
        fileTransferService.save(row);
        clearInvocations(transferHttpClient);

        expiryJob.expireStaleTransfers();

        assertThat(fileTransferService.findStatusByTransferId(row.getTransferId()))
                .contains(TransferStatus.EXPIRED);
        verify(transferHttpClient).notifyExpireToPeer(eq("10.0.0.2"), eq(9000), eq(row.getTransferId()));
    }

    @ParameterizedTest
    @CsvSource({
            "ACTIVE, EXPIRED", "PAUSED, EXPIRED", "PENDING, EXPIRED",
            "COMPLETED, COMPLETED", "CANCELLED, CANCELLED"})
    void expireNotifyEndsOnlyUnfinishedRows(TransferStatus before, TransferStatus after) {
        FileTransfer row = runningRow(before, null);
        fileTransferService.save(row);

        expiryService.applyExpireNotify(row.getTransferId(), row.getTargetDeviceId());

        assertThat(fileTransferService.findStatusByTransferId(row.getTransferId())).contains(after);
    }

    @Test
    void expireNotifyRejectsStranger() {
        FileTransfer row = runningRow(TransferStatus.ACTIVE, null);
        fileTransferService.save(row);

        assertThatThrownBy(() -> expiryService.applyExpireNotify(
                row.getTransferId(), UUID.randomUUID()))
                .isInstanceOf(ForbiddenException.class);

        assertThat(fileTransferService.findStatusByTransferId(row.getTransferId()))
                .contains(TransferStatus.ACTIVE);
    }

    private int idleOf(FileTransfer row) {
        return fileTransferService.findByTransferId(row.getTransferId())
                .orElseThrow()
                .getIdleMinutes();
    }

    private static FileTransfer pausedBySource() {
        FileTransfer row = runningRow(TransferStatus.PAUSED, null);
        row.setPausedBy(PauseOwner.SOURCE);
        return row;
    }

    private void assertResumed(UUID transferId) {
        FileTransfer after = fileTransferService.findByTransferId(transferId).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(TransferStatus.ACTIVE);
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
        return ft;
    }
}
