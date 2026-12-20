package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Ganancias stage 2: delivered repairs of a month, their profit and the comparison against inflation. */
class GananciaMensualTests extends IntegrationTestBase {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private BusinessCalendar calendar;

    private record Fx(String admin, String employee) { }

    private int phone = 0;

    private Fx fixture() throws Exception {
        return fixture(UUID.randomUUID().toString());
    }

    private Fx fixture(String u) throws Exception {
        String admin = registrar("Taller Mes " + u, "mes-" + u + "@test.com");
        activarPro(admin);
        String email = "emp-" + u + "@test.com";
        authPost("/api/usuarios", admin, json(Map.of(
                "username", "Empleado", "email", email, "password", "secret123")))
                .andExpect(status().isCreated());
        verificarEmail(email);
        return new Fx(admin, login(email, "secret123"));
    }

    private YearMonth thisMonth() {
        return YearMonth.from(calendar.hoy());
    }

    /** A repair that ends up delivered on {@code entrega} charging {@code precioFinal} plus the given parts. */
    private long delivered(String token, LocalDate entrega, int precioFinal, Integer... costs) throws Exception {
        long id = node(authPost("/api/reparaciones/ingreso-rapido", token, json(Map.of(
                "clienteNombre", "C", "clienteTelefono", "1155" + (100000 + phone++),
                "equipoMarca", "Samsung", "equipoModelo", "A32", "descripcionProblema", "no carga")))
                .andExpect(status().isCreated())).at("/reparacion/id").asLong();
        for (Integer cost : costs) {
            Map<String, Object> part = new HashMap<>(Map.of(
                    "nombre", "Parte", "precio", 0, "reparacionId", id, "cantidad", 1));
            if (cost != null) part.put("costo", cost);
            authPost("/api/repuestos", token, json(part)).andExpect(status().isCreated());
        }
        jdbc.update("UPDATE reparaciones SET estado='ENTREGADO', precio_final=?, fecha_entrega=? WHERE id=?",
                precioFinal, entrega, id);
        return id;
    }

    private void inflation(YearMonth month, String value) {
        jdbc.update("DELETE FROM inflacion_mensual WHERE mes = ?", month.atDay(1));
        if (value != null) {
            jdbc.update("INSERT INTO inflacion_mensual (mes, valor, actualizado_at) VALUES (?, ?, CURRENT_TIMESTAMP)",
                    month.atDay(1), new java.math.BigDecimal(value));
        }
    }

    private JsonNode month(String token, String mes) throws Exception {
        return node(authGet("/api/ganancias" + (mes == null ? "" : "?mes=" + mes), token)
                .andExpect(status().isOk()));
    }

    // ---------------------------------------------------------------- month and scope

    @Test
    void aRepairBelongsToTheMonthOfItsDeliveryDateAndBoundariesAreExact() throws Exception {
        Fx f = fixture();
        YearMonth m = thisMonth().minusMonths(3);
        delivered(f.admin(), m.atDay(1), 1000);
        delivered(f.admin(), m.atEndOfMonth(), 2000);
        delivered(f.admin(), m.minusMonths(1).atEndOfMonth(), 4000);
        delivered(f.admin(), m.plusMonths(1).atDay(1), 8000);

        JsonNode r = month(f.admin(), m.toString());

        assertThat(r.get("mes").asText()).isEqualTo(m.toString());
        assertThat(r.get("reparaciones").asInt()).isEqualTo(2);
        assertThat(r.get("total").decimalValue()).isEqualByComparingTo("3000");
        assertThat(r.get("anterior").get("mes").asText()).isEqualTo(m.minusMonths(1).toString());
        assertThat(r.get("anterior").get("reparaciones").asInt()).isEqualTo(1);
    }

