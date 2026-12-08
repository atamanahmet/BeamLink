package com.atamanahmet.beamlink.common.service;

import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.common.exception.InvalidRequestException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdleExpiryRuleTest {

    private static final int DAY = 24 * 60;

    @Test
    void singleFileExpiresAtItsWindow() {
        IdleExpiryRule.Entry due = single(TransferStatus.ACTIVE, DAY);
        IdleExpiryRule.Entry early = single(TransferStatus.ACTIVE, DAY - 1);

        assertThat(IdleExpiryRule.expired(List.of(due, early), 24, 24))
                .containsExactly(due.transferId());
    }

    @Test
    void pausedFileUsesPausedWindow() {
        IdleExpiryRule.Entry paused = single(TransferStatus.PAUSED, DAY);

        assertThat(IdleExpiryRule.expired(List.of(paused), 24, 72)).isEmpty();
        assertThat(IdleExpiryRule.expired(List.of(paused), 72, 24))
                .containsExactly(paused.transferId());
    }

    @Test
    void queuedFilesStayWhileTheGroupHasRecentActivity() {
        UUID group = UUID.randomUUID();
        IdleExpiryRule.Entry queued = inGroup(group, TransferStatus.PENDING, 5 * DAY);
        IdleExpiryRule.Entry justDone = inGroup(group, TransferStatus.COMPLETED, 0);

        assertThat(IdleExpiryRule.expired(List.of(queued, justDone), 24, 24)).isEmpty();
    }

    @Test
    void pausedFileGivesTheWholeGroupThePausedWindow() {
        UUID group = UUID.randomUUID();
        IdleExpiryRule.Entry paused = inGroup(group, TransferStatus.PAUSED, 2 * DAY);
        IdleExpiryRule.Entry queued = inGroup(group, TransferStatus.PENDING, 2 * DAY);

        assertThat(IdleExpiryRule.expired(List.of(paused, queued), 24, 72)).isEmpty();
    }

    @Test
    void idleGroupExpiresOnlyItsUnfinishedFiles() {
        UUID group = UUID.randomUUID();
        IdleExpiryRule.Entry queued = inGroup(group, TransferStatus.PENDING, DAY);
        IdleExpiryRule.Entry done = inGroup(group, TransferStatus.COMPLETED, DAY);

        assertThat(IdleExpiryRule.expired(List.of(queued, done), 24, 24))
                .containsExactly(queued.transferId());
    }

    @Test
    void rejectsHoursOutsideTheChoices() {
        assertThatThrownBy(() -> IdleExpiryRule.requireChoice(25))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> IdleExpiryRule.requireChoice(null))
                .isInstanceOf(InvalidRequestException.class);
        assertThat(IdleExpiryRule.requireChoice(72)).isEqualTo(72);
    }

    private static IdleExpiryRule.Entry single(TransferStatus status, int idleMinutes) {
        return inGroup(null, status, idleMinutes);
    }

    private static IdleExpiryRule.Entry inGroup(UUID group, TransferStatus status, int idleMinutes) {
        return new IdleExpiryRule.Entry(UUID.randomUUID(), group, status, idleMinutes);
    }
}
