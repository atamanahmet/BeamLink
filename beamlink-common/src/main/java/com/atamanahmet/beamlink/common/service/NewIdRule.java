package com.atamanahmet.beamlink.common.service;

import com.atamanahmet.beamlink.common.exception.TransferProtocolException;
import org.springframework.http.HttpStatus;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * A sender picks the ids it registers, so a known id would overwrite a record.
 */
public final class NewIdRule {

    private NewIdRule() {}

    /**
     * Rejects an id that is already stored or listed twice.
     */
    public static void require(Collection<UUID> ids, Predicate<UUID> stored) {
        Set<UUID> seen = new HashSet<>();
        for (UUID id : ids) {
            if (!seen.add(id) || stored.test(id)) {
                throw new TransferProtocolException(
                        "TRANSFER_ID_TAKEN", "Transfer id already used", HttpStatus.CONFLICT);
            }
        }
    }
}