    @Test
    void onlyDeliveredRepairsCountAndAnotherWorkshopNeverLeaks() throws Exception {
        Fx f = fixture();
        Fx other = fixture();
        YearMonth m = thisMonth().minusMonths(2);
        long ready = delivered(f.admin(), m.atDay(5), 1000);
        jdbc.update("UPDATE reparaciones SET estado='COMPLETADO' WHERE id=?", ready);
        long cancelled = delivered(f.admin(), m.atDay(5), 1000);
        jdbc.update("UPDATE reparaciones SET estado='CANCELADO' WHERE id=?", cancelled);
        delivered(f.admin(), m.atDay(6), 500);
        delivered(other.admin(), m.atDay(6), 70000);

        JsonNode r = month(f.admin(), m.toString());

        assertThat(r.get("reparaciones").asInt()).isEqualTo(1);
        assertThat(r.get("total").decimalValue()).isEqualByComparingTo("500");
    }

    @Test
    void anEmployeeIsForbidden() throws Exception {
        Fx f = fixture();

        authGet("/api/ganancias", f.employee()).andExpect(status().isForbidden());
    }

    @Test
    void theDefaultMonthIsTheCurrentOneAndIsNotCompared() throws Exception {
        Fx f = fixture();
        delivered(f.admin(), calendar.hoy(), 1000);

        JsonNode r = month(f.admin(), null);

        assertThat(r.get("mes").asText()).isEqualTo(thisMonth().toString());
        assertThat(r.get("enCurso").asBoolean()).isTrue();
        assertThat(r.get("reparaciones").asInt()).isEqualTo(1);
        assertThat(r.get("comparacion").isNull()).isTrue();
        assertThat(r.get("sinComparacion").asText()).isEqualTo("MES_EN_CURSO");
    }

    @Test
    void aMalformedFutureOrTooOldMonthIsRejected() throws Exception {
        Fx f = fixture();

        for (String bad : new String[] {
                "2026-13", "2026-1", "26-01", "abc", "2026-01-15", "", thisMonth().plusMonths(1).toString(), "2019-12"}) {
            JsonNode error = node(authGet("/api/ganancias?mes=" + bad, f.admin())
                    .andExpect(status().isBadRequest()));
            assertThat(error.get("message").asText()).as(bad).isNotBlank();
        }
        month(f.admin(), "2020-01");
    }

    // ---------------------------------------------------------------- profit

    @Test
    void aMissingCostLeavesTheRepairOutOfTheProfitAndListsIt() throws Exception {
        Fx f = fixture();
        YearMonth m = thisMonth().minusMonths(2);
        delivered(f.admin(), m.atDay(3), 1000, 300);
        long incomplete = delivered(f.admin(), m.atDay(4), 5000, 100, null, null);

        JsonNode r = month(f.admin(), m.toString());

        assertThat(r.get("reparaciones").asInt()).isEqualTo(2);
        assertThat(r.get("total").decimalValue()).isEqualByComparingTo("6000");
        assertThat(r.get("costoRepuestos").decimalValue()).isEqualByComparingTo("300");
        assertThat(r.get("ganancia").decimalValue()).isEqualByComparingTo("700");
        assertThat(r.get("sinCosto")).hasSize(1);
        JsonNode missing = r.get("sinCosto").get(0);
        assertThat(missing.get("id").asLong()).isEqualTo(incomplete);
        assertThat(missing.get("codigo").asText()).isNotBlank();
        assertThat(missing.get("equipo").asText()).isEqualTo("Samsung A32");
        assertThat(missing.get("repuestosSinCosto").asInt()).isEqualTo(2);
    }

    @Test
    void withNoCompleteRepairTheProfitIsNull() throws Exception {
        Fx f = fixture();
        YearMonth m = thisMonth().minusMonths(2);
        delivered(f.admin(), m.atDay(3), 1000, (Integer) null);

        JsonNode r = month(f.admin(), m.toString());

        assertThat(r.get("ganancia").isNull()).isTrue();
        assertThat(r.get("costoRepuestos").decimalValue()).isEqualByComparingTo("0");
        assertThat(r.get("sinCosto")).hasSize(1);
    }

    @Test
    void returnedPartsDoNotCount() throws Exception {
        Fx f = fixture();
        YearMonth m = thisMonth().minusMonths(2);
        long id = delivered(f.admin(), m.atDay(3), 1000, 300, null);
        jdbc.update("UPDATE repuestos SET stock_devuelto = TRUE WHERE reparacion_id = ? AND costo IS NULL", id);

        JsonNode r = month(f.admin(), m.toString());

        assertThat(r.get("sinCosto")).isEmpty();
        assertThat(r.get("costoRepuestos").decimalValue()).isEqualByComparingTo("300");
        assertThat(r.get("ganancia").decimalValue()).isEqualByComparingTo("700");
    }

