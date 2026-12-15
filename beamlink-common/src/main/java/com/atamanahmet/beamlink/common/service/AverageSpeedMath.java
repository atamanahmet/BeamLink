package com.atamanahmet.beamlink.common.service;

import java.util.List;

public final class AverageSpeedMath {

    private static final long MIN_ACTIVE_MS = 1000L;

    private AverageSpeedMath() {}

    public record Sample(long bytes, long activeMs) {}

    /**
     * Mean of each file's own average speed in Mb/s.
     * Files with no bytes or under one active second are skipped. Returns null when no file counts.
     */
    public static Double meanMbps(List<Sample> samples) {
        double total = 0.0;
        int counted = 0;
        for (Sample sample : samples) {
            if (sample.bytes() <= 0 || sample.activeMs() < MIN_ACTIVE_MS) {
                continue;
            }
            total += sample.bytes() * 8.0 / sample.activeMs() / 1000.0;
            counted++;
        }
        return counted == 0 ? null : total / counted;
    }
}
