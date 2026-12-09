package com.atamanahmet.beamlink.common.service;

import com.atamanahmet.beamlink.common.domain.enums.PauseOwner;
import com.atamanahmet.beamlink.common.domain.enums.ResumePolicyMode;
import com.atamanahmet.beamlink.common.exception.InvalidRequestException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import com.atamanahmet.beamlink.common.service.ResumePolicy;

class ResumePolicyTest {

    @Test
    void ownerOnlyAllowsOnlyPauseOwner() {
        assertThat(ResumePolicy.canResume(
                ResumePolicyMode.OWNER_ONLY, PauseOwner.SOURCE, PauseOwner.SOURCE)).isTrue();
        assertThat(ResumePolicy.canResume(
                ResumePolicyMode.OWNER_ONLY, PauseOwner.TARGET, PauseOwner.TARGET)).isTrue();
        assertThat(ResumePolicy.canResume(
                ResumePolicyMode.OWNER_ONLY, PauseOwner.SOURCE, PauseOwner.TARGET)).isFalse();
        assertThat(ResumePolicy.canResume(
                ResumePolicyMode.OWNER_ONLY, PauseOwner.TARGET, PauseOwner.SOURCE)).isFalse();
    }

    @Test
    void anyoneAllowsBothSides() {
        assertThat(ResumePolicy.canResume(
                ResumePolicyMode.ANYONE, PauseOwner.SOURCE, PauseOwner.SOURCE)).isTrue();
        assertThat(ResumePolicy.canResume(
                ResumePolicyMode.ANYONE, PauseOwner.TARGET, PauseOwner.TARGET)).isTrue();
        assertThat(ResumePolicy.canResume(
                ResumePolicyMode.ANYONE, PauseOwner.SOURCE, PauseOwner.TARGET)).isTrue();
        assertThat(ResumePolicy.canResume(
                ResumePolicyMode.ANYONE, PauseOwner.TARGET, PauseOwner.SOURCE)).isTrue();
    }

    @Test
    void nullPausedByResumableUnderOwnerOnly() {
        assertThat(ResumePolicy.canResume(
                ResumePolicyMode.OWNER_ONLY, PauseOwner.SOURCE, null)).isTrue();
        assertThat(ResumePolicy.canResume(
                ResumePolicyMode.OWNER_ONLY, PauseOwner.TARGET, null)).isTrue();
    }

    @Test
    void requireReadsModeIgnoringCaseAndRejectsTheRest() {
        assertThat(ResumePolicy.require(" anyone ")).isEqualTo(ResumePolicyMode.ANYONE);
        assertThatThrownBy(() -> ResumePolicy.require("NOPE"))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> ResumePolicy.require(null))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void orDefaultFallsBackToOwnerOnly() {
        assertThat(ResumePolicy.orDefault("garbage")).isEqualTo(ResumePolicyMode.OWNER_ONLY);
        assertThat(ResumePolicy.orDefault(null)).isEqualTo(ResumePolicyMode.OWNER_ONLY);
        assertThat(ResumePolicy.orDefault("ANYONE")).isEqualTo(ResumePolicyMode.ANYONE);
    }
}
