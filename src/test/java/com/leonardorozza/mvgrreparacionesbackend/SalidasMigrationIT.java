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

/** V68: the new table and its rules, and the erasure functions it replaces keep everything else they had. */
@Testcontainers
class SalidasMigrationIT {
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
        flyway("67").migrate();
        db = new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        workshop = db.queryForObject("INSERT INTO talleres(nombre, activo) VALUES('W', true) RETURNING id", Long.class);
        before = REPLACED.stream().map(this::source).toList();
        propertiesBefore = REPLACED.stream().map(this::properties).toList();
        flyway("68").migrate();
    }

    private String source(String function) {
        return db.queryForObject("SELECT prosrc FROM pg_proc WHERE proname=?", String.class, function);
    }

    /** Owner rights, search path and who may run it: a replacement must not open any of them. */
    private String properties(String function) {
        return db.queryForObject("SELECT concat_ws('|',prosecdef,provolatile,proconfig::text,proacl::text,proowner,pg_get_function_identity_arguments(oid)) FROM pg_proc WHERE proname=?",
                String.class, function);
    }

    private void insert(Object amount, String category, String detail, UUID operation) {
        db.update("INSERT INTO salidas(taller_id,operacion_id,fecha,monto,metodo,categoria,detalle,registrada_por_nombre,created_at) VALUES(?,?,CURRENT_DATE,?::numeric,'EFECTIVO',?,?,'V',now())",
                workshop, operation, amount.toString(), category, detail);
    }

    @Test
    void theReplacedErasureFunctionsOnlyGainTheNewCategory() {
        for (int i = 0; i < REPLACED.size(); i++) {
            String now = source(REPLACED.get(i));
            assertThat(now).as(REPLACED.get(i)).containsIgnoringCase("salidas");
            assertThat(properties(REPLACED.get(i))).isEqualTo(propertiesBefore.get(i));
            List<String> kept = words(now);
            for (String word : words(before.get(i))) {
                assertThat(kept.remove(word)).as(REPLACED.get(i) + " lost " + word).isTrue();
            }
            assertThat(kept).as(REPLACED.get(i)).allMatch(word -> List.of("SALIDAS", "salidas", "WHEN", "THEN", "OR", "EXISTS",
                    "SELECT", "1", "FROM", "public", "WHERE", "taller_id", "p_taller").contains(word));
        }
    }

    private static List<String> words(String source) {
        return new java.util.ArrayList<>(Arrays.stream(source.replaceAll("--[^\\n]*", "").split("\\W+")).filter(w -> !w.isEmpty()).toList());
    }

    @Test
    void theDatabaseRefusesWhatIsNotAnExpense() {
        assertThatThrownBy(() -> insert(0, "ENVIOS", null, UUID.randomUUID())).hasMessageContaining("ck_salidas_monto");
        assertThatThrownBy(() -> insert(1, "VACACIONES", null, UUID.randomUUID())).hasMessageContaining("ck_salidas_categoria");
        assertThatThrownBy(() -> insert(1, "OTRO", null, UUID.randomUUID())).hasMessageContaining("ck_salidas_detalle");
        assertThatThrownBy(() -> insert(1, "ENVIOS", " ", UUID.randomUUID())).hasMessageContaining("ck_salidas_detalle");
        UUID operation = UUID.randomUUID();
        insert(1, "ENVIOS", null, operation);
        assertThatThrownBy(() -> insert(1, "ENVIOS", null, operation)).hasMessageContaining("uq_salidas_operacion");
        assertThatThrownBy(() -> db.update("UPDATE salidas SET anulada_at=now()")).hasMessageContaining("ck_salidas_anulacion_completa");
    }

    @Test
    void aRowSurvivesTheUserWhoWroteIt() {
        long user = db.queryForObject("INSERT INTO users(username,email,password,role,taller_id,active,email_verificado,token_version) VALUES('u','u@synthetic.invalid','x','USER',?,true,true,0) RETURNING id",
                Long.class, workshop);
        insert(1, "ENVIOS", null, UUID.randomUUID());
        db.update("UPDATE salidas SET registrada_por_id=?, anulada_por_id=?, anulada_at=now(), anulada_por_nombre='u', motivo_anulacion='x'", user, user);
        db.update("DELETE FROM users WHERE id=?", user);
        assertThat(db.queryForMap("SELECT registrada_por_id, registrada_por_nombre, anulada_por_id, anulada_por_nombre FROM salidas"))
                .containsEntry("registrada_por_id", null).containsEntry("registrada_por_nombre", "V")
                .containsEntry("anulada_por_id", null).containsEntry("anulada_por_nombre", "u");
    }
}
