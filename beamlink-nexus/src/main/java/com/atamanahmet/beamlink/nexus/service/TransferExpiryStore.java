package com.atamanahmet.beamlink.nexus.service;

import com.atamanahmet.beamlink.common.service.IdleExpiryRule;
import com.atamanahmet.beamlink.nexus.domain.enums.SettingKey;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Reads and writes the idle expiry hours.
 */
@Component
@RequiredArgsConstructor
public class TransferExpiryStore {

    private final SettingsService settingsService;

    public int runningHours() {
        return read(SettingKey.TRANSFER_EXPIRY_RUNNING_HOURS);
    }

    public int pausedHours() {
        return read(SettingKey.TRANSFER_EXPIRY_PAUSED_HOURS);
    }

    /**
     * Stores both values. Nothing is stored when one is not a choice.
     */
    public void save(Integer runningHours, Integer pausedHours) {
        int running = IdleExpiryRule.requireChoice(runningHours);
        int paused = IdleExpiryRule.requireChoice(pausedHours);
        settingsService.set(SettingKey.TRANSFER_EXPIRY_RUNNING_HOURS, Integer.toString(running));
        settingsService.set(SettingKey.TRANSFER_EXPIRY_PAUSED_HOURS, Integer.toString(paused));
    }

    private int read(SettingKey key) {
        return settingsService.get(key)
                .map(Integer::parseInt)
                .orElse(IdleExpiryRule.DEFAULT_HOURS);
    }
}
