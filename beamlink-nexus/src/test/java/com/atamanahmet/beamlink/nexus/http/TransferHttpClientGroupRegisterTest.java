package com.atamanahmet.beamlink.nexus.http;

import com.atamanahmet.beamlink.nexus.domain.Device;
import com.atamanahmet.beamlink.nexus.service.DeviceService;
import com.atamanahmet.beamlink.nexus.service.NexusService;
import com.atamanahmet.beamlink.common.http.HttpSender;
import com.atamanahmet.beamlink.common.security.PeerTransport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Flow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransferHttpClientGroupRegisterTest {

    private final HttpSender httpSender = mock(HttpSender.class);

    private final UUID targetId = UUID.randomUUID();

    private TransferHttpClient client() {
        NexusService nexusService = mock(NexusService.class);
        when(nexusService.getNexusIp()).thenReturn("10.0.0.1");
        when(nexusService.getNexusPort()).thenReturn(7473);
        when(nexusService.getPeerPublicToken()).thenReturn("tok");
        when(nexusService.getNexusId()).thenReturn(UUID.randomUUID());
        DeviceService deviceService = mock(DeviceService.class);
        Device device = new Device();
        device.setTlsFingerprint("aaaa bbbb");
        device.setTlsPort(9000);
        device.setPort(9000);
        device.setIpAddress("10.0.0.2");
        when(deviceService.findOptional(targetId)).thenReturn(Optional.of(device));
        return new TransferHttpClient(httpSender, new ObjectMapper(), nexusService, deviceService);
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void targetAccepts() throws Exception {
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(httpSender.sendPinned(any(), any())).thenReturn(response);
    }

    @Test
    void batchRegistrationSendsSourceAddress() throws Exception {
        client().registerBatch(
                targetId, UUID.randomUUID(), UUID.randomUUID(), null, 0, 0L, List.of());

        assertSourceAddressSent();
    }

    @Test
    void directoryRegistrationSendsSourceAddress() throws Exception {
        client().registerDirectory(
                targetId, UUID.randomUUID(), null, UUID.randomUUID(), "dir", 0, 0L,
                List.of(), List.of());

        assertSourceAddressSent();
    }

    @Test
    void targetUrlComesFromTheStoredDevice() throws Exception {
        client().registerBatch(
                targetId, UUID.randomUUID(), UUID.randomUUID(), null, 0, 0L, List.of());

        ArgumentCaptor<HttpRequest> request = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpSender).sendPinned(request.capture(), any());
        assertThat(request.getValue().uri().toString())
                .startsWith("https://10.0.0.2:9000/");
    }

    @Test
    void unknownTargetIsRefused() {
        assertThatThrownBy(() -> client().baseUrl(UUID.randomUUID()))
                .isInstanceOf(PeerTransport.MissingPinException.class);
    }

    private void assertSourceAddressSent() throws Exception {
        ArgumentCaptor<HttpRequest> request = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpSender).sendPinned(request.capture(), any());
        JsonNode body = new ObjectMapper().readTree(bodyOf(request.getValue()));
        assertThat(body.path("sourceIp").asString()).isEqualTo("10.0.0.1");
        assertThat(body.path("sourcePort").asInt()).isEqualTo(7473);
    }

    private static String bodyOf(HttpRequest request) {
        HttpResponse.BodySubscriber<String> collector =
                HttpResponse.BodySubscribers.ofString(StandardCharsets.UTF_8);
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<ByteBuffer>() {
            @Override
            public void onSubscribe(Flow.Subscription subscription) {
                collector.onSubscribe(subscription);
            }

            @Override
            public void onNext(ByteBuffer item) {
                collector.onNext(List.of(item));
            }

            @Override
            public void onError(Throwable throwable) {
                collector.onError(throwable);
            }

            @Override
            public void onComplete() {
                collector.onComplete();
            }
        });
        return collector.getBody().toCompletableFuture().join();
    }
}
