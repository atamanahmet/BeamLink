package com.atamanahmet.beamlink.peer.service;

import com.atamanahmet.beamlink.common.domain.enums.PauseOwner;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.common.exception.TransferProtocolException;
import com.atamanahmet.beamlink.common.util.FileChecksum;
import com.atamanahmet.beamlink.peer.config.NexusMdnsDiscovery;
import com.atamanahmet.beamlink.peer.domain.FileTransfer;
import com.atamanahmet.beamlink.peer.dto.ReceiveDirectoryRequest;
import com.atamanahmet.beamlink.peer.http.TransferHttpClient;
import java.io.ByteArrayInputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@SpringBootTest
class ReceiveConfirmationTest {

    private static final Path runtimeDir;
    private static final Path dbFile;

    static {
        try {
            runtimeDir = Files.createTempDirectory("beamlink-peer-confirmation-");
            Files.createDirectories(runtimeDir.resolve("data/database"));
            Files.createDirectories(runtimeDir.resolve("data/uploads"));
            Files.createDirectories(runtimeDir.resolve("logs"));
            dbFile = runtimeDir.resolve("data/database/peer-confirmation.db");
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
        registry.add("PEER_UI_SECRET", () -> "test-ui-secret-for-confirmation");
        registry.add("peer.tls.port", () -> 19097);
    }

    @Autowired
    private ChunkReceiverService chunkReceiverService;

    @Autowired
    private TransferManagementService managementService;

    @Autowired
    private FileTransferService fileTransferService;

    @Autowired
    private StorageService storageService;

    @Autowired
    private ReceiveConfirmationStore confirmationStore;

    private final UUID source = UUID.randomUUID();

    @BeforeEach
    void askBeforeReceiving() {
        confirmationStore.setRequired(true);
    }

    @Test
    void waitingRequestCreatesNoFileAndTakesNoBytes() {
        UUID id = request(5L);

        assertThat(row(id).getStatus()).isEqualTo(TransferStatus.PAUSED);
        assertThat(row(id).getFailureReason()).isEqualTo("AWAITING_CONFIRMATION");
        assertThat(partial(id)).doesNotExist();
        assertThatThrownBy(() -> chunkReceiverService.receiveChunk(
                id, 0L, 1L, new ByteArrayInputStream(new byte[] {1}),
                FileChecksum.sha256Hex(new byte[] {1}), source))
                .isInstanceOf(TransferProtocolException.class);
    }

    @Test
    void acceptCreatesTheFileAndTellsTheSender() {
        UUID id = request(5L);

        managementService.resumeSingle(id);

        assertThat(partial(id)).hasSize(5L);
        assertThat(row(id).getStatus()).isEqualTo(TransferStatus.ACTIVE);
        assertThat(row(id).getFailureReason()).isNull();
        verify(transferHttpClient).requestResumeFromPeer(any(), anyInt(), eq(id));
    }

    @Test
    void declineCancelsAndTellsTheSender() {
        UUID id = request(5L);

        managementService.cancelSingle(id);

        assertThat(row(id).getStatus()).isEqualTo(TransferStatus.CANCELLED);
        assertThat(partial(id)).doesNotExist();
        verify(transferHttpClient).notifyCancelToPeer(any(), anyInt(), eq(id));
    }

    @Test
    void senderCannotAcceptForTheReceiver() {
        UUID id = request(5L);

        managementService.applyPauseNotify(id, PauseOwner.SOURCE, "OTHER", source);

        assertThatThrownBy(() -> managementService.applyResumeNotify(id, source))
                .isInstanceOf(TransferProtocolException.class);
        assertThat(row(id).getStatus()).isEqualTo(TransferStatus.PAUSED);
        assertThat(partial(id)).doesNotExist();
    }

    @Test
    void acceptingAFolderCreatesItsFoldersAndFinishesEmptyFiles() {
        UUID folderId = UUID.randomUUID();
        UUID big = UUID.randomUUID();
        UUID empty = UUID.randomUUID();
        ReceiveDirectoryRequest request = new ReceiveDirectoryRequest();
        request.setDirectoryTransferId(folderId);
        request.setDispatchId(UUID.randomUUID());
        request.setSourceDeviceId(source);
        request.setSourceIp("10.0.0.5");
        request.setSourcePort(9443);
        request.setDirectoryName("offer-" + folderId);
        request.setTotalFiles(2);
        request.setTotalSize(5);
        request.setEmptyDirectories(List.of("hollow"));
        request.setFiles(List.of(entry(big, "big.bin", 5L), entry(empty, "empty.bin", 0L)));
        chunkReceiverService.prepareReceiveDirectory(request, source);
        Path root = storageService.getUploadsDir().resolve("offer-" + folderId);

        assertThat(root.resolve("hollow")).doesNotExist();
        assertThat(row(empty).getStatus()).isEqualTo(TransferStatus.PAUSED);

        managementService.resumeDirectory(folderId);

        assertThat(root.resolve("hollow")).isDirectory();
        assertThat(root.resolve("empty.bin")).exists();
        assertThat(row(empty).getStatus()).isEqualTo(TransferStatus.COMPLETED);
        assertThat(partial(big)).hasSize(5L);
    }

    private UUID request(long size) {
        UUID id = UUID.randomUUID();
        FileTransfer offer = FileTransfer.initiate(id, source, null, "offer.bin", null, size);
        offer.setSourceIp("10.0.0.5");
        offer.setSourcePort(9443);
        offer.setStatus(TransferStatus.ACTIVE);
        chunkReceiverService.prepareReceive(offer, source);
        return id;
    }

    private static ReceiveDirectoryRequest.FileEntry entry(UUID id, String name, long size) {
        ReceiveDirectoryRequest.FileEntry entry = new ReceiveDirectoryRequest.FileEntry();
        entry.setTransferId(id);
        entry.setFileName(name);
        entry.setRelativePath(name);
        entry.setFileSize(size);
        return entry;
    }

    private FileTransfer row(UUID id) {
        return fileTransferService.findByTransferId(id).orElseThrow();
    }

    private Path partial(UUID id) {
        return storageService.storedPartialPath(row(id));
    }
}
