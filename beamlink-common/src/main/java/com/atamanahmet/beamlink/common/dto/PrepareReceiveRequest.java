package com.atamanahmet.beamlink.common.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
public class PrepareReceiveRequest {
    private UUID transferId;
    private UUID sourceDeviceId;
    private String fileName;
    private Long fileSize;
}