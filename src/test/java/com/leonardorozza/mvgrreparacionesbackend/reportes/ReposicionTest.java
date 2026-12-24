package com.leonardorozza.mvgrreparacionesbackend.reportes;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoMovimientoStock;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoMovimientoStock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** Speed, buy date and quantity, worked out by hand for each case. */
class ReposicionTest {

    private static final LocalDate HOY = LocalDate.of(2026, 12, 24);
    private static final LocalDateTime AHORA = HOY.atStartOfDay();
    /** 60 days of history for both ways out. */
    private static final LocalDateTime HACE_60 = AHORA.minusDays(60);

    private static MovimientoReporte mov(TipoMovimientoStock tipo, int delta, int queda, int haceDias) {
        return new MovimientoReporte(1L, tipo, delta, queda, AHORA.minusDays(haceDias));
    }

    /** The same units, out on three different days, 40, 30 and 20 days ago. */
    private static MovimientoReporte[] enTresDias(TipoMovimientoStock tipo, int unidades, int queda) {
        int parte = unidades / 3;
        return new MovimientoReporte[]{mov(tipo, -parte, queda + 2 * parte, 40), mov(tipo, -parte, queda + parte, 30),
                mov(tipo, -parte, queda, 20)};
    }

    private static Reposicion calcular(int stock, int minimo, int demora, MovimientoReporte... movimientos) {
        return Reposicion.calcular(stock, minimo, List.of(movimientos), HACE_60, HACE_60, AHORA, HOY, demora);
    }

    @Test
    void theDateAndTheQuantityComeFromTheSpeed() {
        // 30 units in 60 days = 0.5 a day. 20 left: gone in 40 days. With 7 days of wait, buy in 33.
        Reposicion r = calcular(20, 0, 7, enTresDias(VENTA, 30, 20));
        assertThat(r.estado()).isEqualTo(Reposicion.Estado.CON_FECHA);
        assertThat(r.unidades()).isEqualTo(30);
        assertThat(r.porDia()).isCloseTo(0.5, within(0.0001));
        assertThat(r.seAcaba()).isEqualTo(HOY.plusDays(40));
        assertThat(r.comprarEl()).isEqualTo(HOY.plusDays(33));
        assertThat(r.cantidad()).isEqualTo(15); // 30 days
    }

    @Test
    void theMinimumIsAReserve() {
        // 0.5 a day, 20 left, 10 of reserve: the reserve is reached in 20 days, buy in 13.
        Reposicion r = calcular(20, 10, 7, enTresDias(VENTA, 30, 20));
        assertThat(r.comprarEl()).isEqualTo(HOY.plusDays(13));
        assertThat(r.seAcaba()).isEqualTo(HOY.plusDays(40));
    }

    @Test
    void whenItIsAlreadyLateItAsksForTodayAndForTheReserve() {
        // 0.5 a day, 2 left, 7 days of wait: nothing left when it arrives. 15 for the month + 5 of reserve.
        Reposicion r = calcular(2, 5, 7, enTresDias(VENTA, 30, 2));
        assertThat(r.comprarEl()).isEqualTo(HOY);
        assertThat(r.cantidad()).isEqualTo(20);
        // With 5 left, 1.5 are still there on arrival: 15 + 5 - 1.5 = 18.5
        assertThat(calcular(5, 5, 7, enTresDias(VENTA, 30, 5)).cantidad()).isEqualTo(19);
    }

    @Test
    void whatCannotBeSoldWhileItWaitsIsNotAskedFor() {
        // Without stock nothing is sold in the 30 days the supplier takes: a month is a month, not two.
        assertThat(calcular(0, 0, 30, enTresDias(VENTA, 30, 0)).cantidad())
                .isEqualTo(calcular(0, 0, 3, enTresDias(VENTA, 30, 0)).cantidad());
    }

    @Test
    void daysWithoutStockDoNotMakeItLookSlow() {
        // 20 units in the first 20 days, then nothing to sell for 40: 1 a day, not 0.33.
        Reposicion r = calcular(0, 0, 7, mov(VENTA, -10, 10, 50),
                mov(VENTA, -5, 5, 45), mov(VENTA, -5, 0, 40));
        assertThat(r.porDia()).isCloseTo(1.0, within(0.0001));
        assertThat(r.seAcaba()).isEqualTo(HOY);
        assertThat(r.cantidad()).isEqualTo(30);
    }

    @Test
    void aFewGoodDaysDoNotBecomeATrend() {
        // 14 units gone in the first 3 days out of 60: divided by 14 days, not by 3.
        Reposicion r = calcular(0, 0, 7, mov(VENTA, -5, 9, 59), mov(VENTA, -5, 4, 58), mov(VENTA, -4, 0, 57));
        assertThat(r.porDia()).isCloseTo(1.0, within(0.0001));
    }