    // ---------------------------------------------------------------- comparison

    @Test
    void contractExampleComparesAgainstThePreviousMonthInThisMonthsMoney() throws Exception {
        Fx f = fixture();
        YearMonth m = thisMonth().minusMonths(2);
        inflation(m, "1.5");
        delivered(f.admin(), m.minusMonths(1).atDay(10), 800000, 300000);
        delivered(f.admin(), m.atDay(10), 900000, 310000);

        JsonNode r = month(f.admin(), m.toString());

        assertThat(r.get("sinComparacion").isNull()).isTrue();
        JsonNode c = r.get("comparacion");
        assertThat(c.get("inflacion").decimalValue()).isEqualByComparingTo("1.5");
        assertThat(c.at("/total/anteriorAjustado").decimalValue()).isEqualByComparingTo("812000.00");
        assertThat(c.at("/total/variacionReal").decimalValue()).isEqualByComparingTo("10.8");
        assertThat(c.at("/ganancia/anteriorAjustado").decimalValue()).isEqualByComparingTo("507500.00");
        assertThat(c.at("/ganancia/variacionReal").decimalValue()).isEqualByComparingTo("16.3");
        assertThat(r.at("/anterior/total").decimalValue()).isEqualByComparingTo("800000");
        assertThat(r.at("/anterior/ganancia").decimalValue()).isEqualByComparingTo("500000");
        assertThat(r.at("/anterior/sinCosto").asInt()).isZero();
    }

    @Test
    void aLossOrNonPositivePreviousProfitHasNoRealChange() throws Exception {
        Fx f = fixture();
        YearMonth m = thisMonth().minusMonths(2);
        inflation(m, "2");
        delivered(f.admin(), m.minusMonths(1).atDay(10), 100, 400);
        delivered(f.admin(), m.atDay(10), 1000, 100);

        JsonNode c = month(f.admin(), m.toString()).get("comparacion");

        assertThat(c.at("/ganancia/anteriorAjustado").decimalValue()).isEqualByComparingTo("-306.00");
        assertThat(c.at("/ganancia/variacionReal").isNull()).isTrue();
        assertThat(c.at("/total/variacionReal").decimalValue()).isNotNull();
    }

    @Test
    void theProfitIsComparedOnlyWhenBothMonthsHaveEveryCost() throws Exception {
        Fx f = fixture();
        YearMonth m = thisMonth().minusMonths(2);
        inflation(m, "1");
        delivered(f.admin(), m.minusMonths(1).atDay(10), 800, 100, null);
        delivered(f.admin(), m.atDay(10), 900, 100);

        JsonNode r = month(f.admin(), m.toString());

        assertThat(r.at("/anterior/sinCosto").asInt()).isEqualTo(1);
        assertThat(r.at("/comparacion/total/variacionReal").isNull()).isFalse();
        assertThat(r.at("/comparacion/ganancia").isNull()).isTrue();
    }

    @Test
    void noPreviousMonthMeansNoComparison() throws Exception {
        Fx f = fixture();
        YearMonth m = thisMonth().minusMonths(2);
        inflation(m, "1");
        delivered(f.admin(), m.atDay(10), 900);

        JsonNode r = month(f.admin(), m.toString());

        assertThat(r.get("comparacion").isNull()).isTrue();
        assertThat(r.get("sinComparacion").asText()).isEqualTo("SIN_MES_ANTERIOR");
        assertThat(r.at("/anterior/reparaciones").asInt()).isZero();
    }

    @Test
    void aMonthWithoutPublishedInflationIsPending() throws Exception {
        Fx f = fixture();
        YearMonth m = thisMonth().minusMonths(2);
        inflation(m, null);
        delivered(f.admin(), m.minusMonths(1).atDay(10), 800);
        delivered(f.admin(), m.atDay(10), 900);

        JsonNode r = month(f.admin(), m.toString());

        assertThat(r.get("comparacion").isNull()).isTrue();
        assertThat(r.get("sinComparacion").asText()).isEqualTo("INFLACION_PENDIENTE");
    }

