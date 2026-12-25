package com.leonardorozza.mvgrreparacionesbackend;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V70: existing subscriptions keep the only price there was, and nobody can change a contracted one. */
@Testcontainers
class PrecioPorSuscripcionMigrationIT {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE);

    private static JdbcTemplate db;
    private static long existing;

    @BeforeAll
    static void migrateWithData() {
        db = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        flyway("69").migrate();
        existing = db.queryForObject(insert(""), Long.class, subscription(), reference(), reference());
        // The rows of a workshop that is closing refuse updates: the migration must fill them without one.
        db.execute("CREATE FUNCTION refuse_update() RETURNS trigger LANGUAGE plpgsql AS "
                + "$$ BEGIN RAISE EXCEPTION 'update'; END $$");
        db.execute("CREATE TRIGGER refuse_update BEFORE UPDATE ON subscription_provider_links "
                + "FOR EACH ROW EXECUTE FUNCTION refuse_update()");
        flyway("70").migrate();
        db.execute("DROP TRIGGER refuse_update ON subscription_provider_links");
    }

    private static Flyway flyway(String target) {
        return Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").target(target).load();
    }

    @Test
    void existingSubscriptionsKeepTheOnlyPriceThereWas() {
        var row = db.queryForMap("SELECT * FROM subscription_provider_links WHERE id = ?", existing);
        assertThat(row.get("amount").toString()).isEqualTo("24900.00");
        assertThat(row).containsEntry("currency", "ARS").containsEntry("regular_amount", null)
                .containsEntry("promo_months", null).containsEntry("regular_price_since", null);
        // Without a default, the previous version writes no price instead of an invented one.
        assertThat(db.queryForObject("SELECT amount FROM subscription_provider_links WHERE id = ?", String.class,
                (Object) db.queryForObject(insert(""), Long.class, subscription(), reference(), reference()))).isNull();
    }

    @Test
    void aContractedPriceNeverChangesAndTheStepIsRecordedOnce() {
        long link = founder();
        for (String change : new String[]{"amount = 20000", "currency = 'USD'", "regular_amount = 30000", "promo_months = 7",
                "amount = NULL, currency = NULL, regular_amount = NULL, promo_months = NULL"}) {
            assertThatThrownBy(() -> db.update("UPDATE subscription_provider_links SET " + change + " WHERE id = ?", link))
                    .as(change).isInstanceOf(DataAccessException.class);
        }
        db.update("UPDATE subscription_provider_links SET regular_price_since = now() WHERE id = ?", link);
        assertThatThrownBy(() -> db.update(
                "UPDATE subscription_provider_links SET regular_price_since = NULL WHERE id = ?", link))
                .isInstanceOf(DataAccessException.class);
        assertThat(db.update("UPDATE subscription_provider_links SET status = 'canceled' WHERE id = ?", link)).isOne();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "14900, NULL, NULL, NULL", "NULL, 'ARS', NULL, NULL", "0, 'ARS', NULL, NULL", "14900, 'ars', NULL, NULL",
            "14900, 'ARS', 24900, NULL", "14900, 'ARS', NULL, 6", "14900, 'ARS', 14900, 6", "14900, 'ARS', 24900, 0",
            "14900, 'ARS', 24900, 25", "NULL, NULL, 24900, 6"})
    void anImpossiblePriceIsRefused(String price) {
        long subscription = subscription();
        assertThatThrownBy(() -> db.queryForObject(insert(price), Long.class, subscription, reference(), reference()))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void theNoticeOfTheNewPriceCanBeQueued() {
        long workshop = db.queryForObject("SELECT taller_id FROM suscripciones LIMIT 1", Long.class);
        assertThat(db.update("""
                INSERT INTO suscripcion_email_eventos (id, taller_id, tipo, clave, monto, moneda, fecha_referencia)
                VALUES (?, ?, 'PRECIO_POR_CAMBIAR', 'link:1', 24900, 'ARS', now())
                """, UUID.randomUUID(), workshop)).isOne();
    }

    private static long founder() {
        return db.queryForObject(insert("14900, 'ARS', 24900, 6"), Long.class, subscription(), reference(), reference());
    }

    private static long subscription() {
        long workshop = db.queryForObject("INSERT INTO talleres(nombre) VALUES ('Precio') RETURNING id", Long.class);
        return db.queryForObject("INSERT INTO suscripciones(taller_id, plan, estado) VALUES (?, 'FREE', 'ACTIVA') RETURNING id",
                Long.class, workshop);
    }

    private static String reference() {
        return "ref-" + UUID.randomUUID();
    }

    private static String insert(String price) {
        return "INSERT INTO subscription_provider_links (suscripcion_id, provider, external_reference, idempotency_key, status, "
                + "is_current, created_at, updated_at" + (price.isEmpty() ? "" : ", amount, currency, regular_amount, promo_months")
                + ") VALUES (?, 'MERCADO_PAGO', ?, ?, 'pending', true, now(), now()"
                + (price.isEmpty() ? "" : ", " + price) + ") RETURNING id";
    }
}
