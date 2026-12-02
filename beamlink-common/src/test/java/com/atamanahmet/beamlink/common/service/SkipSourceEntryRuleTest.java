package com.atamanahmet.beamlink.common.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

import com.atamanahmet.beamlink.common.service.SkipSourceEntryRule;
class SkipSourceEntryRuleTest {

    @Test
    void skipsUnreadableOrHiddenAndSystem() {
        assertThat(SkipSourceEntryRule.shouldSkip(true, false, false)).isFalse();
        assertThat(SkipSourceEntryRule.shouldSkip(true, true, false)).isFalse();
        assertThat(SkipSourceEntryRule.shouldSkip(true, false, true)).isFalse();
        assertThat(SkipSourceEntryRule.shouldSkip(true, true, true)).isTrue();
        assertThat(SkipSourceEntryRule.shouldSkip(false, false, false)).isTrue();
        assertThat(SkipSourceEntryRule.shouldSkip(false, true, true)).isTrue();
    }
}
