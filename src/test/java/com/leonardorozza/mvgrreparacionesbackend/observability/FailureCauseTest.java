package com.leonardorozza.mvgrreparacionesbackend.observability;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpServerErrorException;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

class FailureCauseTest {

    @Test void namesTheChainTheSqlStateAndOurCodeWithoutAnyMessage() {
        var failure = new DuplicateKeyException("insert Juan Pérez 1155554444",
                new SQLException("Key (telefono)=(1155554444)", "23505"));
        assertThat(FailureCause.of(failure))
                .startsWith("DuplicateKeyException < SQLException[23505] en FailureCauseTest.namesTheChain")
                .doesNotContain("Juan", "1155554444", "telefono");
    }

    @Test void namesTheAnswerOfAProvider() {
        assertThat(FailureCause.of(HttpServerErrorException.create(HttpStatus.SERVICE_UNAVAILABLE, "private", null, null, null)))
                .contains("[503]").doesNotContain("private");
    }

    /** Some failures drop their cause on purpose: they keep this text instead. */
    @Test void continuesThroughAFailureThatHidItsCause() {
        class Hidden extends RuntimeException implements FailureCause.Origin {
            @Override public String origin() { return "SQLTimeoutException en Export.read:10"; }
        }
        assertThat(FailureCause.of(new Hidden())).contains("Hidden").endsWith("; origen: SQLTimeoutException en Export.read:10");
    }

    @Test void aLoopOrAnEmptyFailureIsHarmless() {
        var first = new IllegalStateException("a");
        var second = new IllegalStateException("b", first);
        first.initCause(second);
        assertThat(FailureCause.of(first)).startsWith("IllegalStateException < IllegalStateException en ");
        assertThat(FailureCause.of(null)).isEqualTo("sin causa");
    }
}
