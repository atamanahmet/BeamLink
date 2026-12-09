package com.atamanahmet.beamlink.peer.service;

import com.atamanahmet.beamlink.common.domain.enums.ResumePolicyMode;
import com.atamanahmet.beamlink.common.service.ResumePolicy;
import com.atamanahmet.beamlink.peer.domain.enums.SettingKey;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Reads and writes this device's resume policy.
 */
@Component
@RequiredArgsConstructor
public class DeviceResumePolicyStore {

    private final SettingsService settingsService;

    /**
     * Returns the stored mode, or OWNER_ONLY when missing or invalid.
     */
    public ResumePolicyMode getMode() {
        return ResumePolicy.orDefault(settingsService.get(
                SettingKey.TRANSFER_RESUME_POLICY,
                ResumePolicy.DEFAULT_MODE.name()));
    }

    /**
     * Persists a mode.
     */
    public void setMode(ResumePolicyMode mode) {
        settingsService.set(SettingKey.TRANSFER_RESUME_POLICY, mode.name());
    }
}
