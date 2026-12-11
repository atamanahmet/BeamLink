package com.atamanahmet.beamlink.common.service;

import com.atamanahmet.beamlink.common.exception.TransferProtocolException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NewIdRuleTest {

    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();

    @Test
    void acceptsUnknownIds() {
        assertThatCode(() -> NewIdRule.require(List.of(first, second), id -> false))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsStoredId() {
        assertThatThrownBy(() -> NewIdRule.require(List.of(first, second), second::equals))
                .isInstanceOf(TransferProtocolException.class);
    }

    @Test
    void rejectsIdListedTwice() {
        assertThatThrownBy(() -> NewIdRule.require(List.of(first, first), id -> false))
                .isInstanceOf(TransferProtocolException.class);
    }
}
