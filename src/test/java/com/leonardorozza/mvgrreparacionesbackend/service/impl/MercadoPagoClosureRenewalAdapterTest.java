package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.mercadopago.MercadoPagoProperties;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.ClosureRenewalPort;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.ClosureRenewalPort.State;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.ClosureRenewalPort.Target;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureEffectWorker;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureRenewalScheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Closing the account must leave no charge behind, and must never touch a subscription that is not ours. */
class MercadoPagoClosureRenewalAdapterTest {
    private static final String URL = "https://api.mercadopago.test/preapproval/pre-1";
    private static final Target TARGET = new Target(UUID.randomUUID(), 11L, "ofx_1", "pre-1");

    private MockRestServiceServer server;
    private MercadoPagoClosureRenewalAdapter adapter;

    @BeforeEach
    void setUp() {
        var properties = new MercadoPagoProperties();
        properties.setAccessToken("TEST-token");
        properties.setCollectorId(1L);
        properties.setApplicationId(2L);
        var builder = RestClient.builder().baseUrl("https://api.mercadopago.test");
        server = MockRestServiceServer.bindTo(builder).build();
        adapter = new MercadoPagoClosureRenewalAdapter(new MercadoPagoPreapprovalClient(
                properties, builder.build(), new MercadoPagoResponseValidator(properties)));
    }

    @ParameterizedTest
    @CsvSource({"authorized,ACTIVE", "paused,ACTIVE", "pending,ACTIVE", "cancelled,CANCELED", "canceled,CANCELED",
            "finished,UNCERTAIN"})
    void readsWhatMercadoPagoHas(String remote, State expected) {
        server.expect(requestTo(URL)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(body(remote, 1), MediaType.APPLICATION_JSON));
        var observed = adapter.inspect(TARGET);
        assertThat(observed.state()).isEqualTo(expected);
        assertThat(observed.externalId()).isEqualTo("pre-1");
        assertThat(observed.externalReference()).isEqualTo("ofx_1");
        server.verify();
    }

    @Test
    void cancelsWhateverThePriceIs() {
        server.expect(requestTo(URL)).andExpect(method(HttpMethod.PUT))
                .andExpect(content().json("{\"status\":\"cancelled\"}", true))
                .andRespond(withSuccess(body("cancelled", 1), MediaType.APPLICATION_JSON));
        assertThat(adapter.cancel(TARGET).state()).isEqualTo(State.CANCELED);
        server.verify();
    }

    @Test
    void anUnavailableProviderIsRetriedAndNeverReportedAsCancelled() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertThat(adapter.inspect(TARGET).state()).isEqualTo(State.RETRYABLE);
        server.reset();
        server.expect(requestTo(URL)).andExpect(method(HttpMethod.PUT))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(requestTo(URL)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(body("authorized", 1), MediaType.APPLICATION_JSON));
        assertThat(adapter.cancel(TARGET).state()).isEqualTo(State.RETRYABLE);
        server.verify();
    }

    @Test
    void aSubscriptionOfAnotherAccountIsNeverConfirmed() {
        server.expect(requestTo(URL)).andRespond(withSuccess(body("cancelled", 99), MediaType.APPLICATION_JSON));
        assertThat(adapter.inspect(TARGET).state()).isEqualTo(State.RETRYABLE);
        server.verify();
    }

    /** Without the integration there is nothing to cancel, and with it closing an account must always reach it. */
    @Test
    void itIsInstalledTogetherWithItsScheduleOnlyWhileMercadoPagoIsEnabled() {
        var context = new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                .withBean(MercadoPagoPreapprovalClient.class, () -> org.mockito.Mockito.mock(MercadoPagoPreapprovalClient.class))
                .withBean(WorkshopClosureEffectWorker.class, () -> org.mockito.Mockito.mock(WorkshopClosureEffectWorker.class))
                .withUserConfiguration(MercadoPagoClosureRenewalAdapter.class, WorkshopClosureRenewalScheduler.class);
        context.run(off -> assertThat(off).doesNotHaveBean(ClosureRenewalPort.class)
                .doesNotHaveBean(WorkshopClosureRenewalScheduler.class));
        context.withPropertyValues("mercadopago.enabled=true").run(on -> assertThat(on)
                .hasSingleBean(ClosureRenewalPort.class).hasSingleBean(WorkshopClosureRenewalScheduler.class));
    }

    private static String body(String status, int collector) {
        return """
                {"id":"pre-1","status":"%s","external_reference":"ofx_1","collector_id":%d,"application_id":2,
                 "auto_recurring":{"transaction_amount":12345,"currency_id":"ARS"}}
                """.formatted(status, collector);
    }
}
