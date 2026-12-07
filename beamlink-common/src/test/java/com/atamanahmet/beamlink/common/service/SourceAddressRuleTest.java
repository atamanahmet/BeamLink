package com.atamanahmet.beamlink.common.service;

import com.atamanahmet.beamlink.common.exception.InvalidRequestException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SourceAddressRuleTest {

    @ParameterizedTest
    @CsvSource(value = {"null,9000", "'  ',9000", "10.0.0.5,null", "10.0.0.5,0", "10.0.0.5,65536"},
            nullValues = "null")
    void shouldRejectUnusableAddress(String ip, Integer port) {
        assertThatThrownBy(() -> SourceAddressRule.requireValid(ip, port))
                .isInstanceOf(InvalidRequestException.class);
    }

    @ParameterizedTest
    @CsvSource({"10.0.0.5,1", "10.0.0.5,65535"})
    void shouldAcceptPortBounds(String ip, Integer port) {
        assertThatCode(() -> SourceAddressRule.requireValid(ip, port)).doesNotThrowAnyException();
    }
}
