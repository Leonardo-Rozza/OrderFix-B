package com.leonardorozza.mvgrreparacionesbackend;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.SQLException;
import java.util.Arrays;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
class PostgresMigrationIT {

    private static final Set<String> TABLAS_LEGALES_V27 = Set.of(
            "legal_publicaciones",
            "legal_documento_lineas",
            "legal_documento_versiones",
            "legal_documento_contextos",
            "legal_publicacion_documentos",
            "legal_documento_transiciones",
            "legal_documento_vigentes",
            "legal_documento_reemplazo_lotes",
            "legal_documento_reemplazo_anteriores",
            "legal_documento_reemplazo_sucesoras",
            "legal_requisito_lineas",
            "legal_requisito_audiencias",
            "legal_requisito_versiones",
            "legal_requisito_documentos",
            "legal_publicacion_requisitos",
            "legal_requisito_transiciones",
            "legal_requisito_conjuntos",
            "legal_requisito_conjunto_miembros",
            "legal_requisito_conjuntos_actuales",
            "legal_aceptacion_lotes",
            "legal_aceptaciones",
            "legal_aceptacion_documentos",
            "legal_aceptacion_metadatos",
            "legal_aceptacion_metadatos_cifrados",
            "legal_idempotencia_resultados");

    private static final Set<String> TABLAS_LEGALES_V28 = Set.copyOf(
            Stream.concat(
                            TABLAS_LEGALES_V27.stream(),
                            Stream.of("legal_requisito_agregados", "legal_requisito_agregado_scopes"))
                    .toList());

    /** Only the consent module (V46) keeps `legal_*` tables after V47 removed the previous ledger. */
    private static final Set<String> TABLAS_LEGALES_LATEST = Set.of("legal_document", "legal_acceptance");

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("ordenfix_migration_test")
            .withUsername("ordenfix")
            .withPassword("ordenfix");

