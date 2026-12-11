package com.atamanahmet.beamlink.nexus.domain.enums;

import com.atamanahmet.beamlink.common.exception.InvalidRequestException;

/**
 * Typed settings registry. Bounds live here, not in the DB.
 */
public enum SettingKey {
    JWT_SECRET(SettingType.STRING, null, null, null),
    STORAGE_UPLOAD_DIR(SettingType.STRING, null, null, null),
    NEXUS_NAME(SettingType.STRING, null, null, null),
    RSA_PRIVATE_KEY(SettingType.STRING, null, null, null),
    RSA_PUBLIC_KEY(SettingType.STRING, null, null, null),
    TRANSFER_SPEED_CAP_MBPS(SettingType.DOUBLE, null, null, null),
    TOTAL_SPEED_LIMIT_MBPS(SettingType.DOUBLE, null, null, null),
    TRANSFER_RESUME_POLICY(SettingType.STRING, null, null, null),
    MIN_FREE_SPACE_BYTES(SettingType.LONG, "1073741824", 268435456L, 1099511627776L),
    TRANSFER_EXPIRY_RUNNING_HOURS(SettingType.LONG, "24", 12L, 720L),
    TRANSFER_EXPIRY_PAUSED_HOURS(SettingType.LONG, "24", 12L, 720L),
    TRANSFER_RECEIVE_CONFIRMATION(SettingType.BOOLEAN, "false", null, null),
    FIRST_RUN_COMPLETED(SettingType.BOOLEAN, "false", null, null);

    public enum SettingType {
        STRING,
        DOUBLE,
        LONG,
        BOOLEAN
    }

    private final SettingType type;
    private final String defaultValue;
    private final Long min;
    private final Long max;

    SettingKey(SettingType type, String defaultValue, Long min, Long max) {
        this.type = type;
        this.defaultValue = defaultValue;
        this.min = min;
        this.max = max;
    }

    public SettingType type() {
        return type;
    }

    public String defaultValue() {
        return defaultValue;
    }

    public Long min() {
        return min;
    }

    public Long max() {
        return max;
    }

    /**
     * Rejects a value that does not match type or bounds.
     */
    public void validate(String raw) {
        if (raw == null) {
            throw invalid();
        }
        if (type == SettingType.STRING) {
            return;
        }
        if (type == SettingType.BOOLEAN) {
            if (!"true".equals(raw) && !"false".equals(raw)) {
                throw invalid();
            }
            return;
        }
        if (type == SettingType.LONG) {
            long n;
            try {
                n = Long.parseLong(raw.trim());
            } catch (NumberFormatException e) {
                throw invalid();
            }
            if ((min != null && n < min) || (max != null && n > max)) {
                throw invalid();
            }
            return;
        }
        if (type == SettingType.DOUBLE) {
            double n;
            try {
                n = Double.parseDouble(raw.trim());
            } catch (NumberFormatException e) {
                throw invalid();
            }
            if ((min != null && n < min) || (max != null && n > max)) {
                throw invalid();
            }
            return;
        }
        throw invalid();
    }

    private InvalidRequestException invalid() {
        if (min != null && max != null) {
            return new InvalidRequestException(
                    name() + " must be between " + min + " and " + max,
                    "INVALID_SETTING");
        }
        return new InvalidRequestException("Invalid setting value", "INVALID_SETTING");
    }
}
