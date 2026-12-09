package com.atamanahmet.beamlink.common.service;

import com.atamanahmet.beamlink.common.domain.enums.PauseOwner;
import com.atamanahmet.beamlink.common.domain.enums.ResumePolicyMode;
import com.atamanahmet.beamlink.common.exception.InvalidRequestException;

/**
 * Pure resume rules. Default mode is OWNER_ONLY.
 */
public final class ResumePolicy {

    public static final ResumePolicyMode DEFAULT_MODE = ResumePolicyMode.OWNER_ONLY;

    private ResumePolicy() {}

    /**
     * Parses a request value. Rejects anything that is not a mode.
     */
    public static ResumePolicyMode require(String raw) {
        try {
            return ResumePolicyMode.valueOf(raw.trim().toUpperCase());
        } catch (RuntimeException e) {
            throw new InvalidRequestException(
                    "resumePolicy must be OWNER_ONLY or ANYONE", "INVALID_RESUME_POLICY");
        }
    }

    /**
     * Parses a stored value. Falls back to the default when it is not a mode.
     */
    public static ResumePolicyMode orDefault(String raw) {
        try {
            return require(raw);
        } catch (InvalidRequestException e) {
            return DEFAULT_MODE;
        }
    }

    /**
     * True when this side may resume for the given pause owner.
     */
    public static boolean canResume(
            ResumePolicyMode mode, PauseOwner side, PauseOwner pausedBy) {
        if (mode == null || side == null) {
            return false;
        }
        if (pausedBy == null) {
            return true;
        }
        if (mode == ResumePolicyMode.ANYONE) {
            return true;
        }
        return side == pausedBy;
    }
}
