package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.fasterxml.jackson.databind.JsonNode;
import com.leonardorozza.mvgrreparacionesbackend.support.IntegrationTestBase;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantContext;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.ExportService;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.PeriodoExport;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.RangoExport;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.StringJoiner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ExportTests extends IntegrationTestBase {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired private ExportService exportService;

    @Test
    void adminExportaExcelConSusDatosYSoloLosSuyos() throws Exception {
        String a = registrar("Taller Export A", "exp-a@test.com");
        activarPro(a); // los cobros son función PRO; el export en sí es para todos los planes
        String b = registrar("Taller Export B", "exp-b@test.com");

        // Datos del taller A: orden con cobro parcial
        JsonNode ingreso = node(authPost("/api/reparaciones/ingreso-rapido", a, json(Map.of(
                "clienteNombre", "ClienteExport", "clienteTelefono", "117301",
                "equipoMarca", "Samsung", "equipoModelo", "A54",
                "descripcionProblema", "pantalla rota", "precioEstimado", 80000)))
                .andExpect(status().isCreated()));
        long repId = ingreso.at("/reparacion/id").asLong();
        String numeroOrden = ingreso.at("/reparacion/numeroOrden").asText();
        authPost("/api/reparaciones/" + repId + "/cobros", a,
                json(Map.of(
                        "monto", 30000,
                        "metodo", "EFECTIVO",
                        "referencia", "EXP-30000",
                        "observaciones", "Nota interna")))
                .andExpect(status().isCreated());

        // Segunda orden del mismo taller con un sobrepago histórico para verificar
        // que el export lo marca sin convertir EstadoPago en un enum incompatible.
        JsonNode ingresoLegacy = node(authPost("/api/reparaciones/ingreso-rapido", a, json(Map.of(
                "clienteNombre", "ClienteLegacy", "clienteTelefono", "117303",
                "equipoMarca", "Nokia", "equipoModelo", "G50",
                "descripcionProblema", "batería", "precioEstimado", 20000)))
                .andExpect(status().isCreated()));
        long repLegacyId = ingresoLegacy.at("/reparacion/id").asLong();
        String numeroOrdenLegacy = ingresoLegacy.at("/reparacion/numeroOrden").asText();
        authPost("/api/reparaciones/" + repLegacyId + "/cobros", a,
                json(Map.of(
                        "monto", 20000,
                        "metodo", "TRANSFERENCIA",
                        "referencia", "EXP-LEGACY")))
                .andExpect(status().isCreated());
        jdbcTemplate.update("UPDATE reparaciones SET precio_estimado = 10000 WHERE id = ?", repLegacyId);

        // Tercera orden: el movimiento anulado permanece en Cobros pero deja de
        // participar en las sumas de la hoja Órdenes.
        JsonNode ingresoAnulado = node(authPost("/api/reparaciones/ingreso-rapido", a, json(Map.of(
                "clienteNombre", "ClienteAnulado", "clienteTelefono", "117304",
                "equipoMarca", "Motorola", "equipoModelo", "G84",
                "descripcionProblema", "conector", "precioEstimado", 15000)))
                .andExpect(status().isCreated()));
        long repAnuladoId = ingresoAnulado.at("/reparacion/id").asLong();
        String numeroOrdenAnulada = ingresoAnulado.at("/reparacion/numeroOrden").asText();
        long cobroAnuladoId = idOf(authPost("/api/reparaciones/" + repAnuladoId + "/cobros", a,
                json(Map.of(
                        "monto", 5000,
                        "metodo", "TARJETA",
                        "referencia", "EXP-ANULADO",
                        "observaciones", "Nota anulada")))
                .andExpect(status().isCreated()));
        authPost("/api/reparaciones/" + repAnuladoId + "/cobros/" + cobroAnuladoId + "/anulacion",
                a, json(Map.of("motivo", "Error de caja")))
                .andExpect(status().isOk());

        // Datos del taller B: NO deben aparecer en el export de A
        authPost("/api/reparaciones/ingreso-rapido", b, json(Map.of(
                "clienteNombre", "ClienteAjeno", "clienteTelefono", "117302",
                "equipoMarca", "Xiaomi", "equipoModelo", "Note12",
                "descripcionProblema", "no enciende"))).andExpect(status().isCreated());

        authGet("/api/export/excel", a).andExpect(status().isGone());
        // This H2 regression covers workbook content. The protected HTTP/reauth flow runs on PostgreSQL in ExportHttpIT.
        byte[] xlsx;
        TenantContext.setTallerId(jdbcTemplate.queryForObject("SELECT taller_id FROM users WHERE email=?",Long.class,"exp-a@test.com"));
        try { xlsx=exportService.exportarExcel(RangoExport.todo(LocalDate.now())); }
        finally { TenantContext.clear(); }

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            assertThat(wb.getSheet("Clientes")).isNotNull();
            assertThat(wb.getSheet("Órdenes")).isNotNull();
            assertThat(wb.getSheet("Cobros")).isNotNull();
            assertThat(wb.getSheet("Presupuestos")).isNotNull();

            String clientes = textoDe(wb.getSheet("Clientes"));
            assertThat(clientes).contains("ClienteExport");
            assertThat(clientes).doesNotContain("ClienteAjeno"); // aislamiento entre talleres

            String ordenes = textoDe(wb.getSheet("Órdenes"));
            assertThat(ordenes).contains("pantalla rota", "Samsung A54", "Cobro parcial");
            assertThat(ordenes).doesNotContain("no enciende");

            Sheet hojaOrdenes = wb.getSheet("Órdenes");
            assertThat(textoDe(hojaOrdenes))
                    .contains("Pendiente de cobro", "Excedente", "Requiere revisión");

            Row ordenParcial = filaPorValor(hojaOrdenes, 0, numeroOrden);
            assertThat(ordenParcial.getCell(12).getNumericCellValue()).isEqualTo(50000);
            assertThat(ordenParcial.getCell(13).getNumericCellValue()).isEqualTo(0);
            assertThat(valor(ordenParcial, 14)).isEqualTo("No");
            assertThat(valor(ordenParcial, 15)).isEqualTo("Cobro parcial");

            Row ordenLegacy = filaPorValor(hojaOrdenes, 0, numeroOrdenLegacy);
            assertThat(ordenLegacy.getCell(12).getNumericCellValue()).isEqualTo(0);
            assertThat(ordenLegacy.getCell(13).getNumericCellValue()).isEqualTo(10000);
            assertThat(valor(ordenLegacy, 14)).isEqualTo("Sí");
            assertThat(valor(ordenLegacy, 15)).isEqualTo("Pagado");

            Row ordenAnulada = filaPorValor(hojaOrdenes, 0, numeroOrdenAnulada);
            assertThat(ordenAnulada.getCell(11).getNumericCellValue()).isEqualTo(0);
            assertThat(ordenAnulada.getCell(12).getNumericCellValue()).isEqualTo(15000);
            assertThat(valor(ordenAnulada, 15)).isEqualTo("Sin cobrar");

            Sheet hojaCobros = wb.getSheet("Cobros");
            String cobros = textoDe(hojaCobros);
            assertThat(cobros)
                    .contains(
                            "Referencia", "Estado", "Anulado el", "Anulado por", "Motivo de anulación",
                            "EXP-30000", "EXP-LEGACY", "EXP-ANULADO",
                            "Efectivo", "Transferencia", "Tarjeta")
                    .doesNotContain("ClienteAjeno");

            Row cobroActivo = filaPorValor(hojaCobros, 1, numeroOrden);
            assertThat(valor(cobroActivo, 5)).isEqualTo("Activo");
            assertThat(valor(cobroActivo, 6)).isEmpty();
            assertThat(valor(cobroActivo, 7)).isEmpty();
            assertThat(valor(cobroActivo, 8)).isEmpty();

            Row cobroAnulado = filaPorValor(hojaCobros, 1, numeroOrdenAnulada);
            assertThat(valor(cobroAnulado, 4)).isEqualTo("EXP-ANULADO");
            assertThat(valor(cobroAnulado, 5)).isEqualTo("Anulado");
            assertThat(valor(cobroAnulado, 6)).isNotBlank();
            assertThat(valor(cobroAnulado, 7)).isEqualTo("Admin");
            assertThat(valor(cobroAnulado, 8)).isEqualTo("Error de caja");
            assertThat(valor(cobroAnulado, 9)).isEqualTo("Nota anulada");
        }
    }

    @Test
    void empleadoUserNoPuedeExportar() throws Exception {
        String admin = registrar("Taller Export C", "exp-c@test.com");
        activarPro(admin);
        authPost("/api/usuarios", admin, json(Map.of(
                "username", "EmpExport", "email", "exp-emp@test.com", "password", "secret123")))
                .andExpect(status().isCreated());
        verificarEmail("exp-emp@test.com");
        String emp = login("exp-emp@test.com", "secret123");

        authGet("/api/export/excel", emp).andExpect(status().isForbidden());
    }

    @Test
    void clientesSheetIsOrderedByApellidoNombreAndId() throws Exception {
        String t = registrar("Taller Export Orden", "exp-orden@test.com");
        String[][] clientes = {
                {"Zoe", "Zapata", "1160000001"}, {"Bruno", "Alvarez", "1160000002"},
                {"Ana", "Alvarez", "1160000003"}, {"Ana", "Alvarez", "1160000004"}};
        for (String[] c : clientes) {
            authPost("/api/clientes", t, json(Map.of("nombre", c[0], "apellido", c[1], "telefono", c[2])))
                    .andExpect(status().isOk());
        }
        byte[] xlsx;
        TenantContext.setTallerId(jdbcTemplate.queryForObject("SELECT taller_id FROM users WHERE email=?", Long.class, "exp-orden@test.com"));
        try { xlsx = exportService.exportarExcel(RangoExport.todo(LocalDate.now())); }
        finally { TenantContext.clear(); }
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            Sheet hoja = wb.getSheet("Clientes");
            StringJoiner orden = new StringJoiner(",");
            for (int i = 4; i <= hoja.getLastRowNum(); i++) {
                orden.add(valor(hoja.getRow(i), 2) + " " + valor(hoja.getRow(i), 1) + " " + valor(hoja.getRow(i), 3));
            }
            assertThat(orden.toString()).isEqualTo(
                    "Alvarez Ana 1160000003,Alvarez Ana 1160000004,Alvarez Bruno 1160000002,Zapata Zoe 1160000001");
        }
    }

    @Test
    void ordersAreSortedByIngresoDateThenId() throws Exception {
        String t = registrar("Taller Export Fechas", "exp-fechas@test.com");
        long a = crearOrden(t, "OrdenA", "1170000001");
        long b = crearOrden(t, "OrdenB", "1170000002");
        long c = crearOrden(t, "OrdenC", "1170000003");
        fijarIngreso(a, "2026-03-05");
        fijarIngreso(b, "2026-01-10");
        fijarIngreso(c, "2026-01-10");

        try (XSSFWorkbook wb = exportar("exp-fechas@test.com", RangoExport.todo(LocalDate.of(2026, 12, 18)))) {
            Sheet hoja = wb.getSheet("Órdenes");
            StringJoiner clientes = new StringJoiner(",");
            for (int i = 4; i <= 6; i++) clientes.add(valor(hoja.getRow(i), 2));
            // Same day: the lower id first. Then the later date.
            assertThat(clientes.toString()).isEqualTo("OrdenB,OrdenC,OrdenA");
        }
    }

    @Test
    void periodFiltersOrdersByIngresoAndPaymentsAndBudgetsByDateInclusiveOfMonthBoundaries() throws Exception {
        String t = registrar("Taller Export Periodo", "exp-periodo@test.com");
        activarPro(t);
        long taller = jdbcTemplate.queryForObject("SELECT taller_id FROM users WHERE email=?", Long.class, "exp-periodo@test.com");
        long finNoviembre = crearOrden(t, "FinNoviembre", "1170000011");
        long inicioDiciembre = crearOrden(t, "InicioDiciembre", "1170000012");
        long finDiciembre = crearOrden(t, "FinDiciembre", "1170000013");
        long inicioEnero = crearOrden(t, "InicioEnero", "1170000014");
        fijarIngreso(finNoviembre, "2026-11-30");
        fijarIngreso(inicioDiciembre, "2026-12-01");
        fijarIngreso(finDiciembre, "2026-12-31");
        fijarIngreso(inicioEnero, "2027-01-01");

        // Payments around the Buenos Aires month change (UTC storage zone: 03:00 UTC is 00:00 there).
        long[] cobros = new long[4];
        int[] montos = {1000, 2000, 4000, 8000};
        for (int i = 0; i < montos.length; i++) {
            cobros[i] = idOf(authPost("/api/reparaciones/" + inicioDiciembre + "/cobros", t,
                    json(Map.of("monto", montos[i], "metodo", "EFECTIVO", "referencia", "PER-" + montos[i])))
                    .andExpect(status().isCreated()));
        }
        fijarCreado("cobros", cobros[0], "2026-12-01 02:59:59");
        fijarCreado("cobros", cobros[1], "2026-12-01 03:00:00");
        fijarCreado("cobros", cobros[2], "2027-01-01 02:59:59");
        fijarCreado("cobros", cobros[3], "2027-01-01 03:00:00");

        long[] presupuestos = new long[4];
        String[] momentos = {"2026-12-01 02:59:59", "2026-12-01 03:00:00", "2027-01-01 02:59:59", "2027-01-01 03:00:00"};
        for (int i = 0; i < momentos.length; i++) {
            jdbcTemplate.update("""
                    INSERT INTO presupuestos(reparacion_id, taller_id, estado, tipo, validez_dias, total, created_at)
                    VALUES (?, ?, 'PENDIENTE', 'ORIGINAL', 7, ?, ?)
                    """, inicioDiciembre, taller, 100 * (i + 1), java.sql.Timestamp.valueOf(momentos[i]));
        }

        RangoExport diciembre = new RangoExport(PeriodoExport.MES_ACTUAL, LocalDate.of(2026, 12, 18),
                LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 1),
                LocalDateTime.of(2026, 12, 1, 3, 0), LocalDateTime.of(2027, 1, 1, 3, 0));
        try (XSSFWorkbook wb = exportar("exp-periodo@test.com", diciembre)) {
            String ordenes = textoDe(wb.getSheet("Órdenes"));
            assertThat(ordenes).contains("InicioDiciembre", "FinDiciembre", "Período: diciembre 2026")
                    .doesNotContain("FinNoviembre", "InicioEnero");
            String pagos = textoDe(wb.getSheet("Cobros"));
            assertThat(pagos).contains("PER-2000", "PER-4000").doesNotContain("PER-1000", "PER-8000");
            Sheet hojaCobros = wb.getSheet("Cobros");
            assertThat(hojaCobros.getRow(4 + 2 + 1).getCell(2).getNumericCellValue()).isEqualTo(6000);
            Sheet hojaPresupuestos = wb.getSheet("Presupuestos");
            assertThat(hojaPresupuestos.getLastRowNum()).isEqualTo(3 + 2);
            assertThat(hojaPresupuestos.getRow(4).getCell(4).getNumericCellValue()).isEqualTo(200);
            assertThat(hojaPresupuestos.getRow(5).getCell(4).getNumericCellValue()).isEqualTo(300);
            // The order's own account still counts all its payments (they belong to the order, not to the period).
            Row fila = filaPorValor(wb.getSheet("Órdenes"), 2, "InicioDiciembre");
            assertThat(fila.getCell(11).getNumericCellValue()).isEqualTo(15000);
            // Clients are never filtered by the period.
            assertThat(textoDe(wb.getSheet("Clientes"))).contains("FinNoviembre", "InicioEnero");
        }
        try (XSSFWorkbook wb = exportar("exp-periodo@test.com", RangoExport.todo(LocalDate.of(2026, 12, 18)))) {
            assertThat(textoDe(wb.getSheet("Órdenes"))).contains("FinNoviembre", "InicioEnero", "Período: todo el historial");
            assertThat(textoDe(wb.getSheet("Cobros"))).contains("PER-1000", "PER-8000");
            assertThat(wb.getSheet("Presupuestos").getLastRowNum()).isEqualTo(3 + 4);
        }
    }

    private XSSFWorkbook exportar(String email, RangoExport rango) throws Exception {
        TenantContext.setTallerId(jdbcTemplate.queryForObject("SELECT taller_id FROM users WHERE email=?", Long.class, email));
        try { return new XSSFWorkbook(new ByteArrayInputStream(exportService.exportarExcel(rango))); }
        finally { TenantContext.clear(); }
    }

    private long crearOrden(String token, String cliente, String telefono) throws Exception {
        return node(authPost("/api/reparaciones/ingreso-rapido", token, json(Map.of(
                "clienteNombre", cliente, "clienteTelefono", telefono,
                "equipoMarca", "Marca", "equipoModelo", "Modelo",
                "descripcionProblema", "falla", "precioEstimado", 100000)))
                .andExpect(status().isCreated())).at("/reparacion/id").asLong();
    }

    private void fijarIngreso(long ordenId, String fecha) {
        jdbcTemplate.update("UPDATE reparaciones SET fecha_ingreso = ? WHERE id = ?", java.sql.Date.valueOf(fecha), ordenId);
    }

    private void fijarCreado(String tabla, long id, String momento) {
        jdbcTemplate.update("UPDATE " + tabla + " SET created_at = ? WHERE id = ?", java.sql.Timestamp.valueOf(momento), id);
    }

    /** Todo el contenido de una hoja como un solo string, para asserts simples. */
    private String textoDe(Sheet hoja) {
        DataFormatter fmt = new DataFormatter();
        StringJoiner sj = new StringJoiner(" | ");
        for (Row fila : hoja) {
            for (Cell celda : fila) {
                sj.add(fmt.formatCellValue(celda));
            }
        }
        return sj.toString();
    }

    private Row filaPorValor(Sheet hoja, int columna, String esperado) {
        for (Row fila : hoja) {
            if (esperado.equals(valor(fila, columna))) {
                return fila;
            }
        }
        throw new AssertionError("No se encontró la fila con valor " + esperado);
    }

    private String valor(Row fila, int columna) {
        Cell celda = fila.getCell(columna);
        return celda == null ? "" : new DataFormatter().formatCellValue(celda);
    }
}
