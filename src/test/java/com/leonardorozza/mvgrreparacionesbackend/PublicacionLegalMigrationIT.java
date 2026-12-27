package com.leonardorozza.mvgrreparacionesbackend;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** V71 deletes the credentials left in closed repairs; V72 publishes the first terms and privacy policy. */
@Testcontainers
class PublicacionLegalMigrationIT {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE);

    private static final List<String> CLOSED = List.of("ENTREGADO", "CANCELADO", "ABANDONADO");
    private static final List<String> OPEN = List.of("INGRESADO", "EN_PROCESO", "ESPERANDO_REPUESTO", "COMPLETADO",
            "LISTO_SIN_REPARAR");
    private static final Map<String, Long> REPAIRS = new LinkedHashMap<>();
    private static JdbcTemplate db;
    private static Object updatedAtBefore;

    @BeforeAll
    static void migrateWithData() {
        db = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        flyway("70").migrate();
        long workshop = id("INSERT INTO talleres(nombre) VALUES ('Credenciales') RETURNING id");
        long client = id("INSERT INTO clientes(taller_id, nombre, apellido, telefono) VALUES (?, 'Cliente', 'Uno', '1') RETURNING id", workshop);
        long device = id("INSERT INTO equipos(taller_id, cliente_id, marca, modelo) VALUES (?, ?, 'M', 'X') RETURNING id",
                workshop, client);
        for (List<String> states : List.of(CLOSED, OPEN)) {
            for (String state : states) {
                REPAIRS.put(state, id("""
                        INSERT INTO reparaciones(taller_id, equipo_id, descripcion_problema, estado, codigo_seguimiento,
                            patron_desbloqueo_cifrado, pin_desbloqueo_cifrado, credenciales_cifrado_version)
                        VALUES (?, ?, 'No enciende', ?, ?, 'v1:pattern', 'v1:pin', 1) RETURNING id
                        """, workshop, device, state, "s-" + REPAIRS.size()));
            }
        }
        updatedAtBefore = row("CANCELADO").get("updated_at");
        // A workshop that is closing refuses every update of its rows: the migration must not fail on them.
        db.execute("CREATE FUNCTION refuse_update() RETURNS trigger LANGUAGE plpgsql AS "
                + "$$ BEGIN RAISE EXCEPTION 'update'; END $$");
        db.execute("CREATE TRIGGER refuse_update BEFORE UPDATE ON reparaciones FOR EACH ROW EXECUTE FUNCTION refuse_update()");
        flyway("72").migrate();
    }

    @Test
    void closedRepairsLoseTheirCredentialsAndNothingElse() {
        for (String state : CLOSED) {
            assertThat(row(state)).as(state).containsEntry("patron_desbloqueo_cifrado", null)
                    .containsEntry("pin_desbloqueo_cifrado", null).containsEntry("descripcion_problema", "No enciende");
        }
        assertThat(row("CANCELADO").get("updated_at")).isEqualTo(updatedAtBefore);
    }

    @Test
    void openRepairsKeepTheirs() {
        for (String state : OPEN) {
            assertThat(row(state)).as(state).containsEntry("patron_desbloqueo_cifrado", "v1:pattern")
                    .containsEntry("pin_desbloqueo_cifrado", "v1:pin");
        }
    }

    @Test
    void theGuardsOfTheTableStayOn() {
        assertThat(db.queryForObject("""
                SELECT count(*) FROM pg_trigger
                WHERE tgrelid = 'reparaciones'::regclass AND NOT tgisinternal AND tgenabled <> 'O'
                """, Long.class)).isZero();
    }

    @Test
    void publishesBothDocumentsWithAnAttendedContactAndNoDraftMarkers() {
        var documents = db.queryForList("SELECT * FROM legal_document ORDER BY tipo DESC");
        assertThat(documents).extracting(d -> d.get("tipo") + " " + d.get("version") + " " + d.get("titulo"))
                .containsExactly("TERMINOS 1.0 Términos y Condiciones", "PRIVACIDAD 1.0 Política de Privacidad");
        assertThat(documents).allSatisfy(d -> assertThat((String) d.get("contenido"))
                .startsWith("# ").contains("contacto@orden-fix.com.ar").doesNotContain("[EMAIL", "[CUIT", "[DOMICILIO", "[JURIS"));
        assertThat((String) documents.get(0).get("contenido")).contains("[Política de Privacidad](/privacidad)");
        assertThat(db.queryForObject("SELECT count(*) FROM legal_document WHERE publicado_en <= now()", Long.class))
                .isEqualTo(2);
    }

    private static Map<String, Object> row(String state) {
        return db.queryForMap("SELECT * FROM reparaciones WHERE id = ?", REPAIRS.get(state));
    }

    private static long id(String sql, Object... arguments) {
        return db.queryForObject(sql, Long.class, arguments);
    }

    private static Flyway flyway(String target) {
        return Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").target(target).load();
    }
}
