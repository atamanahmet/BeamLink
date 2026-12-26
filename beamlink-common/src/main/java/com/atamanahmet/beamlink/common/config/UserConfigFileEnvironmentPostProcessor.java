package com.atamanahmet.beamlink.common.config;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Writes the editable config file of the app on first start. An existing file is never changed.
 */
public class UserConfigFileEnvironmentPostProcessor implements EnvironmentPostProcessor {

    private static final String TEMPLATE = "user-config.properties";
    private static final String FILE_NAME = "config.properties";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String runtimeDir = environment.getProperty("beamlink.runtime.dir");
        ClassPathResource template = new ClassPathResource(TEMPLATE);
        if (runtimeDir == null || runtimeDir.isBlank() || !template.exists()) {
            return;
        }
        Path target = Path.of(runtimeDir, FILE_NAME);
        if (Files.exists(target)) {
            return;
        }
        try (InputStream content = template.getInputStream()) {
            Files.createDirectories(target.getParent());
            Files.copy(content, target);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write " + target, e);
        }
    }
}
