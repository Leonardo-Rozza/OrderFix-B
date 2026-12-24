package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.ventas.persistence.Venta;
import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.clientes.persistence.Cliente;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Cobro;
import com.leonardorozza.mvgrreparacionesbackend.equipos.persistence.Equipo;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Presupuesto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoPresupuesto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoPresupuesto;
import com.leonardorozza.mvgrreparacionesbackend.equipos.EquipoTipo;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.MetodoPago;
import com.leonardorozza.mvgrreparacionesbackend.clientes.persistence.ClienteRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.CobroRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.PresupuestoRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.ReparacionRepository;
import com.leonardorozza.mvgrreparacionesbackend.salidas.persistence.CategoriaSalida;
import com.leonardorozza.mvgrreparacionesbackend.salidas.persistence.Salida;
import com.leonardorozza.mvgrreparacionesbackend.salidas.persistence.SalidaRepository;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ExportServiceTest {
    private static final long TALLER_ID = 42L;
    private static final LocalDate INGRESO = LocalDate.of(2026, 9, 10);
    private static final LocalDateTime REGISTRO = LocalDateTime.of(2026, 9, 11, 14, 37, 42);
    /** Column header row (0-based); the report info sits above it and the data starts right below. */
    private static final int ENCABEZADO = 3;
    private static final String PESOS = "\"$\" #,##0.00;[Red]\"$\" -#,##0.00";
    private static final String TOTAL_ORDENES = "Total (sin canceladas ni abandonadas)";
    private static final String TOTAL_COBROS = "Total cobrado (sin anulados)";
    private final ClienteRepository clientes = mock(ClienteRepository.class);
    private final ReparacionRepository reparaciones = mock(ReparacionRepository.class);
    private final CobroRepository cobros = mock(CobroRepository.class);
    private final SalidaRepository salidas = mock(SalidaRepository.class);
    private final PresupuestoRepository presupuestos = mock(PresupuestoRepository.class);
    private final TenantService tenant = mock(TenantService.class);
    // 18/12/2026 14:35 in Buenos Aires; timestamps are stored in UTC, like a Railway JVM.
    private final BusinessCalendar calendario = new BusinessCalendar(
            Clock.fixed(Instant.parse("2026-12-18T17:35:00Z"), ZoneOffset.UTC),
            "America/Argentina/Buenos_Aires", ZoneOffset.UTC);
    private final ExportService servicio = new ExportService(
            clientes, reparaciones, cobros, presupuestos, salidas, tenant, calendario);
    private final RangoExport todo = RangoExport.todo(LocalDate.of(2026, 12, 18));

    @ParameterizedTest
    @ValueSource(strings = {"TABLET", "JOYSTICK"})
    void expandedEquipmentLabelsAreExported(String category) throws Exception {
        configurarDatosSinteticos();
        var rows = reparaciones.findAllByTallerIdOrderByFechaIngresoAscIdAsc(TALLER_ID);
        rows.getFirst().getEquipo().setTipo(EquipoTipo.valueOf(category));
        try (XSSFWorkbook workbook = abrir(servicio.exportarExcel(todo))) {
            comprobarTexto(fila(workbook.getSheet("Órdenes"), 1).getCell(5),
                    category.equals("TABLET") ? "Tablet" : "Joystick");
        }
    }

    @Test
    void textCellsStartingWithFormulaTriggersAreQuotePrefixedWithoutChangingTheValue() throws Exception {
        configurarDatosSinteticos();
        var clientesDelTaller = clientes.findAllByTallerIdOrderByApellidoAscNombreAscIdAsc(TALLER_ID);
        var primera = clientesDelTaller.get(1);
        primera.setApellido("\tTabulado");
        primera.setEmail("\rRetorno");
        primera.setDireccion("-Menos 12");
        var segunda = clientesDelTaller.get(2);
        segunda.setNombre("  =HYPERLINK(\"http://x\")");
        segunda.setDireccion("\n @cmd");
        segunda.setEmail(" +54 11 5555");
        try (XSSFWorkbook workbook = abrir(servicio.exportarExcel(todo))) {
            int checked = 0;
            int dangerous = 0;
            for (var hoja : workbook) {
                for (int r = ENCABEZADO + 1; r <= hoja.getLastRowNum(); r++) {
                    if (hoja.getRow(r) == null) continue;
                    for (Cell cell : hoja.getRow(r)) {
                        if (cell.getCellType() != CellType.STRING) continue;
                        String value = cell.getStringCellValue();
                        boolean trigger = esDisparador(value);
                        assertThat(cell.getCellStyle().getQuotePrefixed()).as(value).isEqualTo(trigger);
                        checked++;
                        if (trigger) dangerous++;
                    }
                }
            }
            assertThat(checked).isGreaterThan(dangerous);
            assertThat(dangerous).isGreaterThanOrEqualTo(10);
            var cliente = fila(workbook.getSheet("Clientes"), 1).getCell(1);
            comprobarTexto(cliente, "=Cliente de prueba");
            assertThat(cliente.getCellStyle().getQuotePrefixed()).isTrue();
            assertThat(fila(workbook.getSheet("Clientes"), 2).getCell(1).getCellStyle().getQuotePrefixed()).isFalse();
            // Leading whitespace does not hide the trigger, and the value itself is untouched.
            var conEspacios = fila(workbook.getSheet("Clientes"), 3);
            comprobarTexto(conEspacios.getCell(1), "  =HYPERLINK(\"http://x\")");
            assertThat(conEspacios.getCell(1).getCellStyle().getQuotePrefixed()).isTrue();
            assertThat(conEspacios.getCell(5).getCellStyle().getQuotePrefixed()).isTrue();
            assertThat(conEspacios.getCell(4).getCellStyle().getQuotePrefixed()).isTrue();
            // A fixed number of styles per workbook, never one per cell.
            assertThat(workbook.getNumCellStyles()).isLessThan(50);
        }
    }

    @Test
    void lasSalidasTienenSuHojaYLasAnuladasNoSuman() throws Exception {
        configurarTallerVacio();
        Salida compra = salida(CategoriaSalida.MERCADERIA, "18500.50", "Módulo A32");
        Salida anulada = salida(CategoriaSalida.OTRO, "999", "=HYPERLINK(\"http://x\")");
        anulada.anular(REGISTRO.plusHours(2), User.builder().username("Titular de prueba").build(), "Cargada dos veces");
        when(salidas.findAllByTallerIdOrderByFechaAscIdAsc(TALLER_ID)).thenReturn(List.of(compra, anulada));

        try (XSSFWorkbook libro = abrir(servicio.exportarExcel(todo))) {
            XSSFSheet hoja = libro.getSheet("Salidas");
            comprobarHoja(hoja, 2, 10, "A4:J6");
            Row primera = fila(hoja, 1);
            comprobarFecha(primera.getCell(0), INGRESO.atStartOfDay(), "dd/MM/yyyy");
            comprobarTexto(primera.getCell(1), "Mercadería y repuestos");
            assertThat(primera.getCell(2).getNumericCellValue()).isEqualTo(18500.5);
            comprobarTexto(primera.getCell(3), "Efectivo");
            comprobarTexto(primera.getCell(4), "Módulo A32");
            comprobarTexto(primera.getCell(5), "Activa");
            comprobarTexto(primera.getCell(6), "Ana");
            Row segunda = fila(hoja, 2);
            comprobarTexto(segunda.getCell(5), "Anulada");
            comprobarTexto(segunda.getCell(8), "Titular de prueba");
            comprobarTexto(segunda.getCell(9), "Cargada dos veces");
            assertThat(segunda.getCell(4).getCellType()).isEqualTo(CellType.STRING);
            Row total = hoja.getRow(ENCABEZADO + 4);
            comprobarTexto(total.getCell(0), "Total de salidas (sin anuladas)");
            assertThat(total.getCell(2).getNumericCellValue()).isEqualTo(18500.5);
        }
    }

    private static Salida salida(CategoriaSalida categoria, String monto, String detalle) {
        return Salida.builder().fecha(INGRESO).categoria(categoria).monto(new BigDecimal(monto)).metodo(MetodoPago.EFECTIVO)
                .detalle(detalle).registradaPorNombre("Ana").createdAt(REGISTRO).build();
    }

    @Test
    void tallerVacioConservaSusHojasEncabezadosYFiltrosSinFilasArtificiales() throws Exception {
        configurarTallerVacio();

        try (XSSFWorkbook libro = abrir(servicio.exportarExcel(todo))) {
            assertThat(libro.getNumberOfSheets()).isEqualTo(5);
            comprobarHoja(libro.getSheet("Clientes"), 0, 6, "A4:F4");
            comprobarHoja(libro.getSheet("Órdenes"), 0, 19, "A4:S4");
            comprobarHoja(libro.getSheet("Cobros"), 0, 10, "A4:J4");
            comprobarHoja(libro.getSheet("Presupuestos"), 0, 7, "A4:G4");
            assertThat(libro.getSheetName(0)).isEqualTo("Clientes");
            assertThat(libro.getSheetName(1)).isEqualTo("Órdenes");
            assertThat(libro.getSheetName(2)).isEqualTo("Cobros");
            assertThat(libro.getSheetName(3)).isEqualTo("Presupuestos");
            comprobarHoja(libro.getSheet("Salidas"), 0, 10, "A4:J4");
            assertThat(libro.getSheetName(4)).isEqualTo("Salidas");
            // No artificial data rows; the sheets that carry totals show zeros, the others end at the header.
            assertThat(libro.getSheet("Clientes").getLastRowNum()).isEqualTo(ENCABEZADO);
            assertThat(libro.getSheet("Presupuestos").getLastRowNum()).isEqualTo(ENCABEZADO);
            Row totalOrdenes = libro.getSheet("Órdenes").getRow(ENCABEZADO + 2);
            comprobarTexto(totalOrdenes.getCell(0), TOTAL_ORDENES);
            for (int col = 10; col <= 13; col++) comprobarImporte(totalOrdenes.getCell(col), 0);
            Row totalCobros = libro.getSheet("Cobros").getRow(ENCABEZADO + 2);
            comprobarTexto(totalCobros.getCell(0), TOTAL_COBROS);
            comprobarImporte(totalCobros.getCell(2), 0);
        }
        verify(cobros, never()).sumByReparacionIds(anyList());
        verificarConsultasDelTaller();
    }

    @Test
    void everySheetStartsWithTheWorkshopNameGenerationMomentAndPeriod() throws Exception {
        configurarDatosSinteticos();
        try (XSSFWorkbook libro = abrir(servicio.exportarExcel(todo))) {
            for (String nombre : List.of("Órdenes", "Cobros", "Presupuestos")) {
                XSSFSheet hoja = libro.getSheet(nombre);
                comprobarTexto(hoja.getRow(0).getCell(0), "Taller Sintético");
                comprobarTexto(hoja.getRow(1).getCell(0), "Generado el 18/12/2026 14:35");
                comprobarTexto(hoja.getRow(2).getCell(0), "Período: todo el historial");
            }
            XSSFSheet clientes = libro.getSheet("Clientes");
            comprobarTexto(clientes.getRow(0).getCell(0), "Taller Sintético");
            comprobarTexto(clientes.getRow(1).getCell(0), "Generado el 18/12/2026 14:35");
            comprobarTexto(clientes.getRow(2).getCell(0), "Clientes: lista completa, sin filtro de período");
            comprobarTexto(libro.getSheet("Órdenes").getRow(ENCABEZADO).getCell(0), "N° orden");
        }
    }

    @Test
    void theHeaderNamesTheChosenMonth() throws Exception {
        configurarTallerVacio();
        try (XSSFWorkbook libro = abrir(servicio.exportarExcel(RangoExport.de(PeriodoExport.MES_ACTUAL, calendario)))) {
            comprobarTexto(libro.getSheet("Cobros").getRow(2).getCell(0), "Período: diciembre 2026");
        }
        try (XSSFWorkbook libro = abrir(servicio.exportarExcel(RangoExport.de(PeriodoExport.MES_ANTERIOR, calendario)))) {
            comprobarTexto(libro.getSheet("Cobros").getRow(2).getCell(0), "Período: noviembre 2026");
        }
    }

    @Test
    void currentMonthQueriesUseTheBusinessMonthBoundsAndClientsStayWhole() throws Exception {
        configurarTallerVacio();
        servicio.exportarExcel(RangoExport.de(PeriodoExport.MES_ACTUAL, calendario));

        verify(reparaciones).findExportablesEntre(TALLER_ID, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 1));
        // 00:00 in Buenos Aires is 03:00 in the UTC storage zone.
        var desde = LocalDateTime.of(2026, 12, 1, 3, 0);
        var hasta = LocalDateTime.of(2027, 1, 1, 3, 0);
        verify(cobros).findAllByTallerIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByIdAsc(TALLER_ID, desde, hasta);
        verify(presupuestos).findAllByTallerIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByIdAsc(TALLER_ID, desde, hasta);
        verify(clientes).findAllByTallerIdOrderByApellidoAscNombreAscIdAsc(TALLER_ID);
        verify(reparaciones, never()).findAllByTallerIdOrderByFechaIngresoAscIdAsc(any());
        verify(cobros, never()).findAllByTallerIdOrderByIdAsc(any());
        verify(presupuestos, never()).findAllByTallerIdOrderByIdAsc(any());
    }

    @Test
    void previousMonthQueriesCoverExactlyThePreviousBusinessMonth() throws Exception {
        configurarTallerVacio();
        servicio.exportarExcel(RangoExport.de(PeriodoExport.MES_ANTERIOR, calendario));

        verify(reparaciones).findExportablesEntre(TALLER_ID, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1));
        var desde = LocalDateTime.of(2026, 11, 1, 3, 0);
        var hasta = LocalDateTime.of(2026, 12, 1, 3, 0);
        verify(cobros).findAllByTallerIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByIdAsc(TALLER_ID, desde, hasta);
        verify(presupuestos).findAllByTallerIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByIdAsc(TALLER_ID, desde, hasta);
    }

    @Test
    void wholeHistoryUsesTheUnfilteredQueries() throws Exception {
        configurarTallerVacio();
        servicio.exportarExcel(todo);

        verificarConsultasDelTaller();
        verify(reparaciones, never()).findExportablesEntre(any(), any(), any());
        verify(cobros, never()).findAllByTallerIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByIdAsc(any(), any(), any());
    }

    @Test
    void exportaTiposUtilizablesYTextoLiteralSinPerderFechasNiHoras() throws Exception {
        configurarDatosSinteticos();
        byte[] archivo = servicio.exportarExcel(todo);

        // Opt-in para revisar el diseño con datos ficticios; el test normal no deja archivos.
        String muestra = System.getProperty("ordenfix.export.sample");
        if (muestra != null && !muestra.isBlank()) {
            Files.write(Path.of(muestra), archivo);
        }

        try (XSSFWorkbook libro = abrir(archivo)) {
            assertThat(libro.getNumberOfSheets()).isEqualTo(5);
            comprobarHoja(libro.getSheet("Clientes"), 3, 6, "A4:F7");
            comprobarHoja(libro.getSheet("Órdenes"), 3, 19, "A4:S7");
            comprobarHoja(libro.getSheet("Cobros"), 2, 10, "A4:J6");
            comprobarHoja(libro.getSheet("Presupuestos"), 2, 7, "A4:G6");

            Row cliente = fila(libro.getSheet("Clientes"), 1);
            comprobarNumero(cliente.getCell(0), 101);
            comprobarTexto(cliente.getCell(1), "=Cliente de prueba");
            comprobarTexto(cliente.getCell(3), "001155001122");
            comprobarTexto(cliente.getCell(5), "+Dirección sintética 123, primer piso");

            Row orden = fila(libro.getSheet("Órdenes"), 1);
            comprobarTexto(orden.getCell(0), "00000042");
            comprobarFecha(orden.getCell(1), INGRESO.atStartOfDay(), "dd/MM/yyyy");
            comprobarTexto(orden.getCell(3), "001155001122");
            comprobarTexto(libro.getSheet("Órdenes").getRow(ENCABEZADO).getCell(5), "Tipo de equipo");
            comprobarTexto(libro.getSheet("Órdenes").getRow(ENCABEZADO).getCell(6), "Serie / IMEI");
            comprobarTexto(orden.getCell(5), "Celular");
            comprobarTexto(orden.getCell(6), "000123456789012");
            comprobarTexto(fila(libro.getSheet("Órdenes"), 2).getCell(5), "Notebook");
            comprobarTexto(fila(libro.getSheet("Órdenes"), 3).getCell(5), "Consola");
            comprobarTexto(orden.getCell(7), "=SUM(1,2)\nPantalla sin imagen; conservar el texto original.");
            comprobarImporte(orden.getCell(10), 80250.75);
            comprobarImporte(orden.getCell(11), 30000.25);
            comprobarImporte(orden.getCell(12), 50250.50);
            comprobarImporte(orden.getCell(13), 0);
            comprobarFecha(orden.getCell(16), INGRESO.plusDays(2).atStartOfDay(), "dd/MM/yyyy");
            comprobarFecha(orden.getCell(17), INGRESO.plusDays(32).atStartOfDay(), "dd/MM/yyyy");
            comprobarTexto(orden.getCell(18), "SYNTHETIC-001");

            Row cobro = fila(libro.getSheet("Cobros"), 1);
            comprobarFecha(cobro.getCell(0), REGISTRO, "dd/MM/yyyy HH:mm");
            comprobarTexto(cobro.getCell(1), "00000042");
            comprobarImporte(cobro.getCell(2), 30000.25);
            comprobarTexto(cobro.getCell(4), "@referencia sintética");
            comprobarTexto(cobro.getCell(9), "-Nota de control manual, pago recibido fuera de OrdenFix");
            Row anulado = fila(libro.getSheet("Cobros"), 2);
            comprobarFecha(anulado.getCell(6), REGISTRO.plusHours(2), "dd/MM/yyyy HH:mm");
            comprobarTexto(anulado.getCell(5), "Anulado");
            comprobarTexto(anulado.getCell(7), "Titular de prueba");

            Row presupuesto = fila(libro.getSheet("Presupuestos"), 1);
            comprobarFecha(presupuesto.getCell(0), REGISTRO.minusDays(1), "dd/MM/yyyy HH:mm");
            comprobarImporte(presupuesto.getCell(4), 80250.75);
            comprobarFecha(presupuesto.getCell(5), REGISTRO.plusDays(7), "dd/MM/yyyy HH:mm");
            comprobarFecha(presupuesto.getCell(6), REGISTRO.minusHours(1), "dd/MM/yyyy HH:mm");

            for (var hoja : libro) {
                for (Row fila : hoja) {
                    for (Cell celda : fila) {
                        assertThat(celda.getCellType()).isNotEqualTo(CellType.FORMULA);
                        if (celda.getCellType() == CellType.STRING)
                            assertThat(celda.getStringCellValue()).doesNotContain("SYNTHETIC-PIN", "SYNTHETIC-PATTERN");
                    }
                }
            }
        }
        verificarConsultasDelTaller();
        verify(cobros).sumByReparacionIds(List.of(201L, 202L, 203L));
    }

    @Test
    void opcionalesAusentesQuedanVaciosConFormatoLegible() throws Exception {
        configurarDatosSinteticos();
        try (XSSFWorkbook libro = abrir(servicio.exportarExcel(todo))) {
            Row cliente = fila(libro.getSheet("Clientes"), 2);
            comprobarVacio(cliente, 4, 5);
            Row orden = fila(libro.getSheet("Órdenes"), 2);
            comprobarVacio(orden, 1, 6, 9, 16, 17, 18);
            comprobarTexto(fila(libro.getSheet("Órdenes"), 3).getCell(0), "#203");
            comprobarVacio(fila(libro.getSheet("Cobros"), 1), 6, 7, 8);
            comprobarVacio(fila(libro.getSheet("Presupuestos"), 2), 0, 5, 6);
            assertThat(fila(libro.getSheet("Órdenes"), 1).getCell(7).getCellStyle().getWrapText()).isTrue();
            assertThat(fila(libro.getSheet("Clientes"), 1).getCell(5).getCellStyle().getWrapText()).isTrue();
        }
    }

    @Test
    void ordersTotalsSkipCancelledAndAbandonedOrdersButKeepTheirRows() throws Exception {
        when(tenant.currentTallerRef()).thenReturn(taller());
        Cliente ana = Cliente.builder().id(1L).nombre("Ana").apellido("Paz").build();
        Reparacion abierta = orden(1L, "A-1", ana, "LG", "K10", new BigDecimal("100.00"));
        Reparacion sobrepagada = orden(2L, "A-2", ana, "LG", "K11", new BigDecimal("50.00"));
        sobrepagada.setEstado(EstadoReparacion.ENTREGADO);
        Reparacion cancelada = orden(3L, "A-3", ana, "LG", "K12", BigDecimal.ZERO);
        cancelada.setPrecioFinal(new BigDecimal("20.00"));
        cancelada.setEstado(EstadoReparacion.CANCELADO);
        Reparacion abandonada = orden(4L, "A-4", ana, "LG", "K13", new BigDecimal("500.00"));
        abandonada.setEstado(EstadoReparacion.ABANDONADO);
        configurarVacio();
        when(reparaciones.findAllByTallerIdOrderByFechaIngresoAscIdAsc(TALLER_ID))
                .thenReturn(List.of(abierta, sobrepagada, cancelada, abandonada));
        when(cobros.sumByReparacionIds(List.of(1L, 2L, 3L, 4L))).thenReturn(List.<Object[]>of(
                new Object[]{1L, new BigDecimal("40.00")}, new Object[]{2L, new BigDecimal("80.00")},
                new Object[]{3L, new BigDecimal("20.00")}));

        try (XSSFWorkbook libro = abrir(servicio.exportarExcel(todo))) {
            XSSFSheet hoja = libro.getSheet("Órdenes");
            // The cancelled and abandoned orders stay in the sheet with their own figures and a readable state.
            comprobarTexto(fila(hoja, 3).getCell(8), "Cancelado");
            comprobarImporte(fila(hoja, 3).getCell(10), 20);
            comprobarTexto(fila(hoja, 4).getCell(8), "Abandonado");
            comprobarImporte(fila(hoja, 4).getCell(10), 500);
            // Totals: 100 + 50 | 40 + 80 | 60 + 0 | 0 + 30, one blank row after the data.
            assertThat((Object) hoja.getRow(ENCABEZADO + 5)).isNull();
            Row totales = hoja.getRow(ENCABEZADO + 6);
            comprobarTexto(totales.getCell(0), TOTAL_ORDENES);
            comprobarImporte(totales.getCell(10), 150);
            comprobarImporte(totales.getCell(11), 120);
            comprobarImporte(totales.getCell(12), 60);
            comprobarImporte(totales.getCell(13), 30);
            // The totals row is outside the filter and sheds the zebra style of data rows.
            assertThat(hoja.getCTWorksheet().getAutoFilter().getRef()).isEqualTo("A4:S8");
            assertThat(((org.apache.poi.xssf.usermodel.XSSFCellStyle) totales.getCell(10).getCellStyle()).getFont().getBold()).isTrue();
        }
    }

    @Test
    void paymentsTotalLeavesOutAnnulledMovementsAndPresupuestosHaveNoTotals() throws Exception {
        configurarDatosSinteticos();
        try (XSSFWorkbook libro = abrir(servicio.exportarExcel(todo))) {
            XSSFSheet hoja = libro.getSheet("Cobros");
            assertThat((Object) hoja.getRow(ENCABEZADO + 3)).isNull();
            Row totales = hoja.getRow(ENCABEZADO + 4);
            comprobarTexto(totales.getCell(0), TOTAL_COBROS);
            comprobarImporte(totales.getCell(2), 30000.25);
            assertThat(hoja.getCTWorksheet().getAutoFilter().getRef()).isEqualTo("A4:J6");
            // The annulled movement is still listed above.
            comprobarImporte(fila(hoja, 2).getCell(2), 5000.50);
            assertThat(libro.getSheet("Presupuestos").getLastRowNum()).isEqualTo(ENCABEZADO + 2);
        }
    }

    @Test
    void enumsAreExportedAsReadableSpanishLabels() throws Exception {
        configurarDatosSinteticos();
        var ordenes = reparaciones.findAllByTallerIdOrderByFechaIngresoAscIdAsc(TALLER_ID);
        ordenes.get(0).setEstado(EstadoReparacion.EN_DIAGNOSTICO);
        ordenes.get(1).setEstado(EstadoReparacion.ESPERANDO_REPUESTO);
        try (XSSFWorkbook libro = abrir(servicio.exportarExcel(todo))) {
            XSSFSheet hoja = libro.getSheet("Órdenes");
            comprobarTexto(hoja.getRow(ENCABEZADO).getCell(8), "Estado de reparación");
            comprobarTexto(hoja.getRow(ENCABEZADO).getCell(15), "Estado de pago");
            comprobarTexto(fila(hoja, 1).getCell(8), "En diagnóstico");
            comprobarTexto(fila(hoja, 2).getCell(8), "Esperando repuesto");
            comprobarTexto(fila(hoja, 3).getCell(8), "Ingresado");
            comprobarTexto(fila(hoja, 1).getCell(15), "Cobro parcial");
            comprobarTexto(fila(hoja, 2).getCell(15), "Sin cobrar");

            XSSFSheet cobrosHoja = libro.getSheet("Cobros");
            comprobarTexto(cobrosHoja.getRow(ENCABEZADO).getCell(3), "Método de cobro");
            comprobarTexto(fila(cobrosHoja, 1).getCell(3), "Transferencia");
            comprobarTexto(fila(cobrosHoja, 2).getCell(3), "Efectivo");
            comprobarTexto(fila(cobrosHoja, 1).getCell(5), "Activo");

            XSSFSheet presupuestosHoja = libro.getSheet("Presupuestos");
            comprobarTexto(presupuestosHoja.getRow(ENCABEZADO).getCell(2), "Tipo de presupuesto");
            comprobarTexto(presupuestosHoja.getRow(ENCABEZADO).getCell(3), "Estado de presupuesto");
            comprobarTexto(fila(presupuestosHoja, 1).getCell(2), "Original");
            comprobarTexto(fila(presupuestosHoja, 1).getCell(3), "Aprobado");
            comprobarTexto(fila(presupuestosHoja, 2).getCell(2), "Adicional");
            comprobarTexto(fila(presupuestosHoja, 2).getCell(3), "Pendiente");
        }
    }

    @ParameterizedTest
    @CsvSource({"PAGADO,Pagado", "SIN_COBRAR,Sin cobrar", "PARCIAL,Cobro parcial"})
    void paymentStatesAreReadable(String estado, String etiqueta) {
        assertThat(EtiquetasExport.estadoPago(com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoPago.valueOf(estado)))
                .isEqualTo(etiqueta);
    }

    @Test
    void everyEnumValueHasALabel() {
        for (EstadoReparacion e : EstadoReparacion.values()) assertThat(EtiquetasExport.estadoOrden(e)).isNotBlank().doesNotContain("_");
        for (MetodoPago m : MetodoPago.values()) assertThat(EtiquetasExport.metodo(m)).isNotBlank().doesNotContain("_");
        for (EstadoPresupuesto e : EstadoPresupuesto.values()) assertThat(EtiquetasExport.estadoPresupuesto(e)).isNotBlank();
        for (TipoPresupuesto t : TipoPresupuesto.values()) assertThat(EtiquetasExport.tipoPresupuesto(t)).isNotBlank();
        assertThat(EtiquetasExport.estadoOrden(EstadoReparacion.CANCELADO)).isEqualTo("Cancelado");
        assertThat(EtiquetasExport.estadoOrden(EstadoReparacion.ABANDONADO)).isEqualTo("Abandonado");
    }

    @Test
    void missingNameAndEquipmentPartsDoNotPrintNull() throws Exception {
        when(tenant.currentTallerRef()).thenReturn(taller());
        Cliente soloApellido = Cliente.builder().id(1L).nombre(null).apellido("Paz").build();
        Cliente soloNombre = Cliente.builder().id(2L).nombre(" Ana ").apellido(null).build();
        Cliente ninguno = Cliente.builder().id(3L).nombre(" ").apellido(null).build();
        Reparacion a = orden(1L, "N-1", soloApellido, "Samsung", null, BigDecimal.TEN);
        Reparacion b = orden(2L, "N-2", soloNombre, null, " A54 ", BigDecimal.TEN);
        Reparacion c = orden(3L, "N-3", ninguno, null, null, BigDecimal.TEN);
        configurarVacio();
        when(reparaciones.findAllByTallerIdOrderByFechaIngresoAscIdAsc(TALLER_ID)).thenReturn(List.of(a, b, c));

        try (XSSFWorkbook libro = abrir(servicio.exportarExcel(todo))) {
            XSSFSheet hoja = libro.getSheet("Órdenes");
            comprobarTexto(fila(hoja, 1).getCell(2), "Paz");
            comprobarTexto(fila(hoja, 1).getCell(4), "Samsung");
            comprobarTexto(fila(hoja, 2).getCell(2), "Ana");
            comprobarTexto(fila(hoja, 2).getCell(4), "A54");
            comprobarVacio(fila(hoja, 3), 2, 4);
            for (Row fila : hoja) {
                for (Cell celda : fila) {
                    if (celda.getCellType() == CellType.STRING) assertThat(celda.getStringCellValue()).doesNotContain("null");
                }
            }
        }
    }

    @Test
    void currencyCellsUseTheArgentinePesoFormat() throws Exception {
        configurarDatosSinteticos();
        try (XSSFWorkbook libro = abrir(servicio.exportarExcel(todo))) {
            assertThat(fila(libro.getSheet("Órdenes"), 1).getCell(10).getCellStyle().getDataFormatString()).isEqualTo(PESOS);
            assertThat(fila(libro.getSheet("Cobros"), 1).getCell(2).getCellStyle().getDataFormatString()).isEqualTo(PESOS);
            assertThat(fila(libro.getSheet("Presupuestos"), 1).getCell(4).getCellStyle().getDataFormatString()).isEqualTo(PESOS);
            assertThat(libro.getSheet("Cobros").getRow(ENCABEZADO + 4).getCell(2).getCellStyle().getDataFormatString()).isEqualTo(PESOS);
        }
    }

    private static boolean esDisparador(String valor) {
        if (valor.isEmpty()) return false;
        if (valor.charAt(0) == '\t' || valor.charAt(0) == '\r') return true;
        String sinEspacios = valor.stripLeading();
        return !sinEspacios.isEmpty() && "=+-@".indexOf(sinEspacios.charAt(0)) >= 0;
    }

    private Taller taller() {
        return Taller.builder().id(TALLER_ID).nombre("Taller Sintético").build();
    }

    private void configurarVacio() {
        when(clientes.findAllByTallerIdOrderByApellidoAscNombreAscIdAsc(TALLER_ID)).thenReturn(List.of());
        when(reparaciones.findAllByTallerIdOrderByFechaIngresoAscIdAsc(TALLER_ID)).thenReturn(List.of());
        when(cobros.findAllByTallerIdOrderByIdAsc(TALLER_ID)).thenReturn(List.of());
        when(presupuestos.findAllByTallerIdOrderByIdAsc(TALLER_ID)).thenReturn(List.of());
    }

    private void configurarTallerVacio() {
        when(tenant.currentTallerRef()).thenReturn(taller());
        configurarVacio();
    }

    private void configurarDatosSinteticos() {
        when(tenant.currentTallerRef()).thenReturn(taller());
        Cliente ana = Cliente.builder().id(101L).nombre("=Cliente de prueba").apellido("Pérez")
                .telefono("001155001122").email("ana@synthetic.invalid")
                .direccion("+Dirección sintética 123, primer piso").build();
        Cliente bruno = Cliente.builder().id(102L).nombre("Bruno").apellido("Gómez")
                .telefono("+5491155003344").build();
        Cliente carla = Cliente.builder().id(103L).nombre("Carla").apellido("Fernández")
                .telefono("001155005566").email("carla@synthetic.invalid")
                .direccion("Avenida de prueba 456, departamento 12. Entrada por el pasillo lateral.").build();
        Reparacion primera = orden(201L, "00000042", ana, "Samsung", "Galaxy A54", new BigDecimal("80250.75"));
        primera.getEquipo().setTipo(EquipoTipo.CELULAR);
        primera.getEquipo().setImei("000123456789012");
        primera.setPinDesbloqueoCifrado("SYNTHETIC-PIN");
        primera.setPatronDesbloqueoCifrado("SYNTHETIC-PATTERN");
        primera.setFechaIngreso(INGRESO);
        primera.setFechaEntrega(INGRESO.plusDays(2));
        primera.setGarantiaFin(INGRESO.plusDays(32));
        primera.setTecnico(User.builder().username("Técnica de prueba").build());
        primera.setCodigoSeguimiento("SYNTHETIC-001");
        primera.setDescripcionProblema("=SUM(1,2)\nPantalla sin imagen; conservar el texto original.");
        Reparacion segunda = orden(202L, "ORD-2026-0043", bruno, "Lenovo", "ThinkPad", new BigDecimal("15000.00"));
        Reparacion tercera = orden(203L, null, carla, "Sony", "PlayStation 5", BigDecimal.ZERO);
        segunda.getEquipo().setTipo(EquipoTipo.NOTEBOOK);
        tercera.getEquipo().setTipo(EquipoTipo.CONSOLA);
        tercera.setFechaIngreso(INGRESO.plusDays(1));
        tercera.setDescripcionProblema("No enciende. Diagnóstico pendiente y revisión de conector de carga.");
        Cobro activo = Cobro.builder().id(301L).reparacion(primera).monto(new BigDecimal("30000.25"))
                .metodo(MetodoPago.TRANSFERENCIA).createdAt(REGISTRO).referencia("@referencia sintética")
                .observaciones("-Nota de control manual, pago recibido fuera de OrdenFix").build();
        Cobro anulado = Cobro.builder().id(302L).reparacion(segunda).monto(new BigDecimal("5000.50"))
                .metodo(MetodoPago.EFECTIVO).createdAt(REGISTRO.minusHours(3)).referencia("SYNTHETIC-ANULADO")
                .observaciones("Registro conservado en el historial").build();
        anulado.anular(REGISTRO.plusHours(2), User.builder().username("Titular de prueba").build(), "Carga duplicada de prueba");
        Presupuesto aprobado = Presupuesto.builder().id(401L).reparacion(primera).estado(EstadoPresupuesto.APROBADO)
                .total(new BigDecimal("80250.75")).createdAt(REGISTRO.minusDays(1))
                .validoHasta(REGISTRO.plusDays(7)).fechaRespuesta(REGISTRO.minusHours(1)).build();
        Presupuesto pendiente = Presupuesto.builder().id(402L).reparacion(tercera).tipo(TipoPresupuesto.ADICIONAL)
                .total(BigDecimal.ZERO).build();
        when(clientes.findAllByTallerIdOrderByApellidoAscNombreAscIdAsc(TALLER_ID)).thenReturn(List.of(ana, bruno, carla));
        when(reparaciones.findAllByTallerIdOrderByFechaIngresoAscIdAsc(TALLER_ID)).thenReturn(List.of(primera, segunda, tercera));
        when(cobros.findAllByTallerIdOrderByIdAsc(TALLER_ID)).thenReturn(List.of(activo, anulado));
        when(presupuestos.findAllByTallerIdOrderByIdAsc(TALLER_ID)).thenReturn(List.of(aprobado, pendiente));
        when(cobros.sumByReparacionIds(List.of(201L, 202L, 203L)))
                .thenReturn(List.<Object[]>of(new Object[]{201L, new BigDecimal("30000.25")}));
    }

    @Test
    void unaVentaDeMostradorApareceEntreLosCobrosConSuNumero() throws Exception {
        configurarDatosSinteticos();
        when(cobros.findAllByTallerIdOrderByIdAsc(TALLER_ID)).thenReturn(List.of(Cobro.builder().id(303L)
                .venta(Venta.builder().numero(17).build()).monto(new BigDecimal("12000.00"))
                .metodo(MetodoPago.EFECTIVO).createdAt(REGISTRO).build()));
        try (XSSFWorkbook libro = abrir(servicio.exportarExcel(todo))) {
            XSSFSheet hoja = libro.getSheet("Cobros");
            comprobarTexto(hoja.getRow(ENCABEZADO).getCell(1), "Orden o venta");
            comprobarTexto(fila(hoja, 1).getCell(1), "Venta N.º 17");
            assertThat(fila(hoja, 1).getCell(2).getNumericCellValue()).isEqualTo(12000);
        }
    }

    @Test
    void usaLosColoresDeLaAplicacion() throws Exception {
        configurarDatosSinteticos();
        try (XSSFWorkbook libro = abrir(servicio.exportarExcel(todo))) {
            for (var hoja : libro) {
                XSSFSheet actual = (XSSFSheet) hoja;
                assertThat(actual.getRow(0).getCell(1).getCellStyle().getFillForegroundXSSFColor().getARGBHex()).isEqualTo("FF16171A");
                assertThat(actual.getRow(ENCABEZADO).getCell(0).getCellStyle().getFillForegroundXSSFColor().getARGBHex()).isEqualTo("FFFF6A1A");
            }
            XSSFSheet cobros = libro.getSheet("Cobros");
            assertThat(libro.getFontAt(cobros.getRow(ENCABEZADO + 1).getCell(2).getCellStyle().getFontIndex()).getStrikeout()).isFalse();
            assertThat(libro.getFontAt(cobros.getRow(ENCABEZADO + 2).getCell(2).getCellStyle().getFontIndex()).getStrikeout()).isTrue();
        }
    }

    private Reparacion orden(long id, String numero, Cliente cliente, String marca, String modelo, BigDecimal total) {
        Equipo equipo = Equipo.builder().cliente(cliente).marca(marca).modelo(modelo).build();
        return Reparacion.builder().id(id).numeroOrden(numero).equipo(equipo)
                .precioEstimado(total).descripcionProblema("Revisión de equipo").build();
    }

    private XSSFWorkbook abrir(byte[] bytes) throws Exception {
        return new XSSFWorkbook(new ByteArrayInputStream(bytes));
    }

    /** The n-th data row (1-based), right below the column header. */
    private Row fila(XSSFSheet hoja, int n) {
        return hoja.getRow(ENCABEZADO + n);
    }

    private void comprobarHoja(XSSFSheet hoja, int filasDatos, int columnas, String filtro) {
        assertThat(hoja).isNotNull();
        assertThat(hoja.getRow(ENCABEZADO).getLastCellNum()).isEqualTo((short) columnas);
        for (int fila = ENCABEZADO + 1; fila <= ENCABEZADO + filasDatos; fila++) {
            assertThat((Object) hoja.getRow(fila)).as("data row " + fila).isNotNull();
        }
        assertThat(hoja.getCTWorksheet().isSetAutoFilter()).isTrue();
        assertThat(hoja.getCTWorksheet().getAutoFilter().getRef()).isEqualTo(filtro);
        assertThat(hoja.getPaneInformation()).isNotNull();
        assertThat(hoja.getPaneInformation().isFreezePane()).isTrue();
        // The info rows and the column header stay visible while scrolling.
        assertThat(hoja.getPaneInformation().getHorizontalSplitPosition()).isEqualTo((short) (ENCABEZADO + 1));
        assertThat(hoja.getRepeatingRows()).isNotNull();
        assertThat(hoja.getRepeatingRows().getFirstRow()).isEqualTo(ENCABEZADO);
        assertThat(hoja.getRepeatingRows().getLastRow()).isEqualTo(ENCABEZADO);
        for (int col = 0; col < columnas; col++) {
            assertThat(hoja.getRow(ENCABEZADO).getCell(col).getCellType()).isEqualTo(CellType.STRING);
            assertThat(hoja.getColumnWidth(col)).isBetween(8 * 256, 60 * 256);
        }
    }

    private void comprobarTexto(Cell celda, String esperado) {
        assertThat(celda).as("cell for " + esperado).isNotNull();
        assertThat(celda.getCellType()).isEqualTo(CellType.STRING);
        assertThat(celda.getStringCellValue()).isEqualTo(esperado);
    }

    private void comprobarNumero(Cell celda, double esperado) {
        assertThat(celda).isNotNull();
        assertThat(celda.getCellType()).isEqualTo(CellType.NUMERIC);
        assertThat(celda.getNumericCellValue()).isEqualTo(esperado);
    }

    private void comprobarImporte(Cell celda, double esperado) {
        comprobarNumero(celda, esperado);
        assertThat(celda.getCellStyle().getDataFormatString()).contains("$", "0.00");
    }

    private void comprobarFecha(Cell celda, LocalDateTime esperada, String formato) {
        assertThat(celda.getCellType()).isEqualTo(CellType.NUMERIC);
        assertThat(DateUtil.isCellDateFormatted(celda)).isTrue();
        assertThat(celda.getLocalDateTimeCellValue()).isEqualTo(esperada);
        assertThat(celda.getCellStyle().getDataFormatString()).isEqualToIgnoringCase(formato);
    }

    private void comprobarVacio(Row fila, int... columnas) {
        for (int col : columnas) {
            Cell celda = fila.getCell(col);
            assertThat(celda == null || celda.getCellType() == CellType.BLANK).isTrue();
        }
    }

    private void verificarConsultasDelTaller() {
        verify(clientes).findAllByTallerIdOrderByApellidoAscNombreAscIdAsc(TALLER_ID);
        verify(reparaciones).findAllByTallerIdOrderByFechaIngresoAscIdAsc(TALLER_ID);
        verify(cobros).findAllByTallerIdOrderByIdAsc(TALLER_ID);
        verify(presupuestos).findAllByTallerIdOrderByIdAsc(TALLER_ID);
    }
}
