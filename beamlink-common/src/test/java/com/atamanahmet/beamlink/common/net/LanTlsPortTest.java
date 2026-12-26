package com.atamanahmet.beamlink.common.net;

import com.atamanahmet.beamlink.common.exception.LanTlsPortException;
import com.atamanahmet.beamlink.common.net.LanTlsPort.WhenBusy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LanTlsPortTest {

    @TempDir
    Path runtimeDir;

    @Test
    void shouldUseConfiguredPortWithoutSavingIt() throws IOException {
        int port = freePort();

        LanTlsPort picked = LanTlsPort.select(" " + port + " ", runtimeDir, 1, WhenBusy.FAIL);

        assertThat(picked.value()).isEqualTo(port);
        assertThat(savedFile()).doesNotExist();
    }

    @Test
    void shouldFailWhenConfiguredPortIsBusy() throws IOException {
        try (ServerSocket holder = holdPort()) {
            String configured = String.valueOf(holder.getLocalPort());

            assertThatThrownBy(() -> LanTlsPort.select(configured, runtimeDir, freePort(), WhenBusy.MOVE))
                    .isInstanceOf(LanTlsPortException.class)
                    .hasMessageContaining(configured);
        }
    }

    @Test
    void shouldSaveTheDefaultPortOnFirstStart() throws IOException {
        int port = freePort();

        LanTlsPort picked = LanTlsPort.select("", runtimeDir, port, WhenBusy.FAIL);

        assertThat(picked.value()).isEqualTo(port);
        assertThat(savedFile()).hasContent(String.valueOf(port));
    }

    @Test
    void shouldPickAHigherPortWhenTheDefaultIsBusy() throws IOException {
        try (ServerSocket holder = holdPort()) {
            int busy = holder.getLocalPort();

            LanTlsPort picked = LanTlsPort.select(null, runtimeDir, busy, WhenBusy.FAIL);

            assertThat(picked.value()).isBetween(busy + 1, busy + 19);
            assertThat(savedFile()).hasContent(String.valueOf(picked.value()));
        }
    }

    @Test
    void shouldReuseTheSavedPortOverTheDefault() throws IOException {
        int saved = freePort();
        save(String.valueOf(saved));

        LanTlsPort picked = LanTlsPort.select("", runtimeDir, 1, WhenBusy.FAIL);

        assertThat(picked.value()).isEqualTo(saved);
    }

    @Test
    void shouldFailWhenTheSavedPortIsBusyAndMustStay() throws IOException {
        try (ServerSocket holder = holdPort()) {
            save(String.valueOf(holder.getLocalPort()));

            assertThatThrownBy(() -> LanTlsPort.select("", runtimeDir, freePort(), WhenBusy.FAIL))
                    .isInstanceOf(LanTlsPortException.class);
        }
    }

    @Test
    void shouldMoveAndSaveWhenTheSavedPortIsBusy() throws IOException {
        try (ServerSocket holder = holdPort()) {
            save(String.valueOf(holder.getLocalPort()));
            int fallback = freePort();

            LanTlsPort picked = LanTlsPort.select("", runtimeDir, fallback, WhenBusy.MOVE);

            assertThat(picked.value()).isEqualTo(fallback);
            assertThat(savedFile()).hasContent(String.valueOf(fallback));
        }
    }

    @Test
    void shouldPickAgainWhenTheSavedFileIsNotANumber() throws IOException {
        save("broken");
        int port = freePort();

        LanTlsPort picked = LanTlsPort.select("", runtimeDir, port, WhenBusy.FAIL);

        assertThat(picked.value()).isEqualTo(port);
    }

    private Path savedFile() {
        return runtimeDir.resolve("data/tls-port");
    }

    private void save(String content) throws IOException {
        Files.createDirectories(savedFile().getParent());
        Files.writeString(savedFile(), content);
    }

    private static ServerSocket holdPort() throws IOException {
        ServerSocket socket = new ServerSocket();
        socket.bind(new InetSocketAddress("0.0.0.0", 0));
        return socket;
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = holdPort()) {
            return socket.getLocalPort();
        }
    }
}