    @Test
    void theReasonsAreCheckedInOrder() throws Exception {
        Fx f = fixture();
        YearMonth current = thisMonth();
        inflation(current, null);

        // Current month with no previous delivery and no inflation: the month in progress wins.
        assertThat(month(f.admin(), current.toString()).get("sinComparacion").asText()).isEqualTo("MES_EN_CURSO");

        // Closed month with neither a previous month nor inflation: the missing previous month wins.
        YearMonth m = current.minusMonths(2);
        inflation(m, null);
        delivered(f.admin(), m.atDay(10), 900);
        assertThat(month(f.admin(), m.toString()).get("sinComparacion").asText()).isEqualTo("SIN_MES_ANTERIOR");
    }

    // ---------------------------------------------------------------- estimated inflation

    private JsonNode estimate(String token, YearMonth m, String flag) throws Exception {
        return node(authGet("/api/ganancias?mes=" + m + (flag == null ? "" : "&inflacionEstimada=" + flag), token)
                .andExpect(status().isOk()));
    }

    /** Closed month without its own inflation, previous month published at 1.5 and both with deliveries. */
    private YearMonth pendingMonthWithPreviousRate(Fx f) throws Exception {
        YearMonth m = thisMonth().minusMonths(2);
        inflation(m, null);
        inflation(m.minusMonths(1), "1.5");
        delivered(f.admin(), m.minusMonths(1).atDay(10), 800000, 300000);
        delivered(f.admin(), m.atDay(10), 900000, 310000);
        return m;
    }

    @Test
    void anAvailableEstimateIsOfferedButNotAppliedUnlessRequested() throws Exception {
        Fx f = fixture();
        YearMonth m = pendingMonthWithPreviousRate(f);

        JsonNode r = estimate(f.admin(), m, null);

        assertThat(r.get("comparacion").isNull()).isTrue();
        assertThat(r.get("sinComparacion").asText()).isEqualTo("INFLACION_PENDIENTE");
        assertThat(r.at("/estimacionDisponible/mes").asText()).isEqualTo(m.minusMonths(1).toString());
        assertThat(r.at("/estimacionDisponible/inflacion").decimalValue()).isEqualByComparingTo("1.5");
        assertThat(estimate(f.admin(), m, "false").get("estimacionDisponible").isNull()).isFalse();
    }

    @Test
    void aRequestedEstimateComparesWithThePreviousMonthsRateAndSaysSo() throws Exception {
        Fx f = fixture();
        YearMonth m = pendingMonthWithPreviousRate(f);

        JsonNode r = estimate(f.admin(), m, "true");

        assertThat(r.get("sinComparacion").isNull()).isTrue();
        assertThat(r.get("estimacionDisponible").isNull()).isTrue();
        JsonNode c = r.get("comparacion");
        assertThat(c.get("estimada").asBoolean()).isTrue();
        assertThat(c.get("inflacionDe").asText()).isEqualTo(m.minusMonths(1).toString());
        // Same figures as the contract example computed with a published 1.5 %.
        assertThat(c.get("inflacion").decimalValue()).isEqualByComparingTo("1.5");
        assertThat(c.at("/total/anteriorAjustado").decimalValue()).isEqualByComparingTo("812000.00");
        assertThat(c.at("/total/variacionReal").decimalValue()).isEqualByComparingTo("10.8");
        assertThat(c.at("/ganancia/anteriorAjustado").decimalValue()).isEqualByComparingTo("507500.00");
        assertThat(c.at("/ganancia/variacionReal").decimalValue()).isEqualByComparingTo("16.3");
    }

