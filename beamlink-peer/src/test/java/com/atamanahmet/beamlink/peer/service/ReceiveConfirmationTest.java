package com.atamanahmet.beamlink.peer.service;

import com.atamanahmet.beamlink.common.domain.enums.TransferType;
import com.atamanahmet.beamlink.common.dto.IncomingRequest;
import com.atamanahmet.beamlink.common.dto.ReceiveBatchRequest;
import com.atamanahmet.beamlink.peer.controller.TransferInboundController;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;
import com.atamanahmet.beamlink.peer.security.PeerPrincipal;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.times;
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

    @MockitoBean
    private ListedSenderGuard listedSenderGuard;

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

    @Autowired
    private IncomingRequestService incomingRequestService;

    @Autowired
    private TransferInboundController inboundController;

    @MockitoSpyBean
    private SseEmitters sseEmitters;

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

    @Test
    void listShowsOneEntryPerSendUntilItIsAnswered() {
        UUID single = request(5L);
        UUID batch = UUID.randomUUID();
        inboundController.prepareReceiveBatch(batchOf(batch, 3L, 4L), new PeerPrincipal("pub", source));

        assertThat(waiting())
                .extracting(IncomingRequest::id, IncomingRequest::type,
                        IncomingRequest::fileCount, IncomingRequest::totalSize)
                .containsExactly(
                        tuple(single, TransferType.SINGLE, 1, 5L),
                        tuple(batch, TransferType.BATCH, 2, 7L));

        managementService.resumeBatch(batch);
        managementService.cancelSingle(single);

        assertThat(waiting()).isEmpty();
    }

    @Test
    void screensAreToldWhenARequestArrivesAndWhenTheSenderCancels() {
        UUID batch = UUID.randomUUID();
        ReceiveBatchRequest offer = batchOf(batch, 3L);

        inboundController.prepareReceiveBatch(offer, new PeerPrincipal("pub", source));
        verify(sseEmitters).broadcast(IncomingRequestService.CHANGED_EVENT, Map.of());

        inboundController.cancelNotify(offer.getFiles().get(0).getTransferId(), new PeerPrincipal("pub", source));
        verify(sseEmitters, times(2)).broadcast(IncomingRequestService.CHANGED_EVENT, Map.of());
        assertThat(waiting()).isEmpty();
    }

    private List<IncomingRequest> waiting() {
        return incomingRequestService.list().stream()
                .filter(entry -> entry.sourceDeviceId().equals(source))
                .toList();
    }

    private ReceiveBatchRequest batchOf(UUID batchId, long... sizes) {
        List<ReceiveBatchRequest.FileEntry> files = new ArrayList<>();
        for (long size : sizes) {
            ReceiveBatchRequest.FileEntry file = new ReceiveBatchRequest.FileEntry();
            file.setTransferId(UUID.randomUUID());
            file.setFileName("part-" + files.size() + ".bin");
            file.setFileSize(size);
            files.add(file);
        }
        ReceiveBatchRequest offer = new ReceiveBatchRequest();
        offer.setBatchTransferId(batchId);
        offer.setDispatchId(UUID.randomUUID());
        offer.setSourceDeviceId(source);
        offer.setSourceIp("10.0.0.5");
        offer.setSourcePort(9443);
        offer.setTotalFiles(files.size());
        offer.setTotalSize(Arrays.stream(sizes).sum());
        offer.setFiles(files);
        return offer;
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
