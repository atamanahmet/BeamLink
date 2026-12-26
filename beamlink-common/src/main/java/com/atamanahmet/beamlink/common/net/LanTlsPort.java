package com.atamanahmet.beamlink.common.net;

import com.atamanahmet.beamlink.common.exception.LanTlsPortException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.OptionalInt;

/**
 * The TLS port this app listens on for the LAN.
 */
public record LanTlsPort(int value) {

    private static final int RANGE = 20;
    private static final String SAVED_FILE = "data/tls-port";

    /**
     * What to do when the saved port is taken.
     */
    public enum WhenBusy {
        FAIL,
        MOVE
    }

    /**
     * A configured port is used as it is. Otherwise the saved port is used,
     * or the first free one from the default, which is then saved.
     */
    public static LanTlsPort select(String configured, Path runtimeDir, int defaultPort, WhenBusy whenBusy) {
        if (configured != null && !configured.isBlank()) {
            int port = Integer.parseInt(configured.trim());
            if (!isFree(port)) {
                throw new LanTlsPortException(
                        "TLS port " + port + " is already in use. Change it, or remove it to pick one automatically.");
            }
            return new LanTlsPort(port);
        }
        Path file = runtimeDir.resolve(SAVED_FILE);
        OptionalInt saved = read(file);
        if (saved.isPresent()) {
            if (isFree(saved.getAsInt())) {
                return new LanTlsPort(saved.getAsInt());
            }
            if (whenBusy == WhenBusy.FAIL) {
                throw new LanTlsPortException(
                        "Saved TLS port " + saved.getAsInt() + " is already in use. Close the program that holds it.");
            }
        }
        for (int port = defaultPort; port < defaultPort + RANGE; port++) {
            if (isFree(port)) {
                write(file, port);
                return new LanTlsPort(port);
            }
        }
        throw new LanTlsPortException(
                "No free TLS port from " + defaultPort + " to " + (defaultPort + RANGE - 1));
    }

    private static boolean isFree(int port) {
        try (ServerSocket socket = new ServerSocket()) {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress("0.0.0.0", port));
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static OptionalInt read(Path file) {
        try {
            return OptionalInt.of(Integer.parseInt(Files.readString(file).trim()));
        } catch (NoSuchFileException | NumberFormatException e) {
            return OptionalInt.empty();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + file, e);
        }
    }

    private static void write(Path file, int port) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, Integer.toString(port));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write " + file, e);
        }
    }
}