    @Test
    void aPublishedInflationIsNeverEstimatedAndTheFlagsStayFalse() throws Exception {
        Fx f = fixture();
        YearMonth m = pendingMonthWithPreviousRate(f);
        inflation(m, "2");

        for (String flag : new String[] {null, "true"}) {
            JsonNode r = estimate(f.admin(), m, flag);
            assertThat(r.get("estimacionDisponible").isNull()).isTrue();
            assertThat(r.at("/comparacion/estimada").asBoolean()).isFalse();
            assertThat(r.at("/comparacion/inflacionDe").isNull()).isTrue();
            assertThat(r.at("/comparacion/inflacion").decimalValue()).isEqualByComparingTo("2");
        }
    }

    @Test
    void withoutThePreviousMonthsRateThereIsNothingToEstimateWith() throws Exception {
        Fx f = fixture();
        YearMonth m = pendingMonthWithPreviousRate(f);
        inflation(m.minusMonths(1), null);

        JsonNode r = estimate(f.admin(), m, "true");

        assertThat(r.get("estimacionDisponible").isNull()).isTrue();
        assertThat(r.get("comparacion").isNull()).isTrue();
        assertThat(r.get("sinComparacion").asText()).isEqualTo("INFLACION_PENDIENTE");
    }

    @Test
    void theMonthInProgressIsNeverEstimated() throws Exception {
        Fx f = fixture();
        YearMonth current = thisMonth();
        inflation(current, null);
        inflation(current.minusMonths(1), "1.5");
        delivered(f.admin(), current.minusMonths(1).atDay(1), 800);
        delivered(f.admin(), calendar.hoy(), 900);

        for (String flag : new String[] {null, "true"}) {
            JsonNode r = estimate(f.admin(), current, flag);
            assertThat(r.get("estimacionDisponible").isNull()).isTrue();
            assertThat(r.get("comparacion").isNull()).isTrue();
            assertThat(r.get("sinComparacion").asText()).isEqualTo("MES_EN_CURSO");
        }
    }

    @Test
    void aRangeIgnoresTheEstimateParameter() throws Exception {
        Fx f = fixture();
        pendingMonthWithPreviousRate(f);

        JsonNode r = node(authGet("/api/ganancias?desde=" + calendar.hoy().minusDays(40) + "&hasta="
                + calendar.hoy().minusDays(10) + "&inflacionEstimada=true", f.admin()).andExpect(status().isOk()));

        assertThat(r.get("sinComparacion").asText()).isEqualTo("RANGO");
        assertThat(r.get("comparacion").isNull()).isTrue();
        assertThat(r.get("estimacionDisponible").isNull()).isTrue();
    }

    @Test
    void anInvalidEstimateFlagIsRejected() throws Exception {
        Fx f = fixture();
        for (String flag : new String[] {"yes", "1", ""}) {
            JsonNode error = node(authGet("/api/ganancias?inflacionEstimada=" + flag, f.admin())
                    .andExpect(status().isBadRequest()));
            assertThat(error.get("code").asText()).isEqualTo("PARAMETRO_INVALIDO");
        }
    }

    // ---------------------------------------------------------------- range

    private JsonNode range(String token, LocalDate desde, LocalDate hasta) throws Exception {
        return node(authGet("/api/ganancias?desde=" + desde + "&hasta=" + hasta, token)
                .andExpect(status().isOk()));
    }

    private void assertRangeError(String token, String query, String code) throws Exception {
        JsonNode error = node(authGet("/api/ganancias" + query, token).andExpect(status().isBadRequest()));
        assertThat(error.get("code").asText()).as(query).isEqualTo(code);
        assertThat(error.get("message").asText()).as(query).isNotBlank().doesNotContain("plata");
    }

    @Test
    void aMonthResponseCarriesItsFirstAndLastDay() throws Exception {
        Fx f = fixture();
        YearMonth m = thisMonth().minusMonths(2);

        JsonNode r = month(f.admin(), m.toString());

        assertThat(r.get("desde").asText()).isEqualTo(m.atDay(1).toString());
        assertThat(r.get("hasta").asText()).isEqualTo(m.atEndOfMonth().toString());
        assertThat(month(f.admin(), null).get("desde").asText()).isEqualTo(thisMonth().atDay(1).toString());
    }

