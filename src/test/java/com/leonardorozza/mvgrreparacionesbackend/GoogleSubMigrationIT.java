package com.leonardorozza.mvgrreparacionesbackend;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V62: users may have no password when they sign in with Google, and a Google identity belongs to one user. */
@Testcontainers
class GoogleSubMigrationIT {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE);

    private static Flyway flyway(DataSource source, String target) {
        var config = Flyway.configure().dataSource(source).locations("classpath:db/migration").cleanDisabled(false);
        if (target != null) config.target(target);
        return config.load();
    }

    private static DataSource database(String target) {
        DataSource source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        flyway(source, null).clean();
        flyway(source, target).migrate();
        return source;
    }

    private static long workshop(JdbcTemplate db) {
        return db.queryForObject("INSERT INTO talleres(nombre, activo) VALUES('W', true) RETURNING id", Long.class);
    }

    @Test
    void existingUsersKeepTheirPasswordAndGetNoGoogleIdentity() {
        DataSource source = database("61");
        JdbcTemplate db = new JdbcTemplate(source);
        long workshop = workshop(db);
        db.update("INSERT INTO users(username,password,email,role,active,taller_id) VALUES('u','hash','a@x.test','ADMIN',true,?)", workshop);

        flyway(source, null).migrate();

        assertThat(db.queryForObject("SELECT password FROM users", String.class)).isEqualTo("hash");
        assertThat(db.queryForObject("SELECT google_sub FROM users", String.class)).isNull();
    }

    @Test
    void aGoogleOnlyUserHasNoPasswordAndTheIdentityIsUnique() {
        DataSource source = database(null);
        JdbcTemplate db = new JdbcTemplate(source);
        long workshop = workshop(db);
        db.update("INSERT INTO users(username,password,email,role,active,taller_id,google_sub) VALUES('u',NULL,'a@x.test','ADMIN',true,?,'sub-1')", workshop);

        assertThatThrownBy(() -> db.update(
                "INSERT INTO users(username,password,email,role,active,taller_id,google_sub) VALUES('v',NULL,'b@x.test','USER',true,?,'sub-1')", workshop))
                .hasMessageContaining("uq_users_google_sub");
        // Several users without a Google identity are fine.
        db.update("INSERT INTO users(username,password,email,role,active,taller_id) VALUES('w','h','c@x.test','USER',true,?)", workshop);
        db.update("INSERT INTO users(username,password,email,role,active,taller_id) VALUES('x','h','d@x.test','USER',true,?)", workshop);
    }

    @Test
    void anAccountWithNeitherPasswordNorGoogleIdentityIsRejected() {
        DataSource source = database(null);
        JdbcTemplate db = new JdbcTemplate(source);
        long workshop = workshop(db);

        assertThatThrownBy(() -> db.update(
                "INSERT INTO users(username,password,email,role,active,taller_id) VALUES('u',NULL,'a@x.test','ADMIN',true,?)", workshop))
                .hasMessageContaining("ck_users_credencial");
        assertThatThrownBy(() -> db.update(
                "INSERT INTO users(username,password,email,role,active,taller_id,google_sub) VALUES('u','h','a@x.test','ADMIN',true,?,'  ')", workshop))
                .hasMessageContaining("ck_users_google_sub_no_vacio");
    }

    @Test
    void erasingAnAccountReleasesItsGoogleIdentityForALaterSignUp() {
        DataSource source = database(null);
        JdbcTemplate db = new JdbcTemplate(source);
        long workshop = workshop(db);
        db.update("INSERT INTO users(username,password,email,role,active,taller_id,google_sub) VALUES('u',NULL,'a@x.test','ADMIN',true,?,'sub-1')", workshop);

        // The V38 guards only admit the erasure inside its private context; the trigger under test runs after them.
        db.execute("ALTER TABLE users DISABLE TRIGGER aa_cuenta_perfil_usuario_v38");
        db.execute("ALTER TABLE users DISABLE TRIGGER ab_cuenta_perfil_usuario_normal_v38");
        // What the V38 erasure writes: placeholder name, '!' password, anonymous email, inactive.
        db.update("UPDATE users SET username='Usuario dado de baja', password='!', active=false, email_verificado=false, "
                + "email=gen_random_uuid()::text||'@cuenta-eliminada.invalid', token_version=token_version+1");

        assertThat(db.queryForObject("SELECT google_sub FROM users", String.class)).isNull();
        db.update("INSERT INTO users(username,password,email,role,active,taller_id,google_sub) VALUES('n',NULL,'a@x.test','ADMIN',true,?,'sub-1')", workshop(db));
    }
}
