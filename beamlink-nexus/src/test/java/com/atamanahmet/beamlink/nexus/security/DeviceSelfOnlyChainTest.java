package com.atamanahmet.beamlink.nexus.security;

import com.atamanahmet.beamlink.nexus.domain.Device;
import com.atamanahmet.beamlink.nexus.domain.enums.DeviceState;
import com.atamanahmet.beamlink.nexus.repository.DeviceRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class DeviceSelfOnlyChainTest {

    private static final Path runtimeDir;
    private static final Path dbFile;

    static {
        try {
            runtimeDir = Files.createTempDirectory("beamlink-nexus-self-");
            Files.createDirectories(runtimeDir.resolve("data/database"));
            Files.createDirectories(runtimeDir.resolve("data/uploads"));
            Files.createDirectories(runtimeDir.resolve("logs"));
            dbFile = runtimeDir.resolve("data/database/nexus-self.db");
            System.setProperty("beamlink.runtime.dir", runtimeDir.toAbsolutePath().toString());
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void sqliteProps(DynamicPropertyRegistry registry) {
        registry.add("beamlink.runtime.dir", () -> runtimeDir.toAbsolutePath().toString());
        registry.add(
                "spring.datasource.url",
                () -> "jdbc:sqlite:" + dbFile.toAbsolutePath()
                        + "?journal_mode=WAL&busy_timeout=3000&foreign_keys=on");
        registry.add("nexus.tls.port", () -> 17479);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private DeviceTokenService deviceTokenService;

    @Autowired
    private DeviceRepository deviceRepository;

    private Device a;
    private Device b;
    private String authA;

    @BeforeEach
    void setUp() {
        a = saveDevice("self-a");
        b = saveDevice("self-b");
        authA = deviceTokenService.generateAuthToken(a.getId());
    }

    @Test
    void statusWithoutTokenIsUnauthorized() throws Exception {
        mvc.perform(statusCall(b.getId(), null)).andExpect(status().isUnauthorized());
    }

    @Test
    void statusForAnotherDeviceIsForbidden() throws Exception {
        mvc.perform(statusCall(b.getId(), authA)).andExpect(status().isForbidden());
    }

    @Test
    void statusWithPublicTokenIsForbidden() throws Exception {
        String publicA = deviceTokenService.generatePublicToken(a.getId(), a.getPublicId());
        mvc.perform(post("/api/devices/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Public-Token", publicA)
                        .content(statusBody(a.getId()))
                        .with(remoteLan()))
                .andExpect(status().isForbidden());
    }

    @Test
    void statusForSelfIsAllowed() throws Exception {
        mvc.perform(statusCall(a.getId(), authA)).andExpect(status().isOk());
    }

    @Test
    void renameOfAnotherDeviceIsForbidden() throws Exception {
        mvc.perform(renameCall(b.getId(), authA)).andExpect(status().isForbidden());
    }

    @Test
    void renameOfSelfIsAllowed() throws Exception {
        mvc.perform(renameCall(a.getId(), authA)).andExpect(status().isOk());
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder statusCall(
            UUID deviceId, String authToken) {
        var request = post("/api/devices/status")
                .contentType(MediaType.APPLICATION_JSON)
                .content(statusBody(deviceId))
                .with(remoteLan());
        return authToken == null ? request : request.header("X-Auth-Token", authToken);
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder renameCall(
            UUID deviceId, String authToken) {
        return post("/api/nexus/device/" + deviceId + "/rename")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Auth-Token", authToken)
                .content("{\"name\":\"new-name\"}")
                .with(remoteLan());
    }

    private static String statusBody(UUID deviceId) {
        return "{\"deviceId\":\"" + deviceId + "\",\"ipAddress\":\"10.0.0.9\",\"port\":9090,\"peerVersion\":0}";
    }

    private Device saveDevice(String name) {
        return deviceRepository.save(Device.builder()
                .name(name)
                .ipAddress("10.0.0." + (name.hashCode() & 0xff))
                .port(9090)
                .state(DeviceState.APPROVED)
                .publicId(UUID.randomUUID())
                .registeredAt(Instant.now())
                .approvedAt(Instant.now())
                .lastSeenAt(Instant.now())
                .build());
    }

    private static RequestPostProcessor remoteLan() {
        return request -> {
            request.setRemoteAddr("192.168.1.50");
            return request;
        };
    }
}
