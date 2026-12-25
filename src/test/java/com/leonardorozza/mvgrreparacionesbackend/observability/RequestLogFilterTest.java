package com.leonardorozza.mvgrreparacionesbackend.observability;

import ch.qos.logback.classic.Level;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;

import java.util.HashSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestLogFilterTest {

    private final RequestLogFilter filter = new RequestLogFilter();
    private final MockHttpServletResponse response = new MockHttpServletResponse();
    private LogCapture log;

    @BeforeEach void listen() { log = new LogCapture(RequestLogFilter.class); }
    @AfterEach void stop() { log.close(); MDC.clear(); }

    @Test void everyAnswerCarriesACodeThatIsAlsoInTheLog() throws Exception {
        var request = request("GET", "/api/clientes/41", "/api/clientes/{id}");
        var during = new String[1];
        filter.doFilter(request, response, (req, res) -> {
            during[0] = MDC.get("supportCode");
            LogContext.identify(7L, 3L);
        });

        String code = response.getHeader("X-Support-Code");
        assertThat(code).matches("[2-9A-HJKMNP-Z]{4}-[2-9A-HJKMNP-Z]{4}").isEqualTo(during[0]);
        var line = log.only();
        assertThat(line.getLevel()).isEqualTo(Level.INFO);
        assertThat(line.getMDCPropertyMap()).containsEntry("supportCode", code)
                .containsEntry("workshopId", "7").containsEntry("userId", "3");
        assertThat(line.getFormattedMessage()).startsWith("GET /api/clientes/{id} 200 en ").doesNotContain("41");
        assertThat(LogCapture.value(line, "route")).isEqualTo("/api/clientes/{id}");
        assertThat(LogCapture.value(line, "status")).isEqualTo(200);
        assertThat(LogCapture.value(line, "durationMs")).isInstanceOf(Long.class);
        assertThat(MDC.getCopyOfContextMap()).isNullOrEmpty();
    }

    /** Neither the code nor anything else a client sends may reach the log. */
    @Test void whatTheClientSendsIsNotTrusted() throws Exception {
        var request = request("GET", "/api/clientes", "/api/clientes");
        request.addHeader("X-Support-Code", "inventado\nlinea falsa");
        request.setQueryString("buscar=Juan");
        filter.doFilter(request, response, (req, res) -> { });
        assertThat(response.getHeader("X-Support-Code")).isNotEqualTo("inventado\nlinea falsa");
        assertThat(log.only().getFormattedMessage()).doesNotContain("inventado", "Juan");
    }

    @ParameterizedTest
    @CsvSource({
            "/api/seguimiento/AB12CD34,/api/seguimiento/*",
            "/api/seguimiento/AB12CD34/presupuesto/aprobar,/api/seguimiento/*",
            "/api/clientes,/api/clientes",
            "/AB12CD34/x,/*/x",
            "/,/"})
    void anAddressWithoutAControllerKeepsOnlyItsBeginning(String path, String expected) throws Exception {
        filter.doFilter(request("GET", path, null), response, (req, res) -> { });
        assertThat(LogCapture.value(log.only(), "route")).isEqualTo(expected);
    }

    @Test void aServerErrorStandsOutAndKeepsItsErrorCode() throws Exception {
        filter.doFilter(request("POST", "/api/ventas", "/api/ventas"), response, (req, res) -> {
            req.setAttribute(ApiErrorCodeAdvice.ATTRIBUTE, "EXPORTACION_NO_DISPONIBLE");
            ((jakarta.servlet.http.HttpServletResponse) res).setStatus(503);
        });
        assertThat(log.only().getLevel()).isEqualTo(Level.WARN);
        assertThat(LogCapture.value(log.only(), "errorCode")).isEqualTo("EXPORTACION_NO_DISPONIBLE");
    }

    @Test void aFailureThatNobodyHandledIsLoggedWithTheCodeAndStillFails() {
        FilterChain broken = (req, res) -> { throw new IllegalStateException("privado"); };
        assertThatThrownBy(() -> filter.doFilter(request("GET", "/api/x", "/api/x"), response, broken))
                .isInstanceOf(IllegalStateException.class);
        assertThat(log.events()).hasSize(2);
        assertThat(log.events().getFirst().getLevel()).isEqualTo(Level.ERROR);
        assertThat(log.events().getFirst().getThrowableProxy()).isNotNull();
        assertThat(log.events().getFirst().getMDCPropertyMap()).containsKey("supportCode");
        assertThat(LogCapture.value(log.events().get(1), "status")).isEqualTo(500);
        assertThat(MDC.getCopyOfContextMap()).isNullOrEmpty();
    }

    /** Somebody closed the page or lost the signal: not our failure. */
    @Test void aClientThatLeavesIsNotAnError() {
        FilterChain left = (req, res) -> { throw new java.io.IOException("Broken pipe"); };
        assertThatThrownBy(() -> filter.doFilter(request("GET", "/api/x", "/api/x"), response, left)).isInstanceOf(java.io.IOException.class);
        assertThat(log.events().getFirst().getLevel()).isEqualTo(Level.INFO);
    }

    /** They repeat all day and say nothing, unless they fail. */
    @Test void healthChecksAndPreflightsAreNotLoggedWhenTheyWork() throws Exception {
        filter.doFilter(request("GET", "/actuator/health", null), response, (req, res) -> { });
        filter.doFilter(request("OPTIONS", "/api/clientes", null), new MockHttpServletResponse(), (req, res) -> { });
        assertThat(log.events()).isEmpty();
        filter.doFilter(request("GET", "/actuator/health", null), new MockHttpServletResponse(),
                (req, res) -> ((jakarta.servlet.http.HttpServletResponse) res).setStatus(503));
        assertThat(log.events()).hasSize(1);
    }

    @Test void codesDoNotRepeat() {
        var codes = new HashSet<String>();
        for (int i = 0; i < 20_000; i++) codes.add(SupportCode.next());
        assertThat(codes).hasSize(20_000);
    }

    @Test void workLeftForLaterKeepsTheCodeAndLeavesTheThreadClean() throws Exception {
        MDC.put("supportCode", "AAAA-BBBB");
        MDC.put("other", "private");
        var seen = new String[2];
        Runnable later = new LogContextConfiguration().logContextTaskDecorator().decorate(() -> {
            seen[0] = MDC.get("supportCode");
            seen[1] = MDC.get("other");
        });
        var left = new String[1];
        var thread = new Thread(() -> { later.run(); left[0] = MDC.get("supportCode"); });
        thread.start();
        thread.join();
        assertThat(seen).containsExactly("AAAA-BBBB", null);
        assertThat(left[0]).isNull();
    }

    private static MockHttpServletRequest request(String method, String path, String pattern) {
        var request = new MockHttpServletRequest(method, path);
        if (pattern != null) request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, pattern);
        return request;
    }
}
