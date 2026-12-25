package com.leonardorozza.mvgrreparacionesbackend;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V69: the new table and its rules, and the erasure functions it replaces keep everything else they had. */
@Testcontainers
class ArqueosMigrationIT {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE);

    private static final List<String> REPLACED = List.of("cuenta_borrado_delete_guard_v37",
            "cuenta_cierre_borrar_lote_v37", "cuenta_cierre_suprimir_perfil_v38");

    private JdbcTemplate db;
    private long workshop;
    private List<String> before;
    private List<String> propertiesBefore;

    private static Flyway flyway(String target) {
        var config = Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").cleanDisabled(false);
        return (target == null ? config : config.target(target)).load();
    }

    @BeforeEach
    void migrateFromTheVersionInProduction() {
        flyway(null).clean();
        flyway("68").migrate();
        db = new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        workshop = db.queryForObject("INSERT INTO talleres(nombre, activo) VALUES('W', true) RETURNING id", Long.class);
        before = REPLACED.stream().map(this::source).toList();
        propertiesBefore = REPLACED.stream().map(this::properties).toList();
        flyway("69").migrate();
    }

    private String source(String function) {
        return db.queryForObject("SELECT prosrc FROM pg_proc WHERE proname=?", String.class, function);
    }

    /** Owner rights, search path and who may run it: a replacement must not open any of them. */
    private String properties(String function) {
        return db.queryForObject("SELECT concat_ws('|',prosecdef,provolatile,proconfig::text,proacl::text,proowner,pg_get_function_identity_arguments(oid)) FROM pg_proc WHERE proname=?",
                String.class, function);
    }

    private void count(String type, String from, String amounts, Object counted, Object left, UUID operation) {
        db.update("INSERT INTO arqueos(taller_id,operacion_id,tipo,desde,hasta,inicial,cobros,salidas,anulaciones,esperado,contado,dejado,registrado_por_nombre) VALUES(?,?,?,"
                + from + ",now()," + amounts + ",?::numeric,?::numeric,'V')", workshop, operation, type, counted.toString(), left.toString());
    }

    @Test
    void theReplacedErasureFunctionsOnlyGainTheNewCategory() {
        for (int i = 0; i < REPLACED.size(); i++) {
            String now = source(REPLACED.get(i));
            assertThat(now).as(REPLACED.get(i)).containsIgnoringCase("arqueos");
            assertThat(properties(REPLACED.get(i))).isEqualTo(propertiesBefore.get(i));
            List<String> kept = words(now);
            for (String word : words(before.get(i))) {
                assertThat(kept.remove(word)).as(REPLACED.get(i) + " lost " + word).isTrue();
            }
            assertThat(kept).as(REPLACED.get(i)).allMatch(word -> List.of("ARQUEOS", "arqueos", "WHEN", "THEN", "OR", "EXISTS",
                    "SELECT", "1", "FROM", "public", "WHERE", "taller_id", "p_taller").contains(word));
        }
    }

    private static List<String> words(String source) {
        return new java.util.ArrayList<>(Arrays.stream(source.replaceAll("--[^\\n]*", "").split("\\W+")).filter(w -> !w.isEmpty()).toList());
    }

    @Test
    void theDatabaseRefusesACountThatDoesNotAddUp() {
        String none = "NULL,NULL,NULL,NULL,NULL";
        count("INICIO", "NULL", none, 0, 0, UUID.randomUUID());
        count("CIERRE", "now()", "10,5,20,-3,-8", 7, 0, UUID.randomUUID());
        assertThatThrownBy(() -> count("INICIO", "NULL", none, -1, -1, UUID.randomUUID())).hasMessageContaining("ck_arqueos_contado");
        assertThatThrownBy(() -> count("CIERRE", "now()", "0,0,0,0,0", 1, 2, UUID.randomUUID())).hasMessageContaining("ck_arqueos_contado");
        for (Runnable wrong : List.<Runnable>of(
                () -> count("INICIO", "NULL", none, 5, 4, UUID.randomUUID()),
                () -> count("INICIO", "NULL", "0,0,0,0,0", 5, 5, UUID.randomUUID()),
                () -> count("CIERRE", "now()", "10,5,20,-3,-7", 7, 0, UUID.randomUUID()),
                () -> count("CIERRE", "now()", "10,5,20,-3,NULL", 7, 0, UUID.randomUUID()),
                () -> count("CIERRE", "NULL", "0,0,0,0,0", 7, 0, UUID.randomUUID()),
                () -> count("CIERRE", "now() + interval '1 second'", "0,0,0,0,0", 7, 0, UUID.randomUUID()),
                () -> count("OTRO", "NULL", none, 5, 5, UUID.randomUUID()))) {
            assertThatThrownBy(wrong::run).hasMessageContaining("ck_arqueos_cuenta");
        }
        UUID operation = UUID.randomUUID();
        count("INICIO", "NULL", none, 1, 1, operation);
        assertThatThrownBy(() -> count("INICIO", "NULL", none, 1, 1, operation)).hasMessageContaining("uq_arqueos_operacion");
        assertThatThrownBy(() -> db.update("UPDATE arqueos SET nota=' '")).hasMessageContaining("ck_arqueos_nota");
        assertThatThrownBy(() -> db.update("UPDATE arqueos SET anulado_at=now()")).hasMessageContaining("ck_arqueos_anulacion_completa");
    }

    @Test
    void aRowSurvivesTheUserWhoWroteIt() {
        long user = db.queryForObject("INSERT INTO users(username,email,password,role,taller_id,active,email_verificado,token_version) VALUES('u','u@synthetic.invalid','x','USER',?,true,true,0) RETURNING id",
                Long.class, workshop);
        count("INICIO", "NULL", "NULL,NULL,NULL,NULL,NULL", 1, 1, UUID.randomUUID());
        db.update("UPDATE arqueos SET registrado_por_id=?, anulado_por_id=?, anulado_at=now(), anulado_por_nombre='u', motivo_anulacion='x'", user, user);
        db.update("DELETE FROM users WHERE id=?", user);
        assertThat(db.queryForMap("SELECT registrado_por_id, registrado_por_nombre, anulado_por_id, anulado_por_nombre FROM arqueos"))
                .containsEntry("registrado_por_id", null).containsEntry("registrado_por_nombre", "V")
                .containsEntry("anulado_por_id", null).containsEntry("anulado_por_nombre", "u");
    }
}
