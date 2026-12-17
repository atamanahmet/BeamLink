package com.atamanahmet.beamlink.common.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.support.GenericApplicationContext;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParentPipeWatchTest {

    @Test
    void returnsWhenStreamEndsAfterIgnoredBytes() {
        ParentPipeWatch.waitForClose(new ByteArrayInputStream(new byte[] {1, 2, 3}));
    }

    @Test
    void returnsWhenReadFails() {
        ParentPipeWatch.waitForClose(new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("broken pipe");
            }
        });
    }

    @Test
    void blocksWhilePipeIsOpenAndReturnsWhenItCloses() throws Exception {
        PipedOutputStream writer = new PipedOutputStream();
        PipedInputStream reader = new PipedInputStream(writer);
        Thread waiter = new Thread(() -> ParentPipeWatch.waitForClose(reader));
        waiter.setDaemon(true);
        waiter.start();

        waiter.join(300);
        assertTrue(waiter.isAlive());

        writer.close();
        waiter.join(5000);
        assertFalse(waiter.isAlive());
    }

    @Test
    void startsNoWatcherWhenPropertyIsOff() {
        GenericApplicationContext context = new GenericApplicationContext();
        context.refresh();
        ApplicationReadyEvent event = new ApplicationReadyEvent(
                new SpringApplication(), new String[0], context, Duration.ZERO);

        new ParentPipeWatch().onApplicationEvent(event);

        boolean watching = Thread.getAllStackTraces().keySet().stream()
                .anyMatch(thread -> thread.getName().equals(ParentPipeWatch.THREAD_NAME));
        assertFalse(watching);
        context.close();
    }
}
