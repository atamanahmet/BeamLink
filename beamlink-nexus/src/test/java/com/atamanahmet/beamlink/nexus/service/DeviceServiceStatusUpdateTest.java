package com.atamanahmet.beamlink.nexus.service;

import com.atamanahmet.beamlink.nexus.domain.Device;
import com.atamanahmet.beamlink.nexus.dto.StatusUpdatePayload;
import com.atamanahmet.beamlink.nexus.mapper.DeviceMapper;
import com.atamanahmet.beamlink.nexus.mapper.PeerMapper;
import com.atamanahmet.beamlink.nexus.repository.DeviceRepository;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DeviceServiceStatusUpdateTest {

    private final DeviceRepository repository = mock(DeviceRepository.class);
    private final DeviceService service = new DeviceService(
            repository,
            mock(PeerListService.class),
            mock(DeviceMapper.class),
            mock(ApplicationEventPublisher.class),
            mock(PeerMapper.class));

    private Device deviceAt(UUID id, String ip) {
        Device device = new Device();
        device.setId(id);
        device.setIpAddress(ip);
        when(repository.findById(id)).thenReturn(Optional.of(device));
        return device;
    }

    @Test
    void shouldReportChangeAndStoreNewIpWhenIpDiffers() {
        UUID id = UUID.randomUUID();
        Device device = deviceAt(id, "10.0.0.2");

        boolean changed = service.applyStatusUpdate(id, new StatusUpdatePayload("10.0.0.9", 0L));

        assertThat(changed).isTrue();
        assertThat(device.getIpAddress()).isEqualTo("10.0.0.9");
    }

    @Test
    void shouldReportNoChangeWhenIpIsSame() {
        UUID id = UUID.randomUUID();
        deviceAt(id, "10.0.0.2");

        boolean changed = service.applyStatusUpdate(id, new StatusUpdatePayload("10.0.0.2", 0L));

        assertThat(changed).isFalse();
    }

    @Test
    void shouldKeepStoredIpWhenPayloadIpIsNull() {
        UUID id = UUID.randomUUID();
        Device device = deviceAt(id, "10.0.0.2");

        boolean changed = service.applyStatusUpdate(id, new StatusUpdatePayload(null, 0L));

        assertThat(changed).isFalse();
        assertThat(device.getIpAddress()).isEqualTo("10.0.0.2");
    }
}
