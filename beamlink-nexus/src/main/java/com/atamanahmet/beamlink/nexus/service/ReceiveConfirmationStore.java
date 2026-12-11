package com.atamanahmet.beamlink.nexus.service;

import com.atamanahmet.beamlink.nexus.domain.enums.SettingKey;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Reads and writes whether a receive waits for the user.
 */
@Component
@RequiredArgsConstructor
public class ReceiveConfirmationStore {

    private final SettingsService settingsService;

    public boolean isRequired() {
        return settingsService.getBoolean(SettingKey.TRANSFER_RECEIVE_CONFIRMATION);
    }

    public void setRequired(boolean required) {
        settingsService.set(SettingKey.TRANSFER_RECEIVE_CONFIRMATION, required);
    }
}
