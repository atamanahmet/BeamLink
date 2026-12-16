package com.atamanahmet.beamlink.peer.security.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SecurityConfigCorsTest {

    private final CorsConfigurationSource source =
            new SecurityConfig(null, null).corsConfigurationSource();

    @Test
    void appOriginAllowedOnUiAndHealthPaths() {
        assertEquals("app://bundle", config("/api/device/status").checkOrigin("app://bundle"));
        assertEquals("app://bundle", config("/actuator/health").checkOrigin("app://bundle"));
    }

    @Test
    void nullAndForeignOriginsRejected() {
        assertNull(config("/api/device/status").checkOrigin("null"));
        assertNull(config("/actuator/health").checkOrigin("http://evil.example"));
    }

    private CorsConfiguration config(String path) {
        return source.getCorsConfiguration(new MockHttpServletRequest("GET", path));
    }
}
