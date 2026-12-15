package com.atamanahmet.beamlink.common.service;

import java.util.List;

public final class AverageSpeedMath {

    private static final long MIN_ACTIVE_MS = 1000L;

    private AverageSpeedMath() {}

    public record Sample(long bytes, long activeMs) {}

    /**
     * Mean speed of a group in Mb/s: total bytes over total active time.
     * Files need both bytes and active time to count. Returns null under one active second in total.
     */
    public static Double meanMbps(List<Sample> samples) {
        long totalBytes = 0L;
        long totalMs = 0L;
        for (Sample sample : samples) {
            if (sample.bytes() <= 0 || sample.activeMs() <= 0) {
                continue;
            }
            totalBytes += sample.bytes();
            totalMs += sample.activeMs();
        }
        if (totalMs < MIN_ACTIVE_MS) {
            return null;
        }
        return totalBytes * 8.0 / totalMs / 1000.0;
    }
}
