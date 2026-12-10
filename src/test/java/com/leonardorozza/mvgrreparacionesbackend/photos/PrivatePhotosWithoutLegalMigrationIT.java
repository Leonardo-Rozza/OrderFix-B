package com.leonardorozza.mvgrreparacionesbackend.photos;

import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V45 upgrade of private photos: no legal evidence, HMAC columns or attestation table (synthetic data only). */
@Testcontainers
class PrivatePhotosWithoutLegalMigrationIT {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE);

    private static JdbcTemplate jdbc;
    private static long workshop;
    private static long user;
    private static long repair;
    private static UUID legacyPhoto;
    private static OffsetDateTime legacyConfirmedAt;

    @BeforeAll
    static void upgradeFromV44WithAnExistingPhoto() {
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source).locations("classpath:db/migration").target("44").load().migrate();
        jdbc = new JdbcTemplate(source);
        workshop = jdbc.queryForObject("INSERT INTO talleres(nombre) VALUES('Photo fixture') RETURNING id", Long.class);
        user = jdbc.queryForObject("""
                INSERT INTO users(username,email,password,role,taller_id,active,email_verificado,token_version)
                VALUES('photo-fixture','photo-fixture@synthetic.invalid','x','ADMIN',?,true,true,0) RETURNING id
                """, Long.class, workshop);
        repair = repair(workshop);
        legacyPhoto = UUID.randomUUID();
        // Historical row written by the legal implementation; guards that need legal evidence are bypassed.
        jdbc.execute("ALTER TABLE reparacion_fotos_privadas DISABLE TRIGGER USER");
        jdbc.update("""
                INSERT INTO reparacion_fotos_privadas(id,reparacion_id,reparacion_original_id,taller_id,user_id,rol_wire,nombre,
                  mime_type,bytes,sha256,momento,estado,confirmado_en,expira_en,retener_hasta,object_key,
                  scope_hmac,key_hmac,fingerprint_hmac,hmac_key_version)
                VALUES(?,?,?,?,?,'ADMIN','Legacy','image/png',12,repeat('a',64),'INGRESO','AUTORIZADA',
                  TIMESTAMPTZ '2026-01-02 03:04:05+00',TIMESTAMPTZ '2026-01-02 03:14:05+00',TIMESTAMPTZ '2027-01-02 03:04:05+00',?,
                  repeat('b',64),repeat('c',64),repeat('d',64),1)
                """, legacyPhoto, repair, repair, workshop, user, "ordenfix-private/" + legacyPhoto);
        jdbc.execute("ALTER TABLE reparacion_fotos_privadas ENABLE TRIGGER USER");
        legacyConfirmedAt = jdbc.queryForObject(
                "SELECT confirmado_en FROM reparacion_fotos_privadas WHERE id=?", OffsetDateTime.class, legacyPhoto);
        var latest = Flyway.configure().dataSource(source).locations("classpath:db/migration").load();
        latest.migrate();
        latest.validate();
    }

    @Test
    void existingRowsKeepTheirDataAndBackfillTheAttestationFromTheirConfirmation() {
        var row = jdbc.queryForMap("SELECT estado,atestacion_confirmada_en FROM reparacion_fotos_privadas WHERE id=?", legacyPhoto);
        assertThat(row.get("estado")).isEqualTo("AUTORIZADA");
        assertThat(((java.sql.Timestamp) row.get("atestacion_confirmada_en")).toInstant()).isEqualTo(legacyConfirmedAt.toInstant());
        assertThat(jdbc.queryForObject("""
                SELECT is_nullable FROM information_schema.columns
                WHERE table_name='reparacion_fotos_privadas' AND column_name='atestacion_confirmada_en'
                """, String.class)).isEqualTo("NO");
    }

    @Test
    void legalArtifactsAreGone() {
        assertThat(jdbc.queryForList("""
                SELECT column_name FROM information_schema.columns WHERE table_schema='public' AND table_name='reparacion_fotos_privadas'
                  AND column_name IN ('scope_hmac','key_hmac','fingerprint_hmac','hmac_key_version')
                """, String.class)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT to_regclass('public.reparacion_foto_atestaciones')::text", String.class)).isNull();
        assertThat(jdbc.queryForList("""
                SELECT proname FROM pg_proc WHERE proname IN ('foto_atestacion_insert_guard_v30','foto_privada_completa_v30')
                """, String.class)).isEmpty();
        assertThat(jdbc.queryForObject("""
                SELECT pg_get_functiondef('public.foto_privada_insert_guard_v30'::regproc)
                """, String.class)).doesNotContain("legal_exigir_lock_editorial_v28");
    }

    @Test
    void aPhotoIsCreatedWithoutAnyLegalEvidenceAndFollowsTheStateMachine() {
        UUID id = insert(repair, "key-state-machine");
        assertThat(jdbc.queryForObject("SELECT estado FROM reparacion_fotos_privadas WHERE id=?", String.class, id)).isEqualTo("AUTORIZADA");
        assertThat(jdbc.update("UPDATE reparacion_fotos_privadas SET estado='SUBIDA',asset_id='a',asset_version='1' WHERE id=?", id)).isOne();
        assertThatThrownBy(() -> jdbc.update("UPDATE reparacion_fotos_privadas SET estado='AUTORIZADA' WHERE id=?", id))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE reparacion_fotos_privadas SET atestacion_confirmada_en=now() WHERE id=?", id))
                .hasMessageContaining("identidad privada inmutable");
    }

    @Test
    void idempotencyKeysAreUniquePerWorkshopAndOptionalForHistoricalRows() {
        insert(repair, "key-unique");
        assertThatThrownBy(() -> insert(repair, "key-unique")).isInstanceOf(DataIntegrityViolationException.class);
        long otherWorkshop = jdbc.queryForObject("INSERT INTO talleres(nombre) VALUES('Other') RETURNING id", Long.class);
        long otherUser = jdbc.queryForObject("""
                INSERT INTO users(username,email,password,role,taller_id,active,email_verificado,token_version)
                VALUES('photo-other','photo-other@synthetic.invalid','x','ADMIN',?,true,true,0) RETURNING id
                """, Long.class, otherWorkshop);
        insert(otherWorkshop, otherUser, repair(otherWorkshop), "key-unique");
        insert(repair, null);
        insert(repair, null);
    }

    @Test
    void theInsertGuardStillRejectsForeignRepairs() {
        long otherWorkshop = jdbc.queryForObject("INSERT INTO talleres(nombre) VALUES('Foreign') RETURNING id", Long.class);
        long foreignRepair = repair(otherWorkshop);
        assertThatThrownBy(() -> insert(foreignRepair, "key-foreign")).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("reparacion privada ajena");
        assertThat(List.of(1)).isNotEmpty();
    }

    private static UUID insert(long repairId, String key) { return insert(workshop, user, repairId, key); }

    private static UUID insert(long workshopId, long userId, long repairId, String key) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO reparacion_fotos_privadas(id,reparacion_id,reparacion_original_id,taller_id,user_id,rol_wire,nombre,
                  mime_type,bytes,sha256,momento,estado,expira_en,retener_hasta,object_key,idempotency_key,atestacion_confirmada_en)
                VALUES(?,?,?,?,?,'ADMIN','Photo','image/png',12,repeat('a',64),'INGRESO','AUTORIZADA',
                  statement_timestamp()+interval '15 minutes',statement_timestamp()+interval '1 day',?,?,statement_timestamp())
                """, id, repairId, repairId, workshopId, userId, "ordenfix-private/" + id, key);
        return id;
    }

    private static long repair(long workshopId) {
        long customer = jdbc.queryForObject("INSERT INTO clientes(nombre,apellido,telefono,taller_id) VALUES('C','F','p',?) RETURNING id", Long.class, workshopId);
        long equipment = jdbc.queryForObject("INSERT INTO equipos(marca,modelo,cliente_id,taller_id) VALUES('M','X',?,?) RETURNING id", Long.class, customer, workshopId);
        return jdbc.queryForObject("INSERT INTO reparaciones(descripcion_problema,estado,equipo_id,taller_id) VALUES('F','INGRESADO',?,?) RETURNING id",
                Long.class, equipment, workshopId);
    }
}
