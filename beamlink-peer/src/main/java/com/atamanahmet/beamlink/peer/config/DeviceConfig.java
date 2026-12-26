package com.atamanahmet.beamlink.peer.config;

import com.atamanahmet.beamlink.common.net.LanTlsPort;
import lombok.Getter;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * Configuration class for device settings
 */
@Configuration
@Getter
@RequiredArgsConstructor
public class DeviceConfig {

    private final DeviceNetworkConfig networkConfig;
    private final LanTlsPort lanTlsPort;


    @Value("${peer.ip-address}")
    private String configuredIp;

    @Value("${peer.auto-resume-group-transfers:false}")
    private boolean autoResumeGroupTransfers;

    public int getTlsPort() {
        return lanTlsPort.value();
    }

    /** Returns configured IP or auto-resolves if set to auto */
    public String getIp() {
        return "auto".equalsIgnoreCase(configuredIp)
                ? networkConfig.getResolvedIp()
                : configuredIp;
    }

    @Bean
    public HttpClient httpClient() {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

}



