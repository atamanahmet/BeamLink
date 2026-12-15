package com.atamanahmet.beamlink.common.service;

import com.atamanahmet.beamlink.common.service.AverageSpeedMath.Sample;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class AverageSpeedMathTest {

    @Test
    void bigFileCountsMoreThanSmallFile() {
        Sample big = new Sample(125_000_000L, 10_000L);
        Sample small = new Sample(1_250_000L, 1_000L);

        assertThat(AverageSpeedMath.meanMbps(List.of(big, small)))
                .isCloseTo(91.818, within(0.001));
    }

    @Test
    void filesWithoutBytesOrWithoutActiveTimeAreSkipped() {
        Sample counted = new Sample(125_000_000L, 10_000L);

        Double mean = AverageSpeedMath.meanMbps(List.of(
                counted, new Sample(0L, 5_000L), new Sample(1_000L, 0L)));

        assertThat(mean).isEqualTo(100.0);
    }

    @Test
    void underOneActiveSecondInTotalGivesNull() {
        assertThat(AverageSpeedMath.meanMbps(List.of())).isNull();
        assertThat(AverageSpeedMath.meanMbps(List.of(new Sample(1_000L, 999L)))).isNull();
    }
}
