package com.atamanahmet.beamlink.nexus.service;

import com.atamanahmet.beamlink.nexus.config.NexusConfig;
import com.atamanahmet.beamlink.nexus.domain.Nexus;
import com.atamanahmet.beamlink.nexus.repository.NexusRepository;
import com.atamanahmet.beamlink.nexus.security.DeviceTokenService;
import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NexusServicePublicTokenTest {

    private final NexusRepository repository = mock(NexusRepository.class);
    private final DeviceTokenService tokens = mock(DeviceTokenService.class);
    private final NexusService service = new NexusService(
            mock(NexusConfig.class), repository, mock(PasswordEncoder.class), tokens);
    private final Nexus nexus = new Nexus();

    @BeforeEach
    void setUp() {
        nexus.setId(1);
        nexus.setNexusId(UUID.randomUUID());
        nexus.setTokenVersion(0);
        when(repository.findById(1)).thenReturn(Optional.of(nexus));
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void storedTokenNearExpiryIsReplacedAtStart() {
        nexus.setPublicToken(token(Duration.ofDays(29), Duration.ofDays(1)));
        String fresh = token(Duration.ZERO, Duration.ofDays(30));
        when(tokens.generatePublicToken(any(), any())).thenReturn(fresh);

        service.init();

        assertEquals(fresh, service.getPeerPublicToken());
    }

    @Test
    void freshStoredTokenIsKept() {
        String stored = token(Duration.ofDays(1), Duration.ofDays(29));
        nexus.setPublicToken(stored);

        service.init();

        assertEquals(stored, service.getPublicToken());
        verify(tokens, never()).generatePublicToken(any(), any());
    }

    @Test
    void tokenThatBecomesDueWhileRunningIsReplacedOnNextUse() {
        String old = token(Duration.ofDays(29), Duration.ofDays(1));
        String fresh = token(Duration.ZERO, Duration.ofDays(30));
        when(tokens.generatePublicToken(any(), any())).thenReturn(old, fresh);
        service.init();

        assertEquals(fresh, service.getPublicToken());
        assertEquals(fresh, service.getPublicToken());
    }

    private static String token(Duration age, Duration left) {
        Instant now = Instant.now();
        return JWT.create()
                .withClaim("type", "DEVICE_PUBLIC")
                .withIssuedAt(now.minus(age))
                .withExpiresAt(now.plus(left))
                .sign(Algorithm.none());
    }
}