    @Test
    void oneBigSaleIsNotASpeed() {
        assertThat(calcular(5, 0, 7, mov(VENTA, -40, 5, 20)).estado()).isEqualTo(Reposicion.Estado.FALTAN_DATOS);
        assertThat(calcular(5, 0, 7, mov(VENTA, -20, 25, 20), mov(VENTA, -20, 5, 19)).estado())
                .isEqualTo(Reposicion.Estado.FALTAN_DATOS);
        // A day whose sale was voided is not a day with sales.
        assertThat(calcular(25, 0, 7, mov(VENTA, -20, 25, 20), mov(VENTA, -20, 5, 19), mov(VENTA, -5, 0, 10),
                mov(VENTA_ANULADA, 5, 5, 10)).estado()).isEqualTo(Reposicion.Estado.FALTAN_DATOS);
    }

    @Test
    void thePriorityComesFromHowCloseTheDateIs() {
        assertThat(calcular(2, 5, 7, enTresDias(VENTA, 30, 2)).prioridad(HOY)).isEqualTo(Reposicion.Prioridad.ALTA);
        assertThat(calcular(7, 0, 7, enTresDias(VENTA, 30, 7)).prioridad(HOY)).isEqualTo(Reposicion.Prioridad.MEDIA); // in 7 days
        assertThat(calcular(8, 0, 7, enTresDias(VENTA, 30, 8)).prioridad(HOY)).isEqualTo(Reposicion.Prioridad.BAJA); // in 9 days
        assertThat(calcular(2, 2, 7).prioridad(HOY)).isEqualTo(Reposicion.Prioridad.ALTA); // at its minimum
    }

    @Test
    void whatIsUsedInRepairsAlsoLeavesTheStockAndWhatComesBackIsSubtracted() {
        Reposicion r = calcular(10, 0, 7,
                mov(REPUESTO_AGREGADO, -5, 15, 40), mov(REPUESTO_QUITADO, 1, 16, 39),
                mov(VENTA, -4, 12, 20), mov(VENTA_ANULADA, 2, 14, 19), mov(REPUESTO_MODIFICADO, -4, 10, 5));
        assertThat(r.unidades()).isEqualTo(10);
    }

    @Test
    void aManualAdjustmentIsNotConsumption() {
        Reposicion r = calcular(3, 0, 7, mov(AJUSTE, -40, 3, 10));
        assertThat(r.estado()).isEqualTo(Reposicion.Estado.SIN_SALIDA);
        assertThat(r.unidades()).isZero();
    }

    @Test
    void withFewUnitsOrLittleHistoryThereIsNoDate() {
        assertThat(calcular(10, 0, 7, mov(VENTA, -2, 10, 30)).estado()).isEqualTo(Reposicion.Estado.FALTAN_DATOS);

        LocalDateTime hace13 = AHORA.minusDays(13);
        Reposicion nuevo = Reposicion.calcular(10, 0, List.of(mov(VENTA, -9, 10, 5)), HACE_60, hace13, AHORA, HOY, 7);
        assertThat(nuevo.estado()).isEqualTo(Reposicion.Estado.FALTAN_DATOS);
        assertThat(nuevo.comprarEl()).isNull();
        assertThat(nuevo.cantidad()).isNull();
    }

    @Test
    void eachWayOutIsMeasuredWithItsOwnHistory() {
        // Repairs: 30 in 60 days = 0.5. Counter sales exist for 20 days: 10 in 20 = 0.5. Together 1 a day.
        Reposicion r = Reposicion.calcular(30, 0,
                List.of(mov(REPUESTO_AGREGADO, -10, 60, 40), mov(REPUESTO_AGREGADO, -20, 40, 30), mov(VENTA, -10, 30, 10)),
                HACE_60, AHORA.minusDays(20), AHORA, HOY, 7);
        assertThat(r.porDia()).isCloseTo(1.0, within(0.0001));
    }

    @Test
    void aWorkshopThatNeverSoldAtTheCounterIsMeasuredByItsRepairs() {
        Reposicion r = Reposicion.calcular(30, 0, List.of(enTresDias(REPUESTO_AGREGADO, 30, 30)),
                HACE_60, null, AHORA, HOY, 7);
        assertThat(r.porDia()).isCloseTo(0.5, within(0.0001));
    }

    @Test
    void atItsMinimumItIsListedEvenWithoutADate() {
        assertThat(calcular(2, 2, 7).pedirPorMinimo()).isTrue();
        assertThat(calcular(3, 2, 7).pedirPorMinimo()).isFalse();
        assertThat(calcular(0, 0, 7).pedirPorMinimo()).isFalse();
        assertThat(calcular(2, 5, 7, enTresDias(VENTA, 30, 2)).pedirPorMinimo()).isFalse(); // it has a date
    }
}
