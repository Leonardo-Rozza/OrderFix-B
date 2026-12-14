package com.leonardorozza.mvgrreparacionesbackend;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** V50 sets the revision charge of cancelled orders to the active cobros, so they stop showing a pending amount. */
@Testcontainers
class CargoRevisionCanceladasBackfillMigrationIT {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE);

    @Test
    void backfillsOnlyCancelledOrdersWithoutPrice() {
        DataSource source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        migrate(source, "49");
        JdbcTemplate db = new JdbcTemplate(source);
        long workshop = db.queryForObject("INSERT INTO talleres(nombre) VALUES('Synthetic') RETURNING id", Long.class);
        long customer = db.queryForObject("INSERT INTO clientes(nombre,apellido,telefono,taller_id) VALUES('C','F','p',?) RETURNING id", Long.class, workshop);
        long equipment = db.queryForObject("INSERT INTO equipos(marca,modelo,cliente_id,taller_id) VALUES('M','X',?,?) RETURNING id", Long.class, customer, workshop);
        long user = db.queryForObject("INSERT INTO users(username,password,email,role,active,taller_id) VALUES('u','p','u@t.test','ADMIN',true,?) RETURNING id", Long.class, workshop);

        long deposit = repair(db, equipment, workshop, "CANCELADO", "20000", null);
        charge(db, deposit, workshop, "5000", null);
        // A voided cobro is not money in the till.
        charge(db, deposit, workshop, "700", user);

        long noCharges = repair(db, equipment, workshop, "CANCELADO", "20000", null);

        long withParts = repair(db, equipment, workshop, "CANCELADO", "1000", null);
        charge(db, withParts, workshop, "5000", null);
        part(db, withParts, workshop, "1000", 3);
        part(db, withParts, workshop, "500", 1);

        long partsAboveCharges = repair(db, equipment, workshop, "CANCELADO", "1000", null);
        charge(db, partsAboveCharges, workshop, "100", null);
        part(db, partsAboveCharges, workshop, "800", 1);

        long alreadyPriced = repair(db, equipment, workshop, "CANCELADO", "20000", "300");
        charge(db, alreadyPriced, workshop, "5000", null);
        // Priced cancelled orders with parts: under the old rule they owed precio_final + parts.
        long pricedPartlyPaidParts = repair(db, equipment, workshop, "CANCELADO", "20000", "300");
        part(db, pricedPartlyPaidParts, workshop, "5000", 1);
        charge(db, pricedPartlyPaidParts, workshop, "5000", null);
        long pricedUnpaidParts = repair(db, equipment, workshop, "CANCELADO", "20000", "300");
        part(db, pricedUnpaidParts, workshop, "5000", 1);
        long pricedRealExcedente = repair(db, equipment, workshop, "CANCELADO", "20000", "300");
        part(db, pricedRealExcedente, workshop, "1000", 1);
        charge(db, pricedRealExcedente, workshop, "2000", null);
        long open = repair(db, equipment, workshop, "EN_PROCESO", "20000", null);
        charge(db, open, workshop, "5000", null);

        migrate(source, null);

        assertThat(finalPrice(db, deposit)).isEqualByComparingTo("5000");
        assertThat(finalPrice(db, noCharges)).isEqualByComparingTo("0");
        // Parts do not reduce or add to the charge: precio_final is exactly the active cobros.
        assertThat(finalPrice(db, withParts)).isEqualByComparingTo("5000");
        assertThat(finalPrice(db, partsAboveCharges)).isEqualByComparingTo("100");
        assertThat(finalPrice(db, alreadyPriced)).isEqualByComparingTo("300");
        assertThat(finalPrice(db, open)).isNull();
        // Paid parts move into the charge (no phantom excedente once parts stop counting) ...
        assertThat(finalPrice(db, pricedPartlyPaidParts)).isEqualByComparingTo("5000");
        // ... unpaid parts are forgiven, as for any cancelled order ...
        assertThat(finalPrice(db, pricedUnpaidParts)).isEqualByComparingTo("300");
        // ... and a real overpayment keeps its size: old total 1300, charged 2000, excedente 700.
        assertThat(finalPrice(db, pricedRealExcedente)).isEqualByComparingTo("1300");

        // Saldo semantics under the cancelled rule (total = precio_final, parts excluded): nothing is left pending.
        for (long id : new long[] {deposit, noCharges, withParts, partsAboveCharges}) {
            assertThat(finalPrice(db, id)).isEqualByComparingTo(activeCharges(db, id));
        }
    }

    private static BigDecimal activeCharges(JdbcTemplate db, long id) {
        return db.queryForObject(
                "SELECT COALESCE(SUM(monto),0) FROM cobros WHERE reparacion_id=? AND anulado_at IS NULL", BigDecimal.class, id);
    }

    private static BigDecimal finalPrice(JdbcTemplate db, long id) {
        return db.queryForObject("SELECT precio_final FROM reparaciones WHERE id=?", BigDecimal.class, id);
    }

    private static long repair(JdbcTemplate db, long equipment, long workshop, String estado, String estimate, String finalPrice) {
        return db.queryForObject("""
                INSERT INTO reparaciones(descripcion_problema,estado,equipo_id,taller_id,precio_estimado,precio_final)
                VALUES('F',?,?,?,?::numeric,?::numeric) RETURNING id
                """, Long.class, estado, equipment, workshop, estimate, finalPrice);
    }

    private static void charge(JdbcTemplate db, long repair, long workshop, String amount, Long voidedBy) {
        db.update("""
                INSERT INTO cobros(reparacion_id,taller_id,monto,metodo,anulado_at,anulado_por_id,motivo_anulacion)
                VALUES(?,?,?::numeric,'EFECTIVO',
                       CASE WHEN ?::bigint IS NULL THEN NULL ELSE now() END, ?, CASE WHEN ?::bigint IS NULL THEN NULL ELSE 'x' END)
                """, repair, workshop, amount, voidedBy, voidedBy, voidedBy);
    }

    private static void part(JdbcTemplate db, long repair, long workshop, String price, int quantity) {
        db.update("INSERT INTO repuestos(nombre,precio,reparacion_id,taller_id,cantidad) VALUES('R',?::numeric,?,?,?)",
                price, repair, workshop, quantity);
    }

    private static void migrate(DataSource source, String target) {
        var configuration = Flyway.configure().dataSource(source).locations("classpath:db/migration");
        if (target != null) configuration.target(target);
        configuration.load().migrate();
    }
}
