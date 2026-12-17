package com.atamanahmet.beamlink.common.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;

/**
 * Stops the backend when the desktop app that started it is gone.
 * The desktop app keeps the stdin pipe open, so a closed pipe means it died.
 * Only active when beamlink.exit-on-stdin-close is true, so a launch with
 * closed input (IDE, CI, service) never stops by itself.
 */
@Slf4j
@Component
public class ParentPipeWatch implements ApplicationListener<ApplicationReadyEvent> {

    static final String PROPERTY = "beamlink.exit-on-stdin-close";
    static final String THREAD_NAME = "parent-pipe-watch";

    @Override
    public void onApplicationEvent(ApplicationReadyEvent event) {
        if (!event.getApplicationContext().getEnvironment().getProperty(PROPERTY, Boolean.class, false)) {
            return;
        }
        Thread watcher = new Thread(() -> {
            waitForClose(System.in);
            log.info("Parent pipe closed, shutting down");
            System.exit(SpringApplication.exit(event.getApplicationContext()));
        }, THREAD_NAME);
        watcher.setDaemon(true);
        watcher.start();
    }

    /**
     * Blocks until the stream ends or fails. Any bytes read are ignored.
     */
    static void waitForClose(InputStream in) {
        try {
            while (in.read() != -1) {
                continue;
            }
        } catch (IOException e) {
            log.debug("Parent pipe read failed, treating as closed", e);
        }
    }
}
