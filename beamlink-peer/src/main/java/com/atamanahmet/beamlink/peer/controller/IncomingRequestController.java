package com.atamanahmet.beamlink.peer.controller;

import com.atamanahmet.beamlink.common.dto.IncomingRequest;
import com.atamanahmet.beamlink.peer.service.IncomingRequestService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/device/transfers/incoming")
public class IncomingRequestController {

    private final IncomingRequestService incomingRequestService;

    @GetMapping
    public List<IncomingRequest> list() {
        return incomingRequestService.list();
    }
}
