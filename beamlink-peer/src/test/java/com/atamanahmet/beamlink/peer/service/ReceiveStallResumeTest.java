package com.atamanahmet.beamlink.peer.service;

import com.atamanahmet.beamlink.common.domain.enums.PauseOwner;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.common.exception.TransferProtocolException;
import com.atamanahmet.beamlink.common.util.FileChecksum;
import com.atamanahmet.beamlink.peer.config.NexusMdnsDiscovery;
import com.atamanahmet.beamlink.peer.domain.FileTransfer;
import com.atamanahmet.beamlink.peer.http.TransferHttpClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@SpringBootTest
class ReceiveStallResumeTest {

    private static final Path runtimeDir;
    private static final Path dbFile;

    static {
        try {
            runtimeDir = Files.createTempDirectory("beamlink-peer-stall-");
            Files.createDirectories(runtimeDir.resolve("data/database"));
            Files.createDirectories(runtimeDir.resolve("data/uploads"));
            Files.createDirectories(runtimeDir.resolve("logs"));
            dbFile = runtimeDir.resolve("data/database/peer-stall.db");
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
        registry.add("PEER_UI_SECRET", () -> "test-ui-secret-for-stall");
        registry.add("peer.tls.port", () -> 19098);
    }

    @Autowired
    private ChunkReceiverService chunkReceiverService;

    @Autowired
    private TransferManagementService managementService;

    @Autowired
    private ReceiveStallResumeJob resumeJob;

    @Autowired
    private FileTransferService fileTransferService;

    private final UUID source = UUID.randomUUID();

    @Test
    void stalledReceiveIsResumedAndTheMarkLeavesWithTheFirstData() {
        UUID id = receiving(2L);

        managementService.pauseStalled(id);

        assertThat(row(id).getStatus()).isEqualTo(TransferStatus.PAUSED);
        assertThat(row(id).getStalledAt()).isNotNull();
        verify(transferHttpClient).notifyPauseToPeer(
                any(), anyInt(), eq(id), eq(PauseOwner.TARGET), eq("STALLED"));
        assertThatThrownBy(() -> send(id))
                .isInstanceOfSatisfying(TransferProtocolException.class,
                        e -> assertThat(e.getPauseReason()).isEqualTo("STALLED"));

        resumeJob.retryStalled();

        verify(transferHttpClient).requestResumeFromPeer(any(), anyInt(), eq(id));
        assertThat(row(id).getStatus()).isEqualTo(TransferStatus.ACTIVE);
        assertThat(row(id).getStalledAt()).isNotNull();

        send(id);

        assertThat(row(id).getStalledAt()).isNull();
    }

    @Test
    void aPauseByTheUserIsNotResumedOnItsOwn() {
        UUID id = receiving(2L);
        managementService.pauseStalled(id);
        managementService.resumeSingle(id);
        managementService.pauseSingle(id);

        resumeJob.retryStalled();

        assertThat(row(id).getStatus()).isEqualTo(TransferStatus.PAUSED);
        assertThat(row(id).getStalledAt()).isNull();
    }

    private UUID receiving(long size) {
        UUID id = UUID.randomUUID();
        FileTransfer offer = FileTransfer.initiate(id, source, null, "offer.bin", null, size);
        offer.setSourceIp("10.0.0.5");
        offer.setSourcePort(9443);
        offer.setStatus(TransferStatus.ACTIVE);
        chunkReceiverService.prepareReceive(offer, source);
        return id;
    }

    private void send(UUID id) {
        chunkReceiverService.receiveChunk(
                id, 0L, 1L, new ByteArrayInputStream(new byte[] {1}),
                FileChecksum.sha256Hex(new byte[] {1}), source);
    }

    private FileTransfer row(UUID id) {
        return fileTransferService.findByTransferId(id).orElseThrow();
    }
}
