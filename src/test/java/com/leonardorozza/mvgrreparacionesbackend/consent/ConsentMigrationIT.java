package com.leonardorozza.mvgrreparacionesbackend.consent;

import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V46 consent tables: integrity checks and append-only guarantees (synthetic data only). */
@Testcontainers
class ConsentMigrationIT {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE);

    private static JdbcTemplate jdbc;
    private long workshop;
    private long otherWorkshop;
    private long user;

    @BeforeAll
    static void migrate() {
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(source);
    }

    @BeforeEach
    void freshFixtures() {
        jdbc.execute("TRUNCATE legal_acceptance, legal_document RESTART IDENTITY");
        workshop = jdbc.queryForObject("INSERT INTO talleres(nombre) VALUES('Consent fixture') RETURNING id", Long.class);
        otherWorkshop = jdbc.queryForObject("INSERT INTO talleres(nombre) VALUES('Other fixture') RETURNING id", Long.class);
        user = newUser(workshop);
    }

    private long newUser(long taller) {
        return jdbc.queryForObject("""
                INSERT INTO users(username,email,password,role,taller_id,active,email_verificado,token_version)
                VALUES('u'||nextval('users_id_seq'),'c'||nextval('users_id_seq')||'@synthetic.invalid','x','ADMIN',?,true,true,0)
                RETURNING id
                """, Long.class, taller);
    }

    private long document(String tipo, String version, String content) {
        return jdbc.queryForObject("""
                INSERT INTO legal_document(tipo,version,titulo,contenido,sha256,publicado_en)
                VALUES(?,?,?,?,encode(sha256(convert_to(?,'UTF8')),'hex'),now()) RETURNING id
                """, Long.class, tipo, version, "Titulo", content, content);
    }

    private void accept(long userId, long tallerId, long documentId, String context) {
        jdbc.update("INSERT INTO legal_acceptance(user_id,taller_id,document_id,aceptado_en,contexto) VALUES(?,?,?,now(),?)",
                userId, tallerId, documentId, context);
    }

    @Test
    void acceptsAMarkdownDocumentWithLinksAndAccents() {
        long id = document("TERMINOS", "1", "# Términos\nVer la [Política de Privacidad](/privacidad). Ñandú ✓");
        assertThat(id).isPositive();
    }

    @Test
    void rejectsAContentHashThatDoesNotMatchTheContent() {
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO legal_document(tipo,version,titulo,contenido,sha256,publicado_en)
                VALUES('TERMINOS','1','T','hola',repeat('a',64),now())
                """)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rejectsPlaceholderMarkers() {
        for (String content : new String[]{"Titular: [CUIT]", "[NOMBRE O RAZÓN SOCIAL] opera", "Mail [EMAIL DE CONTACTO]"}) {
            assertThatThrownBy(() -> document("TERMINOS", "1", content))
                    .as(content).isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    @Test
    void rejectsUnknownTypesAndDuplicateVersions() {
        assertThatThrownBy(() -> document("OTRO", "1", "x")).isInstanceOf(DataIntegrityViolationException.class);
        document("TERMINOS", "1", "x");
        assertThatThrownBy(() -> document("TERMINOS", "1", "y")).isInstanceOf(DataIntegrityViolationException.class);
        document("PRIVACIDAD", "1", "y");
    }

    @Test
    void acceptanceIsUniquePerUserAndDocumentAndBoundToTheUsersWorkshop() {
        long doc = document("TERMINOS", "1", "x");
        accept(user, workshop, doc, "REGISTRO");
        assertThatThrownBy(() -> accept(user, workshop, doc, "REACEPTACION"))
                .isInstanceOf(DataIntegrityViolationException.class);
        long foreign = newUser(otherWorkshop);
        assertThatThrownBy(() -> accept(foreign, workshop, doc, "REGISTRO"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> accept(user, workshop, doc + 99, "REGISTRO"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void acceptanceContextIsClosed() {
        long doc = document("TERMINOS", "1", "x");
        assertThatThrownBy(() -> accept(user, workshop, doc, "OTRO")).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void bothTablesAreAppendOnly() {
        long doc = document("TERMINOS", "1", "x");
        accept(user, workshop, doc, "REGISTRO");
        assertThatThrownBy(() -> jdbc.update("UPDATE legal_document SET titulo='z'")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM legal_document")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE legal_acceptance SET contexto='REACEPTACION'")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM legal_acceptance")).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM legal_acceptance", Integer.class)).isEqualTo(1);
    }

    @Test
    void truncateStillWorksForTests() {
        long doc = document("TERMINOS", "1", "x");
        accept(user, workshop, doc, "REGISTRO");
        jdbc.execute("TRUNCATE legal_acceptance, legal_document");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM legal_document", Integer.class)).isZero();
    }

    @Test
    void shipsWithoutSeedData() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE version='46' AND success", Integer.class)).isEqualTo(1);
    }
}