    @DynamicPropertySource
    static void configurePostgres(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        registry.add("spring.flyway.baseline-on-migrate", () -> "false");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.properties.hibernate.dialect",
                () -> "org.hibernate.dialect.PostgreSQLDialect");
    }

    @Autowired
    private com.leonardorozza.mvgrreparacionesbackend.persistence.repository.ArticuloRepository articuloRepository;

    @Autowired
    private Flyway flyway;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private com.leonardorozza.mvgrreparacionesbackend.reportes.ReporteRepository reporteRepository;

    @Test
    void appliesAllMigrationsFromScratchAndValidatesJpaSchema() {
        assertThat(flyway.info().pending()).isEmpty();

        assertThat(Arrays.stream(flyway.info().applied())
                .map(MigrationInfo::getVersion)
                .filter(version -> version != null)
                .map(Object::toString))
                .contains("17", "18", "19", "20", "21", "22", "23", "24", "25", "26", "27", "28", "29", "30", "31", "32", "33", "34", "35", "36", "37", "38", "39", "40", "41", "42", "43", "44", "45", "46", "47", "48", "49", "50", "51", "52", "53", "54", "55", "56", "57", "58", "59", "60");

        assertThat(flyway.info().current().getVersion().toString()).isEqualTo("72");

        // V58: the part cost is optional but never negative.
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM pg_constraint WHERE conname = 'repuestos_costo_no_negativo'", Integer.class))
                .isEqualTo(1);

        // V59: the global inflation series is seeded with the 30 official months and has no workshop column.
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM inflacion_mensual", Integer.class))
                .isEqualTo(30);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT valor FROM inflacion_mensual WHERE mes = DATE '2026-11-01'", java.math.BigDecimal.class))
                .isEqualByComparingTo("1.5");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT MIN(mes) FROM inflacion_mensual", java.time.LocalDate.class))
                .isEqualTo(java.time.LocalDate.of(2024, 6, 1));
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'inflacion_mensual' AND column_name = 'taller_id'
                """, Integer.class)).isZero();

        Integer migracionV28Exitosa = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM flyway_schema_history
                WHERE version = '28'
                  AND success = TRUE
                """, Integer.class);
        assertThat(migracionV28Exitosa).isOne();

        String tipoPngQr = jdbcTemplate.queryForObject("""
                SELECT data_type
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name = 'taller_qr_cobro'
                  AND column_name = 'png'
                """, String.class);
        Integer largoShaQr = jdbcTemplate.queryForObject("""
                SELECT character_maximum_length
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name = 'taller_qr_cobro'
                  AND column_name = 'sha256'
                """, Integer.class);
        Integer columnasQrNoNulas = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name = 'taller_qr_cobro'
                  AND column_name IN ('taller_id', 'png', 'sha256')
                  AND is_nullable = 'NO'
                """, Integer.class);
        assertThat(tipoPngQr).isEqualTo("bytea");
        assertThat(largoShaQr).isEqualTo(64);
        assertThat(columnasQrNoNulas).isEqualTo(3);

        String accionBorradoTallerQr = jdbcTemplate.queryForObject("""
                SELECT confdeltype::text
                FROM pg_constraint
                WHERE conname = 'fk_taller_qr_cobro_taller'
                  AND connamespace = 'public'::regnamespace
                """, String.class);
        assertThat(accionBorradoTallerQr).isEqualTo("c");

        Integer primaryKeyQr = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM pg_constraint
                WHERE conrelid = 'public.taller_qr_cobro'::regclass
                  AND contype = 'p'
                """, Integer.class);
        assertThat(primaryKeyQr).isEqualTo(1);

        Integer checksQrValidados = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM pg_constraint
                WHERE conname IN ('ck_taller_qr_cobro_png', 'ck_taller_qr_cobro_sha256')
                  AND connamespace = 'public'::regnamespace
                  AND convalidated = TRUE
                """, Integer.class);
        String definicionCheckPngQr = jdbcTemplate.queryForObject("""
                SELECT pg_get_constraintdef(oid)
                FROM pg_constraint
                WHERE conname = 'ck_taller_qr_cobro_png'
                  AND connamespace = 'public'::regnamespace
                """, String.class);
        String definicionCheckShaQr = jdbcTemplate.queryForObject("""
                SELECT pg_get_constraintdef(oid)
                FROM pg_constraint
                WHERE conname = 'ck_taller_qr_cobro_sha256'
                  AND connamespace = 'public'::regnamespace
                """, String.class);
        assertThat(checksQrValidados).isEqualTo(2);
        assertThat(definicionCheckPngQr).contains("octet_length", "1048576");
        assertThat(definicionCheckShaQr).contains("sha256", "64", "0-9a-f");

        Integer largoAliasCobro = jdbcTemplate.queryForObject("""
                SELECT character_maximum_length
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name = 'talleres'
                  AND column_name = 'alias_cobro'
                """, Integer.class);
        Integer largoTitularCobro = jdbcTemplate.queryForObject("""
                SELECT character_maximum_length
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name = 'talleres'
                  AND column_name = 'titular_cobro'
                """, Integer.class);
        Integer largoEntidadCobro = jdbcTemplate.queryForObject("""
                SELECT character_maximum_length
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name = 'talleres'
                  AND column_name = 'entidad_cobro'
                """, Integer.class);
        assertThat(largoAliasCobro).isEqualTo(120);
        assertThat(largoTitularCobro).isEqualTo(160);
        assertThat(largoEntidadCobro).isEqualTo(120);

        String mostrarEnResumenNullable = jdbcTemplate.queryForObject("""
                SELECT is_nullable
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name = 'talleres'
                  AND column_name = 'mostrar_en_resumen'
                """, String.class);
        String mostrarEnResumenDefault = jdbcTemplate.queryForObject("""
                SELECT column_default
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name = 'talleres'
                  AND column_name = 'mostrar_en_resumen'
                """, String.class);
        assertThat(mostrarEnResumenNullable).isEqualTo("NO");
        assertThat(mostrarEnResumenDefault).isEqualTo("true");

        Boolean mostrarEnResumenNuevoTaller = jdbcTemplate.queryForObject("""
                INSERT INTO talleres (nombre)
                VALUES ('Taller migración V24')
                RETURNING mostrar_en_resumen
                """, Boolean.class);
        assertThat(mostrarEnResumenNuevoTaller).isTrue();

        // V55: the caja switch is NOT NULL and off by default, also for rows inserted without it.
        String cajaNullable = jdbcTemplate.queryForObject("""
                SELECT is_nullable FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'talleres'
                  AND column_name = 'empleados_ven_caja_del_dia'
                """, String.class);
        Boolean cajaNuevoTaller = jdbcTemplate.queryForObject("""
                INSERT INTO talleres (nombre) VALUES ('Taller migración V55')
                RETURNING empleados_ven_caja_del_dia
                """, Boolean.class);
        assertThat(cajaNullable).isEqualTo("NO");
        assertThat(cajaNuevoTaller).isFalse();

        Integer largoReferencia = jdbcTemplate.queryForObject("""
                SELECT character_maximum_length
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name = 'cobros'
                  AND column_name = 'referencia'
                """, Integer.class);
        assertThat(largoReferencia).isEqualTo(120);

        Integer columnasAnulacion = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name = 'cobros'
                  AND column_name IN ('anulado_at', 'anulado_por_id', 'motivo_anulacion')
                  AND is_nullable = 'YES'
                """, Integer.class);
        assertThat(columnasAnulacion).isEqualTo(3);

        String accionBorradoFk = jdbcTemplate.queryForObject("""
                SELECT confdeltype::text
                FROM pg_constraint
                WHERE conname = 'fk_cobros_anulado_por'
                  AND connamespace = 'public'::regnamespace
                """, String.class);
        assertThat(accionBorradoFk).isEqualTo("a");

        Boolean checkAnulacionValidado = jdbcTemplate.queryForObject("""
                SELECT convalidated
                FROM pg_constraint
                WHERE conname = 'ck_cobros_anulacion_completa'
                  AND connamespace = 'public'::regnamespace
                """, Boolean.class);
        assertThat(checkAnulacionValidado).isTrue();

        String definicionCheckAnulacion = jdbcTemplate.queryForObject("""
                SELECT pg_get_constraintdef(oid)
                FROM pg_constraint
                WHERE conname = 'ck_cobros_anulacion_completa'
                  AND connamespace = 'public'::regnamespace
                """, String.class);
        assertThat(definicionCheckAnulacion)
                .contains("anulado_at", "anulado_por_id", "motivo_anulacion", "btrim");

        Integer indicesActivos = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM pg_indexes
                WHERE schemaname = 'public'
                  AND indexname IN (
                    'idx_cobros_reparacion_activo',
                    'idx_cobros_taller_fecha_activo'
                  )
                """, Integer.class);
        assertThat(indicesActivos).isEqualTo(2);

        Integer checksNoValidados = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM pg_constraint
                WHERE conname IN (
                    'ck_reparaciones_precio_estimado_no_negativo',
                    'ck_reparaciones_precio_final_no_negativo',
                    'ck_repuestos_precio_no_negativo',
                    'ck_repuestos_cantidad_positiva',
                    'ck_cobros_monto_positivo',
                    'ck_presupuestos_total_no_negativo',
                    'ck_presupuesto_items_precio_no_negativo',
                    'ck_presupuesto_items_cantidad_positiva',
                    'ck_articulos_precio_no_negativo',
                    'ck_articulos_costo_no_negativo',
                    'ck_articulos_stock_no_negativo',
                    'ck_articulos_stock_minimo_no_negativo'
                )
                  AND connamespace = 'public'::regnamespace
                  AND convalidated = FALSE
                """, Integer.class);
        assertThat(checksNoValidados).isEqualTo(12);
    }

    @Test
    void latestConservaConsentimientoFotosYCuentaSinDatosSemilla() {
        var tablasLegales = jdbcTemplate.queryForList("""
                SELECT table_name
                FROM information_schema.tables
                WHERE table_schema = 'public'
                  AND table_type = 'BASE TABLE'
                  AND table_name LIKE 'legal_%'
                """, String.class);
        assertThat(tablasLegales).containsExactlyInAnyOrderElementsOf(TABLAS_LEGALES_LATEST);
        // V72 publishes the documents; nobody accepted them yet.
        assertTablasLegalesVacias(jdbcTemplate, "public", Set.of("legal_acceptance"));
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM legal_document", Integer.class)).isEqualTo(2);

        var tablasFotosPrivadas = Set.of("reparacion_fotos_privadas", "reparacion_foto_eliminaciones");
        var tablasFotosMigradas = jdbcTemplate.queryForList("""
                SELECT table_name
                FROM information_schema.tables
                WHERE table_schema = 'public'
                  AND table_type = 'BASE TABLE'
                  AND table_name IN ('reparacion_fotos_privadas', 'reparacion_foto_eliminaciones')
                """, String.class);
        assertThat(tablasFotosMigradas).containsExactlyInAnyOrderElementsOf(tablasFotosPrivadas);
        assertTablasLegalesVacias(jdbcTemplate, "public", tablasFotosPrivadas);
        assertTablasLegalesVacias(jdbcTemplate, "public", Set.of("cuenta_reautenticaciones", "cuenta_exportaciones", "cuenta_cierres",
                "cuenta_cierre_confirmaciones", "cuenta_cierre_operaciones", "cuenta_cierre_efectos",
                "cuenta_borrado_lotes", "cuenta_borrado_contextos"));

        String uniqueActorTenant = jdbcTemplate.queryForObject("""
                SELECT pg_get_constraintdef(oid)
                FROM pg_constraint
                WHERE conname = 'uk_users_id_taller_id'
                  AND connamespace = 'public'::regnamespace
                """, String.class);
        assertThat(uniqueActorTenant).isEqualTo("UNIQUE (id, taller_id)");

        Integer funcionesLegalesAnteriores = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM pg_proc funcion
                JOIN pg_namespace esquema ON esquema.oid = funcion.pronamespace
                WHERE esquema.nspname = 'public'
                  AND funcion.proname LIKE 'legal\\_%' ESCAPE '\\'
                  AND funcion.proname <> 'legal_exigir_read_committed'
                """, Integer.class);
        assertThat(funcionesLegalesAnteriores).isZero();
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM pg_proc
                WHERE pronamespace = 'public'::regnamespace AND proname = 'legal_exigir_read_committed'
                """, Integer.class)).isOne();
    }

    @Test
    void v28MigraDesdeV26YV27VacioPreservandoUsuariosYTalleresSinSemillasLegales() {
        String schema = "v27_upgrade_compatible";
        DataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());

        Flyway flywayV26 = flywayDeSchema(dataSource, schema, "26");
        flywayV26.migrate();
        JdbcTemplate schemaJdbc = new JdbcTemplate(dataSource);

        Long tallerId = schemaJdbc.queryForObject("""
                INSERT INTO %s.talleres (nombre)
                VALUES ('Taller preservado V27')
                RETURNING id
                """.formatted(schema), Long.class);
        Long userId = schemaJdbc.queryForObject("""
                INSERT INTO %s.users (username, password, email, role, active, taller_id)
                VALUES ('Usuario preservado V27', 'hash', 'preservado-v27@test.com', 'USER', TRUE, ?)
                RETURNING id
                """.formatted(schema), Long.class, tallerId);
        Integer talleresAntes = schemaJdbc.queryForObject(
                "SELECT COUNT(*) FROM %s.talleres".formatted(schema), Integer.class);
        Integer usersAntes = schemaJdbc.queryForObject(
                "SELECT COUNT(*) FROM %s.users".formatted(schema), Integer.class);

        Flyway flywayV27 = flywayDeSchema(dataSource, schema, "27");
        flywayV27.migrate();

        assertThat(flywayV27.info().current().getVersion().toString()).isEqualTo("27");
        assertThat(schemaJdbc.queryForObject(
                "SELECT COUNT(*) FROM %s.talleres".formatted(schema), Integer.class))
                .isEqualTo(talleresAntes);
        assertThat(schemaJdbc.queryForObject(
                "SELECT COUNT(*) FROM %s.users".formatted(schema), Integer.class))
                .isEqualTo(usersAntes);
        assertThat(schemaJdbc.queryForObject("""
                SELECT nombre
                FROM %s.talleres
                WHERE id = ?
                """.formatted(schema), String.class, tallerId))
                .isEqualTo("Taller preservado V27");
        assertThat(schemaJdbc.queryForObject("""
                SELECT email
                FROM %s.users
                WHERE id = ? AND taller_id = ?
                """.formatted(schema), String.class, userId, tallerId))
                .isEqualTo("preservado-v27@test.com");

        var tablasLegales = schemaJdbc.queryForList("""
                SELECT table_name
                FROM information_schema.tables
                WHERE table_schema = ?
                  AND table_type = 'BASE TABLE'
                  AND table_name LIKE 'legal_%'
                """, String.class, schema);
        assertThat(tablasLegales).containsExactlyInAnyOrderElementsOf(TABLAS_LEGALES_V27);
        assertTablasLegalesVacias(schemaJdbc, schema, TABLAS_LEGALES_V27);

        Flyway flywayV28 = flywayDeSchema(dataSource, schema, "28");
        flywayV28.migrate();

        assertThat(flywayV28.info().current().getVersion().toString()).isEqualTo("28");
        assertThat(schemaJdbc.queryForObject(
                "SELECT COUNT(*) FROM %s.talleres".formatted(schema), Integer.class))
                .isEqualTo(talleresAntes);
        assertThat(schemaJdbc.queryForObject(
                "SELECT COUNT(*) FROM %s.users".formatted(schema), Integer.class))
                .isEqualTo(usersAntes);
        assertThat(schemaJdbc.queryForObject("""
                SELECT nombre
                FROM %s.talleres
                WHERE id = ?
                """.formatted(schema), String.class, tallerId))
                .isEqualTo("Taller preservado V27");
        assertThat(schemaJdbc.queryForObject("""
                SELECT email
                FROM %s.users
                WHERE id = ? AND taller_id = ?
                """.formatted(schema), String.class, userId, tallerId))
                .isEqualTo("preservado-v27@test.com");

        var tablasLegalesV28 = schemaJdbc.queryForList("""
                SELECT table_name
                FROM information_schema.tables
                WHERE table_schema = ?
                  AND table_type = 'BASE TABLE'
                  AND table_name LIKE 'legal_%'
                """, String.class, schema);
        assertThat(tablasLegalesV28)
                .containsExactlyInAnyOrderElementsOf(TABLAS_LEGALES_V28);
        assertTablasLegalesVacias(schemaJdbc, schema, TABLAS_LEGALES_V28);
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void v31ExigeQueLaReautenticacionPertenezcaAlTallerDelUsuario() {
        Long tallerPropio = jdbcTemplate.queryForObject(
                "INSERT INTO talleres (nombre) VALUES ('Taller reauth propio') RETURNING id", Long.class);
        Long tallerAjeno = jdbcTemplate.queryForObject(
                "INSERT INTO talleres (nombre) VALUES ('Taller reauth ajeno') RETURNING id", Long.class);
        Long actor = jdbcTemplate.queryForObject("""
                INSERT INTO users (username, password, email, role, active, taller_id)
                VALUES ('Titular reauth', 'hash de prueba', 'reauth-fk@example.invalid', 'ADMIN', TRUE, ?)
                RETURNING id
                """, Long.class, tallerPropio);
        String insert = """
                INSERT INTO cuenta_reautenticaciones
                    (token_hash, user_id, taller_id, token_version, session_hash, proposito, creada_en, expira_en)
                VALUES (?, ?, ?, 0, ?, 'EXPORTAR', now(), now() + INTERVAL '1 minute')
                """;
        assertThat(jdbcTemplate.update(insert, "a".repeat(64), actor, tallerPropio, "c".repeat(64)))
                .isOne();
        assertThatThrownBy(() -> jdbcTemplate.update(
                insert, "b".repeat(64), actor, tallerAjeno, "d".repeat(64)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause().hasMessageContaining("fk_cuenta_reauth_actor");
    }

    @Test
    void v21AplicaLosChecksNotValidALasEscriturasNuevas() {
        Long tallerId = jdbcTemplate.queryForObject("""
                INSERT INTO talleres (nombre)
                VALUES ('Taller migración V21')
                RETURNING id
                """, Long.class);

        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO articulos (taller_id, nombre, precio, stock, stock_minimo, activo)
                VALUES (?, 'Artículo inválido', -1, 0, 0, TRUE)
                """, tallerId))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .hasMessageContaining("ck_articulos_precio_no_negativo");

        Integer insertados = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM articulos
                WHERE taller_id = ? AND nombre = 'Artículo inválido'
                """, Integer.class, tallerId);
        assertThat(insertados).isZero();
    }

    @Test
    void v60GuardaLaCotizacionDelDolarYLosPreciosEnDolares() {
        // The global rate table is seeded with the last published days and has no workshop column.
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM dolar_cotizacion", Integer.class))
                .isEqualTo(10);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT valor FROM dolar_cotizacion WHERE fecha = DATE '2026-12-18'", java.math.BigDecimal.class))
                .isEqualByComparingTo("1649.18");
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'dolar_cotizacion' AND column_name = 'taller_id'
                """, Integer.class)).isZero();
        for (String valor : new String[] {"0", "0.99", "-1"}) {
            assertThatThrownBy(() -> jdbcTemplate.update(
                    "INSERT INTO dolar_cotizacion (fecha, valor, actualizado_at) VALUES (DATE '2090-01-01', " + valor
                            + ", CURRENT_TIMESTAMP)"))
                    .as(valor).isInstanceOf(DataIntegrityViolationException.class)
                    .rootCause().hasMessageContaining("dolar_cotizacion_rango");
        }

        assertThatThrownBy(() -> jdbcTemplate.update( // the column itself stops at 9999.99
                "INSERT INTO dolar_cotizacion (fecha, valor, actualizado_at) VALUES (DATE '2090-01-01', 10000,"
                        + " CURRENT_TIMESTAMP)")).isInstanceOf(DataIntegrityViolationException.class);

        Long tallerId = jdbcTemplate.queryForObject(
                "INSERT INTO talleres (nombre) VALUES ('Taller migración V60') RETURNING id", Long.class);
        String insert = "INSERT INTO articulos (taller_id, nombre, precio, stock, stock_minimo, activo, costo, costo_usd)"
                + " VALUES (?, 'Pieza', 0, 0, 0, TRUE, ?, ?)";
        jdbcTemplate.update(insert, tallerId, null, 5);
        jdbcTemplate.update(insert, tallerId, 10, null);
        assertThatThrownBy(() -> jdbcTemplate.update(insert, tallerId, 10, 5))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause().hasMessageContaining("articulos_costo_en_pesos_o_dolares");
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO articulos (taller_id, nombre, precio, stock, stock_minimo, activo, costo_usd)"
                        + " VALUES (?, 'Negativa', 0, 0, 0, TRUE, -1)", tallerId))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause().hasMessageContaining("articulos_costo_usd_no_negativo");

        // Workshop settings: a new workshop has no own rate and no markup; each limit is enforced.
        assertThat(jdbcTemplate.queryForMap(
                "SELECT dolar_propio, dolar_propio_fecha, recargo FROM talleres WHERE id = ?", tallerId).values())
                .containsOnlyNulls();
        for (String set : new String[] {
                "dolar_propio = 0.99, dolar_propio_fecha = DATE '2026-12-18'",
                "dolar_propio = 10000, dolar_propio_fecha = DATE '2026-12-18'",
                "dolar_propio = 1500", // a rate without its date
                "dolar_propio_fecha = DATE '2026-12-18'", // a date without its rate
                "recargo = -0.01", "recargo = 1000.01"}) {
            assertThatThrownBy(() -> jdbcTemplate.update("UPDATE talleres SET " + set + " WHERE id = ?", tallerId))
                    .as(set).isInstanceOf(DataIntegrityViolationException.class);
        }
        jdbcTemplate.update("UPDATE talleres SET dolar_propio = 9999.99, dolar_propio_fecha = DATE '2026-12-18',"
                + " recargo = 1000 WHERE id = ?", tallerId);
    }

    @Test
    void lasConsultasDelReporteDeProductosCorrenEnPostgres() {
        Long taller = jdbcTemplate.queryForObject(
                "INSERT INTO talleres (nombre) VALUES ('Taller reporte') RETURNING id", Long.class);
        Long articulo = jdbcTemplate.queryForObject("INSERT INTO articulos (taller_id, nombre, categoria, precio, stock, "
                + "stock_minimo, activo) VALUES (?, 'Funda', 'Fundas', 100, 7, 0, TRUE) RETURNING id", Long.class, taller);
        jdbcTemplate.update("INSERT INTO movimientos_stock (taller_id, articulo_id, tipo, delta, stock_resultante, created_at) "
                + "VALUES (?, ?, 'REPUESTO_AGREGADO', -3, 7, now())", taller, articulo);
        Long venta = jdbcTemplate.queryForObject("INSERT INTO ventas (taller_id, numero, total, operacion_id, vendedor_nombre, "
                + "created_at) VALUES (?, 1, 300, ?, 'V', now()) RETURNING id", Long.class, taller, java.util.UUID.randomUUID());
        jdbcTemplate.update("INSERT INTO venta_items (venta_id, taller_id, posicion, articulo_id, nombre, cantidad, precio) "
                + "VALUES (?, ?, 0, ?, 'Funda', 2, 100), (?, ?, 1, NULL, 'Suelto', 1, 100)", venta, taller, articulo, venta, taller);
        var desde = java.time.LocalDateTime.now().minusDays(2);
        var hasta = desde.plusDays(4);

        assertThat(reporteRepository.lineasVendidas(taller, desde, hasta))
                .extracting("nombre", "categoria", "cantidad").containsExactly(
                        org.assertj.core.groups.Tuple.tuple("Funda", "Fundas", 2),
                        org.assertj.core.groups.Tuple.tuple("Suelto", null, 1));
        assertThat(reporteRepository.uso(taller, java.util.Set.of(
                com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoMovimientoStock.REPUESTO_AGREGADO), desde, hasta))
                .singleElement().extracting("delta").isEqualTo(-3L);
        assertThat(reporteRepository.articulosActivos(taller)).hasSize(1);
        assertThat(reporteRepository.movimientosDesde(taller, desde)).hasSize(1);
        assertThat(reporteRepository.primeraVenta(taller)).isAfter(desde);

        // V67: a blank category would be a second way of having none.
        assertThatThrownBy(() -> jdbcTemplate.update("UPDATE articulos SET categoria = ' ' WHERE id = ?", articulo))
                .rootCause().hasMessageContaining("articulos_categoria_no_vacia");
    }

    @Test
    void laConsultaDePreciosAtrasadosCorreEnPostgres() {
        Long tallerId = jdbcTemplate.queryForObject(
                "INSERT INTO talleres (nombre) VALUES ('Taller precios atrasados') RETURNING id", Long.class);
        String insert = "INSERT INTO articulos (taller_id, nombre, sku, precio, stock, stock_minimo, activo, costo, costo_usd)"
                + " VALUES (?, ?, NULL, ?, 0, 0, ?, ?, ?)";
        jdbcTemplate.update(insert, tallerId, "Pesos atrasado", 100, true, 33000, null);
        jdbcTemplate.update(insert, tallerId, "Dólares atrasado", 100, true, null, 22);
        jdbcTemplate.update(insert, tallerId, "Al día", 99999, true, 33000, null);
        jdbcTemplate.update(insert, tallerId, "Archivado", 100, false, 33000, null);
        jdbcTemplate.update(insert, tallerId, "Sin costo", 0, true, null, null);

        // Rate 1500 and markup 40: factor 1.4, so the widest bound is cost x 1.4 x 0.95 + 95.
        var names = articuloRepository.findPosiblesPreciosAtrasados(
                        tallerId, new java.math.BigDecimal("1500"), new java.math.BigDecimal("1.33"),
                        new java.math.BigDecimal("95"), null)
                .stream().map(a -> a.getNombre()).toList();
        assertThat(names).containsExactlyInAnyOrder("Pesos atrasado", "Dólares atrasado");

        var withoutRate = articuloRepository.findPosiblesPreciosAtrasados(
                        tallerId, java.math.BigDecimal.ZERO, new java.math.BigDecimal("1.33"),
                        new java.math.BigDecimal("95"), "%pesos%")
                .stream().map(a -> a.getNombre()).toList();
        assertThat(withoutRate).containsExactly("Pesos atrasado");
    }

    @Test
    void v25ImponeRelacionUnoAUnoShaHexadecimalYLimiteBytea() {
        Long tallerId = jdbcTemplate.queryForObject("""
                INSERT INTO talleres (nombre)
                VALUES ('Taller QR válido')
                RETURNING id
                """, Long.class);
        jdbcTemplate.update("""
                INSERT INTO taller_qr_cobro (taller_id, png, sha256)
                VALUES (?, ?, ?)
                """, tallerId, new byte[]{1, 2, 3}, "a".repeat(64));

        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO taller_qr_cobro (taller_id, png, sha256)
                VALUES (?, ?, ?)
                """, tallerId, new byte[]{4}, "b".repeat(64)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .hasMessageContaining("taller_qr_cobro_pkey");

        Long tallerShaInvalido = jdbcTemplate.queryForObject("""
                INSERT INTO talleres (nombre)
                VALUES ('Taller QR sha inválido')
                RETURNING id
                """, Long.class);
        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO taller_qr_cobro (taller_id, png, sha256)
                VALUES (?, ?, ?)
                """, tallerShaInvalido, new byte[]{1}, "Z".repeat(64)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .hasMessageContaining("ck_taller_qr_cobro_sha256");

        Long tallerPngInvalido = jdbcTemplate.queryForObject("""
                INSERT INTO talleres (nombre)
                VALUES ('Taller QR png inválido')
                RETURNING id
                """, Long.class);
        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO taller_qr_cobro (taller_id, png, sha256)
                VALUES (?, ?, ?)
                """, tallerPngInvalido, new byte[1_048_577], "c".repeat(64)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .hasMessageContaining("ck_taller_qr_cobro_png");
    }

    @Test
    void v26ImpideMasDeUnAdminTitularPorTaller() {
        String definicionIndice = jdbcTemplate.queryForObject("""
                SELECT indexdef
                FROM pg_indexes
                WHERE schemaname = 'public'
                  AND indexname = 'uk_users_admin_titular_por_taller'
                """, String.class);
        assertThat(definicionIndice).contains("UNIQUE", "taller_id", "role", "ADMIN");

        Boolean indiceValido = jdbcTemplate.queryForObject("""
                SELECT i.indisvalid
                FROM pg_index i
                JOIN pg_class c ON c.oid = i.indexrelid
                JOIN pg_namespace n ON n.oid = c.relnamespace
                WHERE n.nspname = 'public'
                  AND c.relname = 'uk_users_admin_titular_por_taller'
                """, Boolean.class);
        String tallerIdNullable = jdbcTemplate.queryForObject("""
                SELECT is_nullable
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name = 'users'
                  AND column_name = 'taller_id'
                """, String.class);
        Boolean checkRolValidado = jdbcTemplate.queryForObject("""
                SELECT convalidated
                FROM pg_constraint
                WHERE conname = 'ck_users_role'
                  AND connamespace = 'public'::regnamespace
                """, Boolean.class);
        assertThat(indiceValido).isTrue();
        assertThat(tallerIdNullable).isEqualTo("NO");
        assertThat(checkRolValidado).isTrue();

        Long tallerA = jdbcTemplate.queryForObject("""
                INSERT INTO talleres (nombre)
                VALUES ('Taller titular único A')
                RETURNING id
                """, Long.class);
        jdbcTemplate.update("""
                INSERT INTO users (username, password, email, role, active, taller_id)
                VALUES ('Titular A', 'hash', 'titular-a@test.com', 'ADMIN', TRUE, ?)
                """, tallerA);

        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO users (username, password, email, role, active, taller_id)
                VALUES ('Segundo titular A', 'hash', 'titular-a-2@test.com', 'ADMIN', TRUE, ?)
                """, tallerA))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .hasMessageContaining("uk_users_admin_titular_por_taller");

        jdbcTemplate.update("""
                INSERT INTO users (username, password, email, role, active, taller_id)
                VALUES ('Empleado A', 'hash', 'empleado-a@test.com', 'USER', TRUE, ?)
                """, tallerA);

        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO users (username, password, email, role, active, taller_id)
                VALUES ('Sin taller', 'hash', 'sin-taller@test.com', 'USER', TRUE, NULL)
                """))
                // V33 rejects missing ownership before the still-present V26 NOT NULL constraint.
                .isInstanceOf(UncategorizedSQLException.class)
                .rootCause().isInstanceOf(SQLException.class)
                .satisfies(cause -> assertThat(((SQLException) cause).getSQLState()).isEqualTo("P0033"));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM users WHERE email = 'sin-taller@test.com'", Long.class)).isZero();

        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO users (username, password, email, role, active, taller_id)
                VALUES ('Rol desconocido', 'hash', 'rol-desconocido@test.com', 'SUPERVISOR', TRUE, ?)
                """, tallerA))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .hasMessageContaining("ck_users_role");

        Long tallerB = jdbcTemplate.queryForObject("""
                INSERT INTO talleres (nombre)
                VALUES ('Taller titular único B')
                RETURNING id
                """, Long.class);
        jdbcTemplate.update("""
                INSERT INTO users (username, password, email, role, active, taller_id)
                VALUES ('Titular B', 'hash', 'titular-b@test.com', 'ADMIN', TRUE, ?)
                """, tallerB);

        Integer adminsTallerA = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM users
                WHERE taller_id = ? AND role = 'ADMIN'
                """, Integer.class, tallerA);
        assertThat(adminsTallerA).isOne();
    }

    @Test
    void v26RechazaDatosHistoricosIncompatiblesSinElegirUnTitular() {
        assertV26Rechaza("v26_usuario_sin_taller", "existen usuarios sin taller", fixture ->
                fixture.jdbc().update("""
                        INSERT INTO %s.users (username, password, email, role, active)
                        VALUES ('Sin taller', 'hash', 'legacy-sin-taller@test.com', 'USER', TRUE)
                        """.formatted(fixture.schema())));

        assertV26Rechaza("v26_rol_desconocido", "existen roles de usuario desconocidos", fixture -> {
            Long tallerId = fixture.jdbc().queryForObject("""
                    INSERT INTO %s.talleres (nombre)
                    VALUES ('Taller rol legacy')
                    RETURNING id
                    """.formatted(fixture.schema()), Long.class);
            fixture.jdbc().update("""
                    INSERT INTO %s.users (username, password, email, role, active, taller_id)
                    VALUES ('Legacy', 'hash', 'legacy-rol@test.com', 'SUPERVISOR', TRUE, ?)
                    """.formatted(fixture.schema()), tallerId);
        });

        assertV26Rechaza("v26_admins_duplicados", "existen talleres con múltiples ADMIN", fixture -> {
            Long tallerId = fixture.jdbc().queryForObject("""
                    INSERT INTO %s.talleres (nombre)
                    VALUES ('Taller admins legacy')
                    RETURNING id
                    """.formatted(fixture.schema()), Long.class);
            fixture.jdbc().update("""
                    INSERT INTO %s.users (username, password, email, role, active, taller_id)
                    VALUES
                      ('Admin uno', 'hash', 'legacy-admin-1@test.com', 'ADMIN', TRUE, ?),
                      ('Admin dos', 'hash', 'legacy-admin-2@test.com', 'ADMIN', TRUE, ?)
                    """.formatted(fixture.schema()), tallerId, tallerId);
        });
    }

    private void assertTablasLegalesVacias(
            JdbcTemplate jdbc, String schema, Set<String> tablasLegales) {
        assertThat(tablasLegales).allSatisfy(tabla -> {
            Integer filas = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM %s.%s".formatted(schema, tabla), Integer.class);
            assertThat(filas).as("filas semilla en %s.%s", schema, tabla).isZero();
        });
    }

    private void assertV26Rechaza(
            String schema, String mensajeEsperado, Consumer<SchemaFixture> prepararDatos) {
        DataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());

        flywayDeSchema(dataSource, schema, "25").migrate();
        JdbcTemplate schemaJdbc = new JdbcTemplate(dataSource);
        prepararDatos.accept(new SchemaFixture(schema, schemaJdbc));

        assertThatThrownBy(() -> flywayDeSchema(dataSource, schema, null).migrate())
                .isInstanceOf(FlywayException.class)
                .hasStackTraceContaining(mensajeEsperado);
    }

    private Flyway flywayDeSchema(DataSource dataSource, String schema, String target) {
        var configuration = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .schemas(schema)
                .defaultSchema(schema)
                .createSchemas(true);
        if (target != null) {
            configuration.target(target);
        }
        return configuration.load();
    }

    private record SchemaFixture(String schema, JdbcTemplate jdbc) {
    }
}
