package br.dev.kauan.reservalabs.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.dev.kauan.reservalabs.common.Exceptions.BadRequestException;
import br.dev.kauan.reservalabs.common.Exceptions.PreconditionFailedException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class ETagsAndCorrelationTest {

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"*", "\"4\"", "W/\"4\"", "4"})
    void ifMatchAcceptsTheCurrentVersionOrNoHeader(String ifMatch) {
        assertThatCode(() -> ETags.checkIfMatch(ifMatch, 4)).doesNotThrowAnyException();
    }

    @Test
    void staleIfMatchIsAPreconditionFailureWithTheCurrentVersion() {
        assertThatThrownBy(() -> ETags.checkIfMatch("\"3\"", 4))
                .isInstanceOf(PreconditionFailedException.class)
                .extracting(ex -> ((PreconditionFailedException) ex).getProperties().get("currentVersion"))
                .isEqualTo(4L);
        assertThatThrownBy(() -> ETags.checkIfMatch("\"v3\"", 4)).isInstanceOf(BadRequestException.class);
    }

    @ParameterizedTest(name = "If-None-Match {0} -> {1}")
    @CsvSource(delimiter = '|', value = {
            "\"2\"|true",
            "\"1\", \"2\"|true",
            "W/\"2\"|true",
            "*|true",
            "\"3\"|false",
            "''|false",
    })
    void ifNoneMatchComparesWithTheCurrentVersion(String header, boolean expected) {
        assertThat(ETags.matches(header, 2)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"order-sync-42", "abc.DEF_123"})
    void safeCorrelationIdsAreKept(String id) {
        assertThat(CorrelationIdFilter.sanitize(id)).isEqualTo(id);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"has space", "line\nbreak", "<script>", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
    void unsafeCorrelationIdsAreReplacedByAUuid(String id) {
        assertThatCode(() -> UUID.fromString(CorrelationIdFilter.sanitize(id))).doesNotThrowAnyException();
    }
}
