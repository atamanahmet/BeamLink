package com.atamanahmet.beamlink.peer.service;

import com.atamanahmet.beamlink.common.exception.TransferProtocolException;
import com.atamanahmet.beamlink.common.util.FileChecksum;
import java.io.ByteArrayInputStream;
import com.atamanahmet.beamlink.peer.dto.ReceiveDirectoryRequest;
import com.atamanahmet.beamlink.common.domain.enums.GroupTransferStatus;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.common.service.ReceiveFileChannels;
import com.atamanahmet.beamlink.peer.config.NexusMdnsDiscovery;
import com.atamanahmet.beamlink.peer.domain.FileTransfer;
import com.atamanahmet.beamlink.peer.http.TransferHttpClient;
import com.atamanahmet.beamlink.peer.repository.FileTransferRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@SpringBootTest
class ReceiveCancelCleanupTest {

    private static final Path runtimeDir;
    private static final Path dbFile;
    private static final String SOURCE_IP = "10.0.0.5";
    private static final int SOURCE_PORT = 9443;

    static {
        try {
            runtimeDir = Files.createTempDirectory("beamlink-peer-cancel-cleanup-");
            Files.createDirectories(runtimeDir.resolve("data/database"));
            Files.createDirectories(runtimeDir.resolve("data/uploads"));
            Files.createDirectories(runtimeDir.resolve("logs"));
            dbFile = runtimeDir.resolve("data/database/peer-cancel-cleanup.db");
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

    @MockitoSpyBean
    private ReceiveFileChannels receiveFileChannels;

    @DynamicPropertySource
    static void sqliteProps(DynamicPropertyRegistry registry) {
        registry.add("beamlink.runtime.dir", () -> runtimeDir.toAbsolutePath().toString());
        registry.add(
                "spring.datasource.url",
                () -> "jdbc:sqlite:" + dbFile.toAbsolutePath()
                        + "?journal_mode=WAL&busy_timeout=3000&foreign_keys=on");
        registry.add("PEER_UI_SECRET", () -> "test-ui-secret-for-cancel-cleanup");
        registry.add("peer.tls.port", () -> 19092);
    }

    @Autowired
    private FileTransferService fileTransferService;

    @Autowired
    private FileTransferRepository fileTransferRepository;

    @Autowired
    private StorageService storageService;

    @Autowired
    private ChunkReceiverService chunkReceiverService;

    @Autowired
    private TransferManagementService managementService;

    @Autowired
    private BatchTransferService batchTransferService;

    @Autowired
    private DirectoryTransferService directoryTransferService;

    @BeforeEach
    void cleanRows() {
        fileTransferRepository.deleteAll();
        clearInvocations(receiveFileChannels, transferHttpClient);
    }

    @ParameterizedTest
    @EnumSource(names = {"ACTIVE", "PAUSED"})
    void localCancelOfRunningReceiveDeletesPartialAndClosesChannel(TransferStatus status)
            throws Exception {
        FileTransfer row = receiveRow(status, "local-" + status);

        managementService.cancelSingle(row.getTransferId());

        assertCancelledAndCleaned(row);
        verify(transferHttpClient).notifyCancelToPeer(SOURCE_IP, SOURCE_PORT, row.getTransferId());
    }

    @ParameterizedTest
    @EnumSource(names = {"ACTIVE", "PAUSED"})
    void remoteCancelOfRunningReceiveDeletesPartialAndClosesChannel(TransferStatus status)
            throws Exception {
        FileTransfer row = receiveRow(status, "remote-" + status);

        chunkReceiverService.cancelReceive(row.getTransferId(), row.getSourceDeviceId());

        assertCancelledAndCleaned(row);
    }

    @Test
    void localCancelOfCompletedReceiveLeavesEverything() throws Exception {
        FileTransfer row = receiveRow(TransferStatus.COMPLETED, "local-completed");

        managementService.cancelSingle(row.getTransferId());

        assertUntouched(row, TransferStatus.COMPLETED);
    }

    @Test
    void remoteCancelOfCompletedReceiveLeavesEverything() throws Exception {
        FileTransfer row = receiveRow(TransferStatus.COMPLETED, "remote-completed");

        chunkReceiverService.cancelReceive(row.getTransferId(), row.getSourceDeviceId());

        assertUntouched(row, TransferStatus.COMPLETED);
    }

    /**
     * Source file sits in the partial dir, so only the side check keeps it.
     */
    @Test
    void localCancelOfSendRowKeepsSourceFile() throws Exception {
        Path source = storageService.getPartialDir().resolve("send-source.bin");
        Files.writeString(source, "source-keep", StandardCharsets.UTF_8);
        FileTransfer row = FileTransfer.initiate(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "send-source.bin", source.toString(), 11L);
        row.setStatus(TransferStatus.ACTIVE);
        row.setTargetIp("10.0.0.9");
        row.setTargetPort(9443);
        fileTransferService.save(row);

        managementService.cancelSingle(row.getTransferId());

        assertThat(statusOf(row)).isEqualTo(TransferStatus.CANCELLED);
        assertThat(source).exists();
        assertThat(Files.readString(source)).isEqualTo("source-keep");
        verify(receiveFileChannels, never()).close(any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void groupCancelCleansRunningReceivesAndNotifiesOnlyThoseAfterwards(boolean directory)
            throws Exception {
        UUID groupId = newGroup(directory);
        FileTransfer active = child(receiveRow(TransferStatus.ACTIVE, "g-a-" + directory), groupId, directory);
        FileTransfer paused = child(receiveRow(TransferStatus.PAUSED, "g-p-" + directory), groupId, directory);
        FileTransfer done = child(receiveRow(TransferStatus.COMPLETED, "g-c-" + directory), groupId, directory);
        List<TransferStatus> seenAtNotify = new ArrayList<>();
        doAnswer(invocation -> {
            seenAtNotify.add(statusOf(active));
            seenAtNotify.add(statusOf(paused));
            return null;
        }).when(transferHttpClient).notifyCancelToPeer(any(), anyInt(), any());

        cancelGroup(groupId, directory);

        assertCancelledAndCleaned(active);
        assertCancelledAndCleaned(paused);
        assertUntouched(done, TransferStatus.COMPLETED);
        verify(transferHttpClient).notifyCancelToPeer(any(), anyInt(), eq(active.getTransferId()));
        verify(transferHttpClient).notifyCancelToPeer(any(), anyInt(), eq(paused.getTransferId()));
        verify(transferHttpClient, never()).notifyCancelToPeer(any(), anyInt(), eq(done.getTransferId()));
        assertThat(seenAtNotify).containsOnly(TransferStatus.CANCELLED);
        assertThat(groupStatus(groupId, directory)).isEqualTo(GroupTransferStatus.PARTIAL);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void groupCancelStopsQueuedSendRows(boolean directory) {
        UUID groupId = newGroup(directory);
        FileTransfer queued = FileTransfer.initiate(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "q.bin", "q.bin", 1L);
        queued.setTargetIp("10.0.0.9");
        queued.setTargetPort(9443);
        child(queued, groupId, directory);

        cancelGroup(groupId, directory);

        assertThat(statusOf(queued)).isEqualTo(TransferStatus.CANCELLED);
        assertThat(groupStatus(groupId, directory)).isEqualTo(GroupTransferStatus.CANCELLED);
    }

    private UUID newGroup(boolean directory) {
        UUID groupId = UUID.randomUUID();
        if (directory) {
            directoryTransferService.create(
                    groupId, UUID.randomUUID(), UUID.randomUUID(), "10.0.0.9", 9443,
                    "dir", "dir", 3, 3L, List.of(), null);
        } else {
            batchTransferService.create(
                    groupId, UUID.randomUUID(), UUID.randomUUID(), "10.0.0.9", 9443, 3, 3L, null);
        }
        return groupId;
    }

    private FileTransfer child(FileTransfer row, UUID groupId, boolean directory) {
        if (directory) {
            row.setDirectoryTransferId(groupId);
        } else {
            row.setBatchTransferId(groupId);
        }
        return fileTransferService.save(row);
    }

    private void cancelGroup(UUID groupId, boolean directory) {
        if (directory) {
            managementService.cancelDirectory(groupId);
        } else {
            managementService.cancelBatch(groupId);
        }
    }

    private GroupTransferStatus groupStatus(UUID groupId, boolean directory) {
        return directory
                ? directoryTransferService.getStatus(groupId)
                : batchTransferService.getStatus(groupId);
    }

    @Test
    void folderFilesWithTheSameNameArriveIntact() throws IOException {
        UUID source = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        ReceiveDirectoryRequest request = new ReceiveDirectoryRequest();
        request.setDirectoryTransferId(UUID.randomUUID());
        request.setDispatchId(UUID.randomUUID());
        request.setSourceDeviceId(source);
        request.setSourceIp(SOURCE_IP);
        request.setSourcePort(SOURCE_PORT);
        request.setDirectoryName("twins-" + first);
        request.setTotalFiles(2);
        request.setTotalSize(10);
        request.setFiles(List.of(entry(first, "a/readme.txt"), entry(second, "b/readme.txt")));

        chunkReceiverService.prepareReceiveDirectory(request, source);
        sendWholeFile(first, "aaaaa", source);
        sendWholeFile(second, "bbbbb", source);

        Path root = storageService.getUploadsDir().resolve("twins-" + first);
        assertThat(root.resolve("a/readme.txt")).hasContent("aaaaa");
        assertThat(root.resolve("b/readme.txt")).hasContent("bbbbb");
    }

    @Test
    void registeringAnExistingTransferIdIsRefused() throws IOException {
        FileTransfer existing = receiveRow(TransferStatus.COMPLETED, "taken-" + UUID.randomUUID());
        UUID stranger = UUID.randomUUID();
        FileTransfer incoming = FileTransfer.initiate(
                existing.getTransferId(), stranger, null, "other.bin", null, 5L);
        incoming.setSourceIp("10.0.0.9");
        incoming.setSourcePort(9443);

        assertThatThrownBy(() -> chunkReceiverService.prepareReceive(incoming, stranger))
                .isInstanceOf(TransferProtocolException.class);

        assertThat(fileTransferRepository.findByTransferId(existing.getTransferId()))
                .get()
                .extracting(FileTransfer::getSourceDeviceId)
                .isEqualTo(existing.getSourceDeviceId());
    }

    @Test
    void registeringAnExistingFolderIdIsRefused() {
        UUID source = UUID.randomUUID();
        UUID folderId = UUID.randomUUID();
        chunkReceiverService.prepareReceiveDirectory(
                folder(folderId, source, UUID.randomUUID()), source);
        UUID stranger = UUID.randomUUID();
        UUID strangerFile = UUID.randomUUID();

        assertThatThrownBy(() -> chunkReceiverService.prepareReceiveDirectory(
                folder(folderId, stranger, strangerFile), stranger))
                .isInstanceOf(TransferProtocolException.class);

        assertThat(fileTransferRepository.findByTransferId(strangerFile)).isEmpty();
    }

    private static ReceiveDirectoryRequest folder(UUID folderId, UUID source, UUID fileId) {
        ReceiveDirectoryRequest request = new ReceiveDirectoryRequest();
        request.setDirectoryTransferId(folderId);
        request.setDispatchId(UUID.randomUUID());
        request.setSourceDeviceId(source);
        request.setSourceIp("10.0.0.5");
        request.setSourcePort(9443);
        request.setDirectoryName("folder-" + fileId);
        request.setTotalFiles(1);
        request.setTotalSize(5);
        request.setFiles(List.of(entry(fileId, "readme.txt")));
        return request;
    }

    private static ReceiveDirectoryRequest.FileEntry entry(UUID id, String relativePath) {
        ReceiveDirectoryRequest.FileEntry entry = new ReceiveDirectoryRequest.FileEntry();
        entry.setTransferId(id);
        entry.setFileName("readme.txt");
        entry.setRelativePath(relativePath);
        entry.setFileSize(5L);
        return entry;
    }

    private void sendWholeFile(UUID id, String text, UUID source) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        chunkReceiverService.receiveChunk(
                id, 0L, bytes.length, new ByteArrayInputStream(bytes), FileChecksum.sha256Hex(bytes), source);
    }

    /**
     * Saves a receive row with a partial file inside the partial dir.
     */
    private FileTransfer receiveRow(TransferStatus status, String name) throws IOException {
        Path partial = storageService.getPartialDir().resolve(name + ".part");
        Files.writeString(partial, "partial-bytes", StandardCharsets.UTF_8);
        FileTransfer row = FileTransfer.initiate(
                UUID.randomUUID(), UUID.randomUUID(), null, name + ".bin", partial.toString(), 100L);
        row.setStatus(status);
        row.setSourceIp(SOURCE_IP);
        row.setSourcePort(SOURCE_PORT);
        return fileTransferService.save(row);
    }

    private void assertCancelledAndCleaned(FileTransfer row) {
        assertThat(statusOf(row)).isEqualTo(TransferStatus.CANCELLED);
        assertThat(Path.of(row.getFilePath())).doesNotExist();
        verify(receiveFileChannels).close(row.getTransferId());
    }

    private void assertUntouched(FileTransfer row, TransferStatus expected) throws IOException {
        assertThat(statusOf(row)).isEqualTo(expected);
        assertThat(Path.of(row.getFilePath())).exists();
        assertThat(Files.readString(Path.of(row.getFilePath()))).isEqualTo("partial-bytes");
        verify(receiveFileChannels, never()).close(row.getTransferId());
    }

    private TransferStatus statusOf(FileTransfer row) {
        return fileTransferService.findByTransferId(row.getTransferId()).orElseThrow().getStatus();
    }
}
