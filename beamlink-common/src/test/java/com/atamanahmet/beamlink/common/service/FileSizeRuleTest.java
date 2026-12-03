package com.atamanahmet.beamlink.common.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

import com.atamanahmet.beamlink.common.service.FileSizeRule;
class FileSizeRuleTest {

    @Test
    void zeroIsAllowedMissingAndNegativeAreNot() {
        assertThat(FileSizeRule.invalid(0L)).isFalse();
        assertThat(FileSizeRule.invalid(1L)).isFalse();
        assertThat(FileSizeRule.invalid(Long.MAX_VALUE)).isFalse();
        assertThat(FileSizeRule.invalid(-1L)).isTrue();
        assertThat(FileSizeRule.invalid(null)).isTrue();
    }
}
