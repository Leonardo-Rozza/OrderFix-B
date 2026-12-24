package com.leonardorozza.mvgrreparacionesbackend;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V66: a cobro belongs to a repair or to a sale, and the existing ones stay as they were. */
@Testcontainers
class VentasMigrationIT {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE);

    private static final String COBRO_OF_REPAIR = "INSERT INTO cobros(taller_id,reparacion_id,monto,metodo) VALUES(?,?,10,'EFECTIVO') RETURNING id";
    private static final String COBRO_OF_SALE = "INSERT INTO cobros(taller_id,venta_id,monto,metodo) VALUES(?,?,10,'EFECTIVO') RETURNING id";

    private JdbcTemplate db;
    private long workshop;
    private long repair;
    private long oldCobro;

    private static Flyway flyway(String target) {
        var config = Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").cleanDisabled(false);
        return (target == null ? config : config.target(target)).load();
    }

    @BeforeEach
    void migrateFromTheVersionInProduction() {
        flyway(null).clean();
        flyway("65").migrate();
        db = new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        workshop = id("INSERT INTO talleres(nombre, activo) VALUES('W', true) RETURNING id");
        long client = id("INSERT INTO clientes(taller_id,nombre,apellido,telefono) VALUES(?,'C','D','1') RETURNING id", workshop);
        long device = id("INSERT INTO equipos(taller_id,cliente_id,marca,modelo,tipo) VALUES(?,?,'A','B','CELULAR') RETURNING id", workshop, client);
        repair = id("INSERT INTO reparaciones(taller_id,equipo_id,descripcion_problema,estado) VALUES(?,?,'x','INGRESADO') RETURNING id", workshop, device);
        oldCobro = id(COBRO_OF_REPAIR, workshop, repair);
        flyway(null).migrate();
    }

    private long id(String sql, Object... args) {
        return db.queryForObject(sql, Long.class, args);
    }

    private long sale(long owner, int number, UUID operation) {
        return id("INSERT INTO ventas(taller_id,numero,total,operacion_id,vendedor_nombre,created_at) VALUES(?,?,10,?,'V',now()) RETURNING id",
                owner, number, operation);
    }

    @Test
    void anExistingCobroKeepsItsRepairAndDoesNotInventWhoRegisteredIt() {
        assertThat(db.queryForMap("SELECT reparacion_id, venta_id, registrado_por_nombre FROM cobros WHERE id=?", oldCobro))
                .containsEntry("reparacion_id", repair).containsEntry("venta_id", null).containsEntry("registrado_por_nombre", null);
    }

    @Test
    void aCobroBelongsToExactlyOneOfThem() {
        long sale = sale(workshop, 1, UUID.randomUUID());
        assertThatThrownBy(() -> db.update("INSERT INTO cobros(taller_id,monto,metodo) VALUES(?,10,'EFECTIVO')", workshop))
                .hasMessageContaining("ck_cobros_origen");
        assertThatThrownBy(() -> db.update("INSERT INTO cobros(taller_id,reparacion_id,venta_id,monto,metodo) VALUES(?,?,?,10,'EFECTIVO')",
                workshop, repair, sale)).hasMessageContaining("ck_cobros_origen");
        assertThat(id(COBRO_OF_SALE, workshop, sale)).isPositive();
        long another = id("INSERT INTO talleres(nombre, activo) VALUES('X', true) RETURNING id");
        assertThatThrownBy(() -> id(COBRO_OF_SALE, another, sale)).hasMessageContaining("fk_cobros_venta");
    }

    @Test
    void numbersAndOperationsAreUniquePerWorkshop() {
        UUID operation = UUID.randomUUID();
        sale(workshop, 1, operation);
        assertThatThrownBy(() -> sale(workshop, 1, UUID.randomUUID())).hasMessageContaining("uq_ventas_numero");
        assertThatThrownBy(() -> sale(workshop, 2, operation)).hasMessageContaining("uq_ventas_operacion");
        sale(id("INSERT INTO talleres(nombre, activo) VALUES('X', true) RETURNING id"), 1, operation);
    }

    @Test
    void aSaleLeavesOnlyWithItsLastCobro() {
        long sale = sale(workshop, 1, UUID.randomUUID());
        db.update("INSERT INTO venta_items(venta_id,taller_id,posicion,nombre,cantidad,precio) VALUES(?,?,0,'Funda',1,10)", sale, workshop);
        long first = id(COBRO_OF_SALE, workshop, sale);
        long second = id(COBRO_OF_SALE, workshop, sale);
        db.update("DELETE FROM cobros WHERE id=?", first);
        assertThat(id("SELECT count(*) FROM ventas")).isEqualTo(1);
        db.update("DELETE FROM cobros WHERE id=?", second);
        assertThat(id("SELECT count(*) FROM ventas")).isZero();
        assertThat(id("SELECT count(*) FROM venta_items")).isZero();
        assertThat(id("SELECT count(*) FROM cobros")).isEqualTo(1);
    }
}
