package com.atamanahmet.beamlink.common.service;

import com.atamanahmet.beamlink.common.service.AverageSpeedMath.Sample;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AverageSpeedMathTest {

    @Test
    void meanOfTheFileAveragesNotTotalBytesOverTotalTime() {
        Sample fast = new Sample(125_000_000L, 10_000L);
        Sample slow = new Sample(12_500_000L, 10_000L);

        assertThat(AverageSpeedMath.meanMbps(List.of(fast, slow))).isEqualTo(55.0);
    }

    @Test
    void filesWithNoBytesOrUnderOneSecondAreSkipped() {
        Sample counted = new Sample(125_000_000L, 10_000L);

        Double mean = AverageSpeedMath.meanMbps(List.of(
                counted, new Sample(0L, 5_000L), new Sample(1_000L, 999L)));

        assertThat(mean).isEqualTo(100.0);
    }

    @Test
    void noCountedFileGivesNull() {
        assertThat(AverageSpeedMath.meanMbps(List.of())).isNull();
        assertThat(AverageSpeedMath.meanMbps(List.of(new Sample(0L, 0L)))).isNull();
    }
}
