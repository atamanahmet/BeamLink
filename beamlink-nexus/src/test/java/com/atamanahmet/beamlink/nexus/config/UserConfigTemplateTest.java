package com.atamanahmet.beamlink.nexus.config;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

class UserConfigTemplateTest {

    @Test
    void shouldSetNothingUntilALineIsUncommented() throws IOException {
        assertThat(PropertiesLoaderUtils.loadProperties(new ClassPathResource("user-config.properties"))).isEmpty();
    }
}
