package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.leonardorozza.mvgrreparacionesbackend.observability.LogCapture;
import com.leonardorozza.mvgrreparacionesbackend.observability.RequestLogFilter;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The real filters and controllers: who asked, where, and nothing that belongs to a customer. */
class SupportCodeFlowTests extends IntegrationTestBase {

    @Autowired private WebApplicationContext application;
    @Autowired private FilterChainProxy security;
    @Autowired private RequestLogFilter requestLog;
    private MockMvc web;

    @BeforeEach void withTheLogFilter() {
        web = MockMvcBuilders.webAppContextSetup(application).addFilters(requestLog, security).build();
    }

    @Test void aSignedInRequestSaysWhichWorkshopAndUser() throws Exception {
        String token = registrar("Taller registros", "registros@example.com");
        try (var log = new LogCapture(RequestLogFilter.class)) {
            web.perform(get("/api/clientes/999999?buscar=Juan").header("Authorization", "Bearer " + token))
                    .andExpect(status().isNotFound()).andExpect(header().exists("X-Support-Code"));
            var line = log.only();
            assertThat(line.getFormattedMessage()).startsWith("GET /api/clientes/{id} 404 en ").doesNotContain("Juan", "999999");
            assertThat(line.getMDCPropertyMap().get("workshopId")).matches("\\d+");
            assertThat(line.getMDCPropertyMap().get("userId")).matches("\\d+");
        }
    }

    @Test void aTrackingCodeNeverReachesTheLog() throws Exception {
        try (var log = new LogCapture(RequestLogFilter.class)) {
            web.perform(get("/api/seguimiento/ZZ99ZZ99")).andExpect(header().exists("X-Support-Code"));
            assertThat(log.only().getFormattedMessage()).contains("/api/seguimiento/{codigo}").doesNotContain("ZZ99ZZ99");
        }
    }

    @Test void theWebCanReadTheCode() throws Exception {
        web.perform(get("/api/seguimiento/ZZ99ZZ99").header("Origin", "http://localhost:5173"))
                .andExpect(header().string("Access-Control-Expose-Headers", org.hamcrest.Matchers.containsString("X-Support-Code")));
    }

    @Test void aRequestWithoutPermissionAlsoCarriesACode() throws Exception {
        try (var log = new LogCapture(RequestLogFilter.class)) {
            web.perform(get("/api/clientes")).andExpect(status().isForbidden()).andExpect(header().exists("X-Support-Code"));
            assertThat(log.only().getMDCPropertyMap()).doesNotContainKeys("workshopId", "userId");
        }
    }
}
