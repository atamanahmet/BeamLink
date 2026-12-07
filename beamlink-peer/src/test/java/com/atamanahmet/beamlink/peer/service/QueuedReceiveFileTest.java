package com.atamanahmet.beamlink.peer.service;

import com.atamanahmet.beamlink.common.domain.enums.GroupTransferStatus;
import com.atamanahmet.beamlink.common.domain.enums.PauseOwner;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.common.dto.ReceiveBatchRequest;
import com.atamanahmet.beamlink.common.exception.InvalidRequestException;
import com.atamanahmet.beamlink.common.service.ReceiveStallTracker;
import com.atamanahmet.beamlink.common.util.FileChecksum;
import com.atamanahmet.beamlink.peer.domain.FileTransfer;
import com.atamanahmet.beamlink.peer.dto.ReceiveDirectoryRequest;
import com.atamanahmet.beamlink.peer.http.TransferHttpClient;
import com.atamanahmet.beamlink.peer.config.NexusMdnsDiscovery;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@SpringBootTest
class QueuedReceiveFileTest {

    private static final Path runtimeDir;
    private static final Path dbFile;
    private static final UUID SOURCE = UUID.randomUUID();

    static {
        try {
            runtimeDir = Files.createTempDirectory("beamlink-peer-queued-receive-");
            Files.createDirectories(runtimeDir.resolve("data/database"));
            Files.createDirectories(runtimeDir.resolve("data/uploads"));
            Files.createDirectories(runtimeDir.resolve("logs"));
            dbFile = runtimeDir.resolve("data/database/peer-queued-receive.db");
            System.setProperty("beamlink.runtime.dir", runtimeDir.toAbsolutePath().toString());
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @MockitoBean
    private NetworkRegistrationService networkRegistrationService;

    @MockitoBean
    private NexusMdnsDiscovery mdnsDiscovery;

    @MockitoBean
    private TransferHttpClient transferHttpClient;

    @DynamicPropertySource
    static void sqliteProps(DynamicPropertyRegistry registry) {
        registry.add("beamlink.runtime.dir", () -> runtimeDir.toAbsolutePath().toString());
        registry.add(
                "spring.datasource.url",
                () -> "jdbc:sqlite:" + dbFile.toAbsolutePath()
                        + "?journal_mode=WAL&busy_timeout=3000&foreign_keys=on");
        registry.add("PEER_UI_SECRET", () -> "test-ui-secret-for-queued-receive");
        registry.add("peer.tls.port", () -> 19098);
    }

    @Autowired
    private FileTransferService fileTransferService;

    @Autowired
    private ChunkReceiverService chunkReceiverService;

    @Autowired
    private TransferManagementService managementService;

    @Autowired
    private ReceiveStallTracker receiveStallTracker;

    @Autowired
    private BatchTransferService batchTransferService;

    @Autowired
    private DirectoryTransferService directoryTransferService;

    @MockitoBean
    private GroupTransferAsyncSender groupTransferAsyncSender;

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldKeepGroupFilesQueuedAndUntrackedUntilData(boolean directory) {
        List<UUID> files = prepare(directory, 2L, 2L).files();

        assertThat(files).allSatisfy(id -> {
            assertThat(statusOf(id)).isEqualTo(TransferStatus.PENDING);
            assertThat(receiveStallTracker.getLastTouch(id)).isNull();
        });
    }

    @Test
    void shouldActivateQueuedFileOnFirstChunk() {
        List<UUID> files = prepare(false, 2L, 2L).files();

        sendByte(files.get(0));

        assertThat(statusOf(files.get(0))).isEqualTo(TransferStatus.ACTIVE);
        assertThat(receiveStallTracker.getLastTouch(files.get(0))).isNotNull();
        assertThat(statusOf(files.get(1))).isEqualTo(TransferStatus.PENDING);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldCompleteEmptyGroupFileAtRegistration(boolean directory) {
        List<UUID> files = prepare(directory, 0L).files();

        assertThat(statusOf(files.get(0))).isEqualTo(TransferStatus.COMPLETED);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldPauseQueuedFilesAndQueueThemAgainOnResume(boolean directory) {
        Group group = prepare(directory, 2L, 2L);
        UUID started = group.files().get(0);
        UUID queued = group.files().get(1);
        sendByte(started);

        pause(group.id(), directory);

        assertThat(statusOf(started)).isEqualTo(TransferStatus.PAUSED);
        assertThat(statusOf(queued)).isEqualTo(TransferStatus.PAUSED);
        verify(transferHttpClient).notifyPauseToPeer(
                "10.0.0.5", 9443, started, PauseOwner.TARGET, null);

        managementService.applyResumeNotify(started, SOURCE);
        managementService.applyResumeNotify(queued, SOURCE);

        assertThat(statusOf(started)).isEqualTo(TransferStatus.ACTIVE);
        assertThat(statusOf(queued)).isEqualTo(TransferStatus.PENDING);
        assertThat(receiveStallTracker.getLastTouch(queued)).isNull();
    }

    @Test
    void shouldRejectGroupWithoutSourceAddressAndStoreNothing() {
        ReceiveBatchRequest request = new ReceiveBatchRequest();
        request.setBatchTransferId(UUID.randomUUID());
        request.setSourceDeviceId(SOURCE);
        ReceiveBatchRequest.FileEntry entry = new ReceiveBatchRequest.FileEntry();
        entry.setTransferId(UUID.randomUUID());
        entry.setFileName("no-address.bin");
        entry.setFileSize(1L);
        request.setFiles(List.of(entry));

        assertThatThrownBy(() -> chunkReceiverService.prepareReceiveBatch(request, SOURCE))
                .isInstanceOf(InvalidRequestException.class);
        assertThat(fileTransferService.findByTransferId(entry.getTransferId())).isEmpty();
    }

    @Test
    void shouldRejectSingleFileWithoutSourceAddressAndStoreNothing() {
        FileTransfer transfer = FileTransfer.initiate(
                UUID.randomUUID(), SOURCE, null, "single.bin", null, 1L);

        assertThatThrownBy(() -> chunkReceiverService.prepareReceive(transfer, SOURCE))
                .isInstanceOf(InvalidRequestException.class);
        assertThat(fileTransferService.findByTransferId(transfer.getTransferId())).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldAskSenderAndStartNoLocalLoopWhenReceiverResumesGroup(boolean directory) {
        Group group = prepare(directory, 2L, 2L);
        sendByte(group.files().get(0));
        pause(group.id(), directory);

        resume(group.id(), directory);

        verify(transferHttpClient).requestResumeFromPeer(any(), anyInt(), eq(group.files().get(0)));
        verify(transferHttpClient).requestResumeFromPeer(any(), anyInt(), eq(group.files().get(1)));
        assertThat(statusOf(group.files().get(0))).isEqualTo(TransferStatus.ACTIVE);
        assertThat(statusOf(group.files().get(1))).isEqualTo(TransferStatus.PENDING);
        assertThat(groupStatus(group.id(), directory)).isEqualTo(GroupTransferStatus.ACTIVE);
        verifyNoInteractions(groupTransferAsyncSender);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldStayPausedWhenSenderIsUnreachable(boolean directory) {
        Group group = prepare(directory, 2L, 2L);
        sendByte(group.files().get(0));
        pause(group.id(), directory);
        doThrow(new IllegalStateException("unreachable"))
                .when(transferHttpClient).requestResumeFromPeer(any(), anyInt(), any());

        assertThatThrownBy(() -> resume(group.id(), directory))
                .isInstanceOf(IllegalStateException.class);

        assertThat(group.files()).allSatisfy(
                id -> assertThat(statusOf(id)).isEqualTo(TransferStatus.PAUSED));
        assertThat(groupStatus(group.id(), directory)).isEqualTo(GroupTransferStatus.PAUSED);
    }

    private void pause(UUID groupId, boolean directory) {
        if (directory) {
            managementService.pauseDirectory(groupId);
        } else {
            managementService.pauseBatch(groupId);
        }
    }

    private void resume(UUID groupId, boolean directory) {
        if (directory) {
            managementService.resumeDirectory(groupId);
        } else {
            managementService.resumeBatch(groupId);
        }
    }

    private GroupTransferStatus groupStatus(UUID groupId, boolean directory) {
        return directory
                ? directoryTransferService.getStatus(groupId)
                : batchTransferService.getStatus(groupId);
    }

    private void sendByte(UUID transferId) {
        byte[] data = {1};
        chunkReceiverService.receiveChunk(
                transferId, 0L, 1L, new ByteArrayInputStream(data),
                FileChecksum.sha256Hex(data), SOURCE);
    }

    /**
     * Registers a receive group with one file per size.
     */
    private Group prepare(boolean directory, long... sizes) {
        UUID groupId = UUID.randomUUID();
        List<UUID> ids = Arrays.stream(sizes).mapToObj(size -> UUID.randomUUID()).toList();
        if (directory) {
            ReceiveDirectoryRequest request = new ReceiveDirectoryRequest();
            request.setDirectoryTransferId(groupId);
            request.setSourceIp("10.0.0.5");
            request.setSourcePort(9443);
            request.setSourceDeviceId(SOURCE);
            request.setDirectoryName("dir-" + groupId);
            request.setTotalFiles(sizes.length);
            request.setFiles(IntStream.range(0, sizes.length).mapToObj(i -> {
                ReceiveDirectoryRequest.FileEntry entry = new ReceiveDirectoryRequest.FileEntry();
                entry.setTransferId(ids.get(i));
                entry.setFileName(ids.get(i) + ".bin");
                entry.setRelativePath(ids.get(i) + ".bin");
                entry.setFileSize(sizes[i]);
                return entry;
            }).toList());
            chunkReceiverService.prepareReceiveDirectory(request, SOURCE);
        } else {
            ReceiveBatchRequest request = new ReceiveBatchRequest();
            request.setBatchTransferId(groupId);
            request.setSourceIp("10.0.0.5");
            request.setSourcePort(9443);
            request.setSourceDeviceId(SOURCE);
            request.setTotalFiles(sizes.length);
            request.setFiles(IntStream.range(0, sizes.length).mapToObj(i -> {
                ReceiveBatchRequest.FileEntry entry = new ReceiveBatchRequest.FileEntry();
                entry.setTransferId(ids.get(i));
                entry.setFileName(ids.get(i) + ".bin");
                entry.setFileSize(sizes[i]);
                return entry;
            }).toList());
            chunkReceiverService.prepareReceiveBatch(request, SOURCE);
        }
        return new Group(groupId, ids);
    }

    private TransferStatus statusOf(UUID transferId) {
        return fileTransferService.findByTransferId(transferId).orElseThrow().getStatus();
    }

    private record Group(UUID id, List<UUID> files) {}
}
