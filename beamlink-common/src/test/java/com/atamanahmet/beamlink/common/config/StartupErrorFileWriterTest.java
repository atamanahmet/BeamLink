package com.atamanahmet.beamlink.common.config;

import com.atamanahmet.beamlink.common.exception.LanTlsPortException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationFailedEvent;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.mock.env.MockEnvironment;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class StartupErrorFileWriterTest {

    @TempDir
    Path runtimeDir;

    @Test
    void shouldWriteThePortReasonFoundInTheCauses() {
        fail(new IllegalStateException("wrap", new LanTlsPortException("TLS port 9091 is already in use.")));

        assertThat(errorFile()).hasContent("TLS port 9091 is already in use.");
    }

    @Test
    void shouldWriteNothingForOtherFailures() {
        fail(new IllegalStateException("jdbc:sqlite:secret"));

        assertThat(errorFile()).doesNotExist();
    }

    private Path errorFile() {
        return runtimeDir.resolve("startup-error.txt");
    }

    private void fail(Exception failure) {
        GenericApplicationContext context = new GenericApplicationContext();
        context.setEnvironment(new MockEnvironment()
                .withProperty("beamlink.runtime.dir", runtimeDir.toString()));
        new StartupErrorFileWriter().onApplicationEvent(
                new ApplicationFailedEvent(new SpringApplication(), new String[0], context, failure));
    }
}
