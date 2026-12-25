package com.leonardorozza.mvgrreparacionesbackend.observability;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class LogRedactorTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "Cuenta de juan.perez+taller@gmail.com.ar sin verificar",
            "Fallo para <juan.perez@example.com>",
            "user=JUAN.PEREZ@EXAMPLE.COM"})
    void emailsNeverRemain(String text) {
        assertThat(LogRedactor.redact(text)).contains("[email]").doesNotContainIgnoringCase("perez", "example.com");
    }

    @ParameterizedTest
    @ValueSource(strings = {"+54 9 11 5555-4444", "+5491155554444", "5491155554444", "1155554444", "11 5555-4444",
            "0351 155-444-333", "(011) 5555-4444", "351-555-4444", "2494555444", "+1 415 555 2671"})
    void phonesNeverRemain(String phone) {
        assertThat(LogRedactor.redact("Aviso a " + phone + " omitido")).isEqualTo("Aviso a [teléfono] omitido");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "pinDesbloqueo=1234 guardado|1234",
            "{\"patronDesbloqueo\":\"1-2-5-8\"}|1-2-5-8",
            "password: Secreta99!|Secreta99!",
            "contraseña = abc123|abc123",
            "access_token=APP_USR-99-abc|APP_USR-99-abc",
            "Authorization: Bearer abc.def.ghi|abc.def.ghi",
            "codigoSeguimiento=AB12CD34|AB12CD34",
            "client_secret='xyz'|xyz",
            "x-signature=ts=1,v1=deadbeef|deadbeef",
            "Set-Cookie: sid=abc|sid=abc"})
    void valuesOfSecretNamesNeverRemain(String text, String secret) {
        assertThat(LogRedactor.redact(text)).contains("[oculto]").doesNotContain(secret);
    }

    @Test void sessionTokensAndOpaqueKeysNeverRemain() {
        String jwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJqdWFuIn0.c2lnbmF0dXJlLXZhbHVl";
        String opaque = "n4bQgYhMfWWaL1qgxVrQFaO7TxsrC4Is0V1sFbDwCgg";
        String digest = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08";
        assertThat(LogRedactor.redact("a " + jwt + " b " + opaque + " c " + digest + " d"))
                .isEqualTo("a [oculto] b [oculto] c [oculto] d");
    }

    @Test void trackingCodesAndQueriesNeverRemainInAddresses() {
        assertThat(LogRedactor.redact("GET /api/seguimiento/AB12CD34/presupuesto/aprobar"))
                .isEqualTo("GET /api/seguimiento/*/presupuesto/aprobar");
        assertThat(LogRedactor.redact("I/O error on https://api.example.org/v1/search?email=x&name=Juan now"))
                .isEqualTo("I/O error on https://api.example.org/v1/search?[oculto] now");
    }

    /** Real texts of the PostgreSQL driver: the detail and the batch carry the row. */
    @Test void rowValuesOfTheDatabaseDriverNeverRemain() {
        assertThat(LogRedactor.redact("""
                ERROR: duplicate key value violates unique constraint "uk_clientes_taller_telefono"
                  Detail: Key (taller_id, telefono)=(7, 1155554444) already exists."""))
                .isEqualTo("ERROR: duplicate key value violates unique constraint \"uk_clientes_taller_telefono\" [detalle oculto]");
        assertThat(LogRedactor.redact("""
                ERROR: null value in column "nombre" of relation "clientes" violates not-null constraint
                  Detail: Failing row contains (12, Juan Pérez, null, Mitre 123)."""))
                .contains("\"nombre\"", "not-null constraint").doesNotContain("Juan", "Mitre");
        assertThat(LogRedactor.redact("""
                Batch entry 0 insert into clientes (nombre,telefono) values (('Juan Pérez'),('x')) was aborted: \
                ERROR: value too long for type character varying(50)  Call getNextException to see other errors in the batch."""))
                .contains("Batch entry was aborted: ERROR: value too long").doesNotContain("Juan", "insert");
        assertThat(LogRedactor.redact("ERROR: invalid input syntax for type bigint: \"Juan Pérez\""))
                .isEqualTo("ERROR: invalid input syntax for type bigint: [oculto]");
        assertThat(LogRedactor.redact("Failed to bind properties under 'mp.amount':\n    Property: mp.amount\n    Value: \"clave privada\"\n    Reason: x"))
                .contains("mp.amount", "Reason").doesNotContain("clave privada");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Evento MP 41 quedó pendiente de reintento (tipo=payment).",
            "Fallo MP al leer un pago (resourceId=98765432109, status=503).",
            "Fallo MP al leer (resourceId=2c9380847e9b451c017ea1bd70ba0219, status=404).",
            "exportacion_autorizada actor=3 taller=7 exportacion=0b7e1c52-6f0e-4a8e-9d53-2f1a7c9b1e11",
            "HikariPool-1 - Added connection org.postgresql.jdbc.PgConnection@3ba987b8",
            "Started Application in 12.345 seconds (process running for 13.001)",
            "Migrating schema \"public\" to version \"70 - precio por suscripcion\"",
            "Sync de 2026-12-25 10:15:30 terminado: 30 of 31 days changed.",
            "Tomcat started on port 8080 (http) with context path '/'",
            "JWT rechazado por no coincidir con el estado actual de la cuenta."})
    void textThatHelpsToDiagnoseStays(String text) {
        assertThat(LogRedactor.redact(text)).isEqualTo(text);
    }

    @Test void nothingToRedactIsHarmless() {
        assertThat(LogRedactor.redact(null)).isNull();
        assertThat(LogRedactor.redact("")).isEmpty();
    }

    @Test void aHugeTextIsCutAndDoesNotStallTheApplication() {
        String text = "a@".repeat(200_000) + "1".repeat(200_000);
        long started = System.nanoTime();
        assertThat(LogRedactor.redact(text).length()).isLessThanOrEqualTo(LogRedactor.LIMIT + 20);
        assertThat(java.time.Duration.ofNanos(System.nanoTime() - started)).isLessThan(java.time.Duration.ofSeconds(2));
    }
}
