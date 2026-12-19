package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Ganancias stage 3: the dollar rate in use and the markup, ADMIN only. */
class PreciosConfigTests extends IntegrationTestBase {

    private static final String URL = "/api/precios/config";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private BusinessCalendar calendar;

    private record Fx(String admin, String employee) { }

    @BeforeEach
    @AfterEach
    void cleanRates() {
        jdbc.update("DELETE FROM dolar_cotizacion");
    }

    private Fx fixture() throws Exception {
        String u = UUID.randomUUID().toString();
        String admin = registrar("Taller Precios " + u, "pre-" + u + "@test.com");
        activarPro(admin);
        String email = "emp-" + u + "@test.com";
        authPost("/api/usuarios", admin, json(Map.of(
                "username", "Empleado", "email", email, "password", "secret123")))
                .andExpect(status().isCreated());
        verificarEmail(email);
        return new Fx(admin, login(email, "secret123"));
    }

    private void rate(LocalDate day, String value) {
        jdbc.update("INSERT INTO dolar_cotizacion (fecha, valor, actualizado_at) VALUES (?, ?, CURRENT_TIMESTAMP)",
                day, new java.math.BigDecimal(value));
    }

    private JsonNode config(String token) throws Exception {
        return node(authGet(URL, token).andExpect(status().isOk()));
    }

