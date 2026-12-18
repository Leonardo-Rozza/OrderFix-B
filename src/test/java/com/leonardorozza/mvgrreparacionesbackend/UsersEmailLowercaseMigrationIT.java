package com.leonardorozza.mvgrreparacionesbackend;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V56 lower-cases stored emails, refuses to merge accounts, and forbids upper case afterwards. */
@Testcontainers
class UsersEmailLowercaseMigrationIT {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE);

    private static Flyway flyway(DataSource source, String target) {
        var config = Flyway.configure().dataSource(source).locations("classpath:db/migration").cleanDisabled(false);
        if (target != null) config.target(target);
        return config.load();
    }

    private static DataSource freshDatabaseAt55() {
        DataSource source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        flyway(source, null).clean();
        flyway(source, "55").migrate();
        return source;
    }

    private static long workshop(JdbcTemplate db, String name, boolean active) {
        return db.queryForObject("INSERT INTO talleres(nombre, activo) VALUES(?, ?) RETURNING id", Long.class, name, active);
    }

    private static void user(JdbcTemplate db, String email, String role, long workshop) {
        db.update("INSERT INTO users(username,password,email,role,active,taller_id) VALUES('u','p',?,?,true,?)",
                email, role, workshop);
    }

    @Test
    void existingEmailsAreLowerCasedEvenInAnInactiveWorkshopAndUpperCaseIsRejectedAfterwards() {
        DataSource source = freshDatabaseAt55();
        JdbcTemplate db = new JdbcTemplate(source);
        long open = workshop(db, "Open", true);
        long inactive = workshop(db, "Inactive", true);
        user(db, "Owner@Open.Test", "ADMIN", open);
        user(db, " Staff@Open.Test ", "USER", open);
        user(db, "Gone@Inactive.Test", "ADMIN", inactive);
        // Triggers from V33/V38 refuse user writes in a closed workshop; the migration must still normalize it.
        db.update("UPDATE talleres SET activo = false WHERE id = ?", inactive);

        flyway(source, null).migrate();

        List<String> emails = db.queryForList("SELECT email FROM users ORDER BY id", String.class);
        assertThat(emails).containsExactly("owner@open.test", "staff@open.test", "gone@inactive.test");
        assertThat(db.queryForList("SELECT tgenabled::text FROM pg_trigger WHERE tgrelid = 'users'::regclass "
                + "AND NOT tgisinternal", String.class)).isNotEmpty().containsOnly("O");
        assertThatThrownBy(() -> user(db, "Mixed@Open.Test", "USER", open))
                .hasMessageContaining("ck_users_email_minusculas");
        user(db, "mixed@open.test", "USER", open);
    }

    @Test
    void emailsThatDifferOnlyByCaseOrSpacesAbortTheMigrationWithoutChangingData() {
        DataSource source = freshDatabaseAt55();
        JdbcTemplate db = new JdbcTemplate(source);
        long a = workshop(db, "A", true);
        long b = workshop(db, "B", true);
        user(db, "Same@Case.Test", "ADMIN", a);
        user(db, "same@case.test ", "ADMIN", b);

        assertThatThrownBy(() -> flyway(source, null).migrate())
                .isInstanceOf(FlywayException.class)
                .hasStackTraceContaining("V56")
                .hasStackTraceContaining("emails duplicados");

        assertThat(db.queryForList("SELECT email FROM users ORDER BY id", String.class))
                .containsExactly("Same@Case.Test", "same@case.test ");
    }
}
