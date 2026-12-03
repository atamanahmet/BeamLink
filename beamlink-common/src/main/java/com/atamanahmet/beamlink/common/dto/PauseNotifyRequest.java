package com.atamanahmet.beamlink.common.dto;

import com.atamanahmet.beamlink.common.domain.enums.PauseOwner;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Body for peer pause-notify.
 */
@Getter
@Setter
@NoArgsConstructor
public class PauseNotifyRequest {
    private PauseOwner pausedBy;
    private String reason;
}
