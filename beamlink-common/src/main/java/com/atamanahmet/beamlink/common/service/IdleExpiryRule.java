package com.atamanahmet.beamlink.common.service;

import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import com.atamanahmet.beamlink.common.exception.InvalidRequestException;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Pure idle expiry rule. Idle time counts only while the app runs.
 */
public final class IdleExpiryRule {

    public static final int TICK_MINUTES = 15;
    public static final int DEFAULT_HOURS = 24;
    public static final List<Integer> CHOICE_HOURS = List.of(12, 24, 72, 168, 720);

    private IdleExpiryRule() {}

    /**
     * One file of a transfer. groupId is null for a single file.
     */
    public record Entry(UUID transferId, UUID groupId, TransferStatus status, int idleMinutes) {}

    /**
     * Ids of unfinished files that are due. A group is judged as one unit:
     * its newest activity counts, and one paused file gives it the paused window.
     */
    public static Set<UUID> expired(Collection<Entry> entries, int runningHours, int pausedHours) {
        Set<UUID> due = new HashSet<>();
        entries.stream()
                .collect(Collectors.groupingBy(
                        e -> e.groupId() != null ? e.groupId() : e.transferId()))
                .values()
                .forEach(unit -> {
                    int idle = unit.stream().mapToInt(Entry::idleMinutes).min().orElse(0);
                    boolean paused = unit.stream()
                            .anyMatch(e -> e.status() == TransferStatus.PAUSED);
                    if (idle < (paused ? pausedHours : runningHours) * 60) {
                        return;
                    }
                    unit.stream()
                            .filter(e -> isUnfinished(e.status()))
                            .forEach(e -> due.add(e.transferId()));
                });
        return due;
    }

    /**
     * Rejects hours that are not one of the choices.
     */
    public static int requireChoice(Integer hours) {
        if (hours == null || !CHOICE_HOURS.contains(hours)) {
            throw new InvalidRequestException(
                    "Expiry hours must be one of " + CHOICE_HOURS, "INVALID_SETTING");
        }
        return hours;
    }

    private static boolean isUnfinished(TransferStatus status) {
        return status == TransferStatus.ACTIVE
                || status == TransferStatus.PAUSED
                || status == TransferStatus.PENDING;
    }
}