    private JsonNode save(String token, Object own, Object markup) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("dolarPropio", own);
        body.put("recargo", markup);
        return node(authPut(URL, token, json(body)).andExpect(status().isOk()));
    }

    private org.springframework.test.web.servlet.ResultActions saveRaw(String token, Object own, Object markup)
            throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("dolarPropio", own);
        body.put("recargo", markup);
        return authPut(URL, token, json(body));
    }

    private LocalDate today() {
        return calendar.hoy();
    }

    // ---------------------------------------------------------------- access

    @Test
    void anEmployeeAndAnAnonymousCallerCannotReadOrChangeTheSettings() throws Exception {
        Fx f = fixture();
        authGet(URL, f.employee()).andExpect(status().isForbidden());
        saveRaw(f.employee(), 1500, 40).andExpect(status().isForbidden());
        mvc.perform(get(URL)).andExpect(status().isForbidden()); // anonymous callers get 403 in this app;

        assertThat(config(f.admin()).get("recargo").isNull()).isTrue(); // the employee's attempt changed nothing
    }

    // ---------------------------------------------------------------- reading

    @Test
    void withoutAnyRateTheSettingsAreEmpty() throws Exception {
        JsonNode c = config(fixture().admin());

        assertThat(c.get("dolar").isNull()).isTrue();
        assertThat(c.get("dolarOficial").isNull()).isTrue();
        assertThat(c.get("dolarPropio").isNull()).isTrue();
        assertThat(c.get("recargo").isNull()).isTrue();
    }

    @Test
    void theLastPublishedDayIsTheOfficialRateInUse() throws Exception {
        Fx f = fixture();
        rate(today().minusDays(3), "1600.50");
        rate(today().minusDays(1), "1649.18");
        rate(today().minusDays(2), "1650");

        JsonNode c = config(f.admin());

        assertThat(c.at("/dolar/origen").asText()).isEqualTo("OFICIAL");
        assertThat(c.at("/dolar/valor").decimalValue()).isEqualByComparingTo("1649.18");
        assertThat(c.at("/dolar/fecha").asText()).isEqualTo(today().minusDays(1).toString());
        assertThat(c.at("/dolar/desactualizado").asBoolean()).isFalse();
        assertThat(c.at("/dolarOficial/valor").decimalValue()).isEqualByComparingTo("1649.18");
        assertThat(c.at("/dolarOficial/fecha").asText()).isEqualTo(today().minusDays(1).toString());
    }

    @Test
    void theOfficialRateIsOutdatedOnlyAfterSevenDays() throws Exception {
        Fx f = fixture();
        rate(today().minusDays(7), "1649.18");
        assertThat(config(f.admin()).at("/dolar/desactualizado").asBoolean()).isFalse();

        jdbc.update("DELETE FROM dolar_cotizacion");
        rate(today().minusDays(8), "1649.18");
        assertThat(config(f.admin()).at("/dolar/desactualizado").asBoolean()).isTrue();
    }

    // ---------------------------------------------------------------- own rate and markup

    @Test
    void anOwnRateWinsAndIsNeverOutdatedAndClearingGoesBackToTheOfficialOne() throws Exception {
        Fx f = fixture();
        rate(today().minusDays(30), "1649.18");

        JsonNode c = save(f.admin(), 1500.5, 40);

        assertThat(c.at("/dolar/origen").asText()).isEqualTo("PROPIO");
        assertThat(c.at("/dolar/valor").decimalValue()).isEqualByComparingTo("1500.5");
        assertThat(c.at("/dolar/fecha").asText()).isEqualTo(today().toString());
        assertThat(c.at("/dolar/desactualizado").asBoolean()).isFalse();
        assertThat(c.get("dolarPropio").decimalValue()).isEqualByComparingTo("1500.5");
        assertThat(c.get("recargo").decimalValue()).isEqualByComparingTo("40");
        assertThat(c.at("/dolarOficial/valor").decimalValue()).isEqualByComparingTo("1649.18");
        assertThat(c.at("/dolarOficial/fecha").asText()).isEqualTo(today().minusDays(30).toString());

        JsonNode cleared = save(f.admin(), null, null);

        assertThat(cleared.at("/dolar/origen").asText()).isEqualTo("OFICIAL");
        assertThat(cleared.at("/dolar/desactualizado").asBoolean()).isTrue();
        assertThat(cleared.get("dolarPropio").isNull()).isTrue();
        assertThat(cleared.get("recargo").isNull()).isTrue();
    }

    @Test
    void sendingTheSameOwnRateKeepsItsDateAndAnotherOneRestartsIt() throws Exception {
        Fx f = fixture();
        save(f.admin(), 1500, 40);
        jdbc.update("UPDATE talleres SET dolar_propio_fecha = ? WHERE dolar_propio IS NOT NULL AND recargo = 40",
                LocalDate.of(2026, 1, 5));

        JsonNode same = save(f.admin(), 1500.00, 25); // only the markup changed
        assertThat(same.at("/dolar/fecha").asText()).isEqualTo("2026-01-05");
        assertThat(same.get("recargo").decimalValue()).isEqualByComparingTo("25");

        JsonNode other = save(f.admin(), 1510, 25);
        assertThat(other.at("/dolar/fecha").asText()).isEqualTo(today().toString());
    }

    @Test
    void theLimitsAreEnforcedWithSimpleMessages() throws Exception {
        Fx f = fixture();
        for (Object bad : new Object[] {0.99, 0, -5, 10000, 1500.123}) {
            saveRaw(f.admin(), bad, null).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("dolarPropio")));
        }
        for (Object bad : new Object[] {-0.01, 1000.01, 40.123}) {
            saveRaw(f.admin(), null, bad).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("recargo")));
        }
        assertThat(save(f.admin(), 1, 0).get("dolarPropio").decimalValue()).isEqualByComparingTo("1");
        JsonNode top = save(f.admin(), 9999.99, 1000);
        assertThat(top.get("dolarPropio").decimalValue()).isEqualByComparingTo("9999.99");
        assertThat(top.get("recargo").decimalValue()).isEqualByComparingTo("1000");
    }

    @Test
    void theSettingsBelongToEachWorkshop() throws Exception {
        Fx a = fixture();
        Fx b = fixture();
        rate(today().minusDays(1), "1649.18");
        save(a.admin(), 1500, 40);

        JsonNode other = config(b.admin());

        assertThat(other.at("/dolar/origen").asText()).isEqualTo("OFICIAL");
        assertThat(other.get("dolarPropio").isNull()).isTrue();
        assertThat(other.get("recargo").isNull()).isTrue();
    }
}