    @Test
    void aRangeCountsDeliveriesOnBothInclusiveEdgesAndNothingOutside() throws Exception {
        Fx f = fixture();
        Fx other = fixture();
        LocalDate desde = calendar.hoy().minusDays(40);
        LocalDate hasta = calendar.hoy().minusDays(10);
        delivered(f.admin(), desde, 1000, 100);
        delivered(f.admin(), hasta, 2000, 200);
        delivered(f.admin(), desde.minusDays(1), 4000);
        delivered(f.admin(), hasta.plusDays(1), 8000);
        delivered(other.admin(), desde.plusDays(3), 70000);
        long incomplete = delivered(f.admin(), desde.plusDays(5), 500, (Integer) null);

        JsonNode r = range(f.admin(), desde, hasta);

        assertThat(r.get("desde").asText()).isEqualTo(desde.toString());
        assertThat(r.get("hasta").asText()).isEqualTo(hasta.toString());
        assertThat(r.get("mes").isNull()).isTrue();
        assertThat(r.get("enCurso").asBoolean()).isFalse();
        assertThat(r.get("reparaciones").asInt()).isEqualTo(3);
        assertThat(r.get("total").decimalValue()).isEqualByComparingTo("3500");
        assertThat(r.get("costoRepuestos").decimalValue()).isEqualByComparingTo("300");
        assertThat(r.get("ganancia").decimalValue()).isEqualByComparingTo("2700");
        assertThat(r.get("sinCosto")).hasSize(1);
        assertThat(r.get("sinCosto").get(0).get("id").asLong()).isEqualTo(incomplete);
        assertThat(r.get("anterior").isNull()).isTrue();
        assertThat(r.get("comparacion").isNull()).isTrue();
        assertThat(r.get("sinComparacion").asText()).isEqualTo("RANGO");
    }

    @Test
    void aRangeEndingTodayIsInProgressAndASingleDayIsValid() throws Exception {
        Fx f = fixture();
        delivered(f.admin(), calendar.hoy(), 1000);

        JsonNode r = range(f.admin(), calendar.hoy(), calendar.hoy());

        assertThat(r.get("enCurso").asBoolean()).isTrue();
        assertThat(r.get("reparaciones").asInt()).isEqualTo(1);
    }

    @Test
    void aRangeMayCoverExactly366Days() throws Exception {
        Fx f = fixture();
        LocalDate hasta = calendar.hoy();

        range(f.admin(), hasta.minusDays(365), hasta);
        assertRangeError(f.admin(), "?desde=" + hasta.minusDays(366) + "&hasta=" + hasta, "RANGO_MUY_LARGO");
    }

    @Test
    void invalidRangesAreRejectedWithTheirCode() throws Exception {
        Fx f = fixture();
        LocalDate hoy = calendar.hoy();
        String past = hoy.minusDays(5).toString();

        assertRangeError(f.admin(), "?desde=" + hoy.minusDays(2) + "&hasta=" + hoy.minusDays(3), "RANGO_INVALIDO");
        assertRangeError(f.admin(), "?desde=" + past, "RANGO_INVALIDO");
        assertRangeError(f.admin(), "?hasta=" + past, "RANGO_INVALIDO");
        assertRangeError(f.admin(), "?desde=2026-02-30&hasta=" + past, "RANGO_INVALIDO");
        assertRangeError(f.admin(), "?desde=abc&hasta=" + past, "RANGO_INVALIDO");
        assertRangeError(f.admin(), "?desde=&hasta=" + past, "RANGO_INVALIDO");
        assertRangeError(f.admin(), "?mes=" + thisMonth() + "&desde=" + past + "&hasta=" + past, "RANGO_INVALIDO");
        assertRangeError(f.admin(), "?desde=" + past + "&hasta=" + hoy.plusDays(1), "RANGO_FUTURO");
        assertRangeError(f.admin(), "?desde=" + hoy.plusDays(1) + "&hasta=" + hoy.plusDays(2), "RANGO_FUTURO");
    }

    @Test
    void aRangeIsAdminOnly() throws Exception {
        Fx f = fixture();
        LocalDate hoy = calendar.hoy();

        authGet("/api/ganancias?desde=" + hoy + "&hasta=" + hoy, f.employee()).andExpect(status().isForbidden());
    }
}
