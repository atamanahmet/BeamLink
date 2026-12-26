package com.atamanahmet.beamlink.common.config;

import com.atamanahmet.beamlink.common.exception.LanTlsPortException;
import org.springframework.boot.context.event.ApplicationFailedEvent;
import org.springframework.context.ApplicationListener;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Writes the reason of a failed start so the desktop app can show it.
 */
public class StartupErrorFileWriter implements ApplicationListener<ApplicationFailedEvent> {

    private static final String FILE_NAME = "startup-error.txt";

    @Override
    public void onApplicationEvent(ApplicationFailedEvent event) {
        if (event.getApplicationContext() == null) {
            return;
        }
        String runtimeDir = event.getApplicationContext().getEnvironment().getProperty("beamlink.runtime.dir");
        if (runtimeDir == null || runtimeDir.isBlank()) {
            return;
        }
        for (Throwable cause = event.getException(); cause != null; cause = cause.getCause()) {
            if (cause instanceof LanTlsPortException) {
                write(Path.of(runtimeDir, FILE_NAME), cause.getMessage());
                return;
            }
        }
    }

    private static void write(Path file, String message) {
        try {
            Files.writeString(file, message);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write " + file, e);
        }
    }
}
