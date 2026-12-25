package com.leonardorozza.mvgrreparacionesbackend.observability;

import ch.qos.logback.classic.Level;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureBlockedException;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureBusyException;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.http.WorkshopClosureHttpExceptionHandler;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.export.ExportPackageException;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.export.http.ExportHttpExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** Failures that used to answer "unavailable", or nothing, without leaving any trace of why. */
class SilentFailuresTest {

    private final MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/exportaciones");
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @Test void anUnexpectedExportFailureIsAnErrorWithItsStack() {
        try (var log = new LogCapture(ExportHttpExceptionHandler.class)) {
            var answer = new ExportHttpExceptionHandler().handle(new IllegalStateException("Juan Pérez"), request, response);
            assertThat(answer.getStatusCode().value()).isEqualTo(503);
            assertThat(log.only().getLevel()).isEqualTo(Level.ERROR);
            assertThat(log.only().getThrowableProxy()).isNotNull();
            assertThat(log.only().getFormattedMessage()).contains("/api/exportaciones").doesNotContain("Juan");
        }
    }

    /** The package failure hides its cause on purpose; it still remembers where it came from. */
    @Test void aKnownExportFailureSaysWhereItStarted() {
        var failure = new ExportPackageException(ExportPackageException.Code.UNAVAILABLE, new IllegalStateException("Juan Pérez"));
        assertThat(failure).hasNoCause();
        try (var log = new LogCapture(ExportHttpExceptionHandler.class)) {
            new ExportHttpExceptionHandler().handle(failure, request, response);
            assertThat(log.only().getLevel()).isEqualTo(Level.WARN);
            assertThat(log.only().getFormattedMessage()).contains("origen: IllegalStateException").doesNotContain("Juan");
        }
    }

    @Test void aRefusalOfTheExportIsNotAFailure() {
        try (var log = new LogCapture(ExportHttpExceptionHandler.class)) {
            new ExportHttpExceptionHandler().handle(new WorkshopClosureBlockedException(), request, response);
            assertThat(log.events()).isEmpty();
        }
    }

    @Test void anUnexpectedClosureFailureIsAnErrorWithItsStack() {
        try (var log = new LogCapture(WorkshopClosureHttpExceptionHandler.class)) {
            var handler = new WorkshopClosureHttpExceptionHandler();
            handler.handle(new IllegalStateException("Juan Pérez"), request, response);
            assertThat(log.only().getLevel()).isEqualTo(Level.ERROR);
            assertThat(log.only().getThrowableProxy()).isNotNull();
            handler.handle(new WorkshopClosureBusyException(), request, response);
            assertThat(log.events().get(1).getLevel()).isEqualTo(Level.WARN);
        }
    }

    @Test void aHiddenFailureSaysWhatWasBeingDoneAndWhyButNotItsText() {
        try (var log = new LogCapture(HiddenFailure.class)) {
            HiddenFailure.note("Subir una foto", new IllegalStateException("Juan Pérez"));
            assertThat(log.only().getLevel()).isEqualTo(Level.WARN);
            assertThat(log.only().getFormattedMessage())
                    .startsWith("Subir una foto: no se pudo completar (causa: IllegalStateException en SilentFailuresTest.");
        }
    }
}
