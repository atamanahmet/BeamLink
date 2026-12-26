package com.atamanahmet.beamlink.common.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class UserConfigFileEnvironmentPostProcessorTest {

    @TempDir
    Path runtimeDir;

    @Test
    void shouldWriteTheTemplateOnFirstStart() {
        run();

        assertThat(runtimeDir.resolve("config.properties")).hasContent("# test template");
    }

    @Test
    void shouldKeepAnExistingFile() throws IOException {
        Path file = runtimeDir.resolve("config.properties");
        Files.writeString(file, "peer.tls.port=9095");

        run();

        assertThat(file).hasContent("peer.tls.port=9095");
    }

    private void run() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("beamlink.runtime.dir", runtimeDir.toString());
        new UserConfigFileEnvironmentPostProcessor()
                .postProcessEnvironment(environment, new SpringApplication());
    }
}
