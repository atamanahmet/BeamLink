package com.atamanahmet.beamlink.common.config;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Creates runtime dirs before any bean so Flyway can open the sqlite file.
 * Relies on running after the config files are loaded.
 */
public class RuntimeDirectoryEnvironmentPostProcessor implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String runtimeDir = environment.getProperty("beamlink.runtime.dir");
        if (runtimeDir == null || runtimeDir.isBlank()) {
            return;
        }
        String[] subdirs = {"data/database", "data/uploads", "logs"};
        for (String sub : subdirs) {
            Path dir = Path.of(runtimeDir, sub);
            try {
                Files.createDirectories(dir);
            } catch (IOException e) {
                throw new IllegalStateException("Cannot create runtime directory: " + dir, e);
            }
        }
    }
}
