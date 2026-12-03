package com.atamanahmet.beamlink.common.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.bootstrap.BootstrapContext;
import org.springframework.boot.bootstrap.BootstrapRegistry;
import org.springframework.boot.bootstrap.ConfigurableBootstrapContext;
import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.logging.DeferredLogFactory;
import org.springframework.boot.logging.DeferredLogs;
import org.springframework.core.io.support.SpringFactoriesLoader;
import org.springframework.core.io.support.SpringFactoriesLoader.ArgumentResolver;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuntimeDirectoryEnvironmentPostProcessorTest {

    private final RuntimeDirectoryEnvironmentPostProcessor processor =
            new RuntimeDirectoryEnvironmentPostProcessor();

    @TempDir
    Path tempDir;

    @Test
    void createsAllThreeRuntimeDirs() {
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("beamlink.runtime.dir", tempDir.toString());
        processor.postProcessEnvironment(environment, new SpringApplication());
        assertTrue(Files.isDirectory(tempDir.resolve("data/database")));
        assertTrue(Files.isDirectory(tempDir.resolve("data/uploads")));
        assertTrue(Files.isDirectory(tempDir.resolve("logs")));
    }

    @Test
    void doesNothingWhenDirsAlreadyExist() {
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("beamlink.runtime.dir", tempDir.toString());
        processor.postProcessEnvironment(environment, new SpringApplication());
        processor.postProcessEnvironment(environment, new SpringApplication());
        assertTrue(Files.isDirectory(tempDir.resolve("data/database")));
        assertTrue(Files.isDirectory(tempDir.resolve("data/uploads")));
        assertTrue(Files.isDirectory(tempDir.resolve("logs")));
    }

    @Test
    void doesNothingWhenPropertyIsMissing() throws IOException {
        MockEnvironment environment = new MockEnvironment();
        processor.postProcessEnvironment(environment, new SpringApplication());
        try (var stream = Files.list(tempDir)) {
            assertFalse(stream.findAny().isPresent());
        }
    }

    @Test
    void failsWithClearMessageWhenRuntimeDirIsAFile() throws IOException {
        Path file = tempDir.resolve("not-a-dir");
        Files.writeString(file, "x");
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("beamlink.runtime.dir", file.toString());
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> processor.postProcessEnvironment(environment, new SpringApplication()));
        assertTrue(ex.getMessage().contains("Cannot create runtime directory"));
    }

    @Test
    void isRegisteredInSpringFactories() {
        DefaultBootstrapContext bootstrap = new DefaultBootstrapContext();
        DeferredLogFactory logFactory = new DeferredLogs();
        ArgumentResolver resolver = ArgumentResolver.of(DeferredLogFactory.class, logFactory)
                .and(ConfigurableBootstrapContext.class, bootstrap)
                .and(BootstrapContext.class, bootstrap)
                .and(BootstrapRegistry.class, bootstrap);
        List<EnvironmentPostProcessor> processors = SpringFactoriesLoader
                .forDefaultResourceLocation(getClass().getClassLoader())
                .load(EnvironmentPostProcessor.class, resolver);
        assertTrue(processors.stream()
                .anyMatch(p -> p.getClass() == RuntimeDirectoryEnvironmentPostProcessor.class));
    }
}
