package com.atamanahmet.beamlink.nexus.controller;

import com.atamanahmet.beamlink.common.dto.IncomingRequest;
import com.atamanahmet.beamlink.nexus.service.IncomingRequestService;
import com.atamanahmet.beamlink.nexus.service.SseEmitters;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/nexus/admin/transfers/incoming")
public class IncomingRequestController {

    private final IncomingRequestService incomingRequestService;
    private final SseEmitters sseEmitters;

    @GetMapping
    public List<IncomingRequest> list() {
        return incomingRequestService.list();
    }

    /**
     * Sends one event at once, so a new screen loads the list after it connects.
     */
    @GetMapping(value = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events() {
        SseEmitter emitter = new SseEmitter(Long.MAX_VALUE);
        sseEmitters.add(emitter);
        incomingRequestService.announceChange();
        return emitter;
    }
}
