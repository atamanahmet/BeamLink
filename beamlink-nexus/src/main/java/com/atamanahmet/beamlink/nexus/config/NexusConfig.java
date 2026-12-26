package com.atamanahmet.beamlink.nexus.config;

import com.atamanahmet.beamlink.common.net.LanTlsPort;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * Nexus configuration
 */
@Getter
@Configuration
@RequiredArgsConstructor
public class NexusConfig {

    private final NexusNetworkConfig networkConfig;
    private final LanTlsPort lanTlsPort;
    @Value("${nexus.ip:auto}")
    private String configuredIp;
    @Value("${nexus.name}")
    private String name;
    @Value("${nexus.admin.username}")
    private String adminUsername;
    @Value("${nexus.admin.password}")
    private String adminPassword;

    public int getTlsPort() {
        return lanTlsPort.value();
    }

    public String getIp() {
        return "auto".equalsIgnoreCase(this.configuredIp) ? this.networkConfig.getResolvedIp() : this.configuredIp;
    }

    @Bean
    public HttpClient httpClient() {
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10L)).build();
    }
}
