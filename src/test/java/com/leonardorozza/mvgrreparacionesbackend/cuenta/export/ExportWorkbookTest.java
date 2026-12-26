package com.leonardorozza.mvgrreparacionesbackend.cuenta.export;

import org.apache.poi.ss.usermodel.CellType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExportWorkbookTest {
    private static final UUID PHOTO = UUID.fromString("94b802ed-6e74-4eac-ad14-e9d8cdd513df");
    private static final UUID GONE = UUID.fromString("3bb3e6df-9946-4e15-a450-fb6d0311634e");

    @Test
    void theFirstSheetNamesTheWorkshopAndListsWhatTheFileHas() throws Exception {
        byte[] workbook = workbook(workshopData());

        assertThat(ExportWorkbookReader.sheets(workbook)).containsExactly("Contenido", "Reparaciones", "Clientes", "Equipos",
                "Presupuestos", "Ítems de presupuestos", "Fotos", "Cobros", "Taller", "Usuarios");
        assertThat(ExportWorkbookReader.text(workbook)).contains("Taller Sur", "Datos al 12/09/2026 12:00");
        var contents = ExportWorkbookReader.rows(workbook, "Contenido", 4);
        assertThat(contents).contains(
                Map.of("Hoja", "Clientes", "Registros", "2", "Qué tiene", "Nombre y datos de contacto de cada cliente"),
                Map.of("Hoja", "Inventario", "Registros", "0", "Qué tiene", "Artículos, stock, precios y costos"));
    }

    @Test
    void relationsReadAsNamesAndKeepTheirIds() throws Exception {
        byte[] workbook = workbook(workshopData());

        assertThat(ExportWorkbookReader.rows(workbook, "Equipos").getFirst())
                .containsEntry("Tipo", "PC de escritorio").containsEntry("Cliente", "Ana Pérez").containsEntry("ID cliente", "5");
        assertThat(ExportWorkbookReader.rows(workbook, "Reparaciones").getFirst())
                .containsEntry("N° de orden", "ORD-2026-0042").containsEntry("Cliente", "Ana Pérez").containsEntry("Equipo", "Lenovo M70")
                .containsEntry("Técnico", "lucia").containsEntry("Estado", "Esperando repuesto").containsEntry("Mojado", "Sí")
                .containsEntry("Trabajo en placa", "No").containsEntry("Precio final", "").containsEntry("ID equipo", "7");
        // An order without a number still gets a reference.
        assertThat(ExportWorkbookReader.rows(workbook, "Reparaciones").get(1)).containsEntry("N° de orden", "#12");
        assertThat(ExportWorkbookReader.rows(workbook, "Cobros").getFirst())
                .containsEntry("Orden", "ORD-2026-0042").containsEntry("Cliente", "Ana Pérez").containsEntry("Método", "Transferencia")
                .containsEntry("Anulado por", "lucia");
        assertThat(ExportWorkbookReader.rows(workbook, "Ítems de presupuestos").getFirst())
                .containsEntry("Orden", "ORD-2026-0042").containsEntry("Tipo", "Mano de obra");
        assertThat(ExportWorkbookReader.rows(workbook, "Ítems de presupuestos").get(1)).containsEntry("Tipo", "Sin desglose");
    }

    @Test
    void amountsAndDatesAreRealNumbersAndDatesInArgentineTime() throws Exception {
        try (var book = ExportWorkbookReader.open(workbook(workshopData()))) {
            var payments = book.getSheet("Cobros");
            assertThat(cell(payments, "Monto").getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(cell(payments, "Monto").getNumericCellValue()).isEqualTo(48000.5);
            // Stored without a zone: kept as is.
            assertThat(cell(payments, "Fecha").getLocalDateTimeCellValue()).isEqualTo(LocalDateTime.of(2026, 9, 10, 10, 11, 12));
            // Stored as an instant: 15:30 UTC is 12:30 at the workshop.
            assertThat(cell(book.getSheet("Fotos"), "Asociada el").getLocalDateTimeCellValue()).isEqualTo(LocalDateTime.of(2026, 9, 11, 12, 30));
            assertThat(cell(book.getSheet("Reparaciones"), "Ingreso").getLocalDateTimeCellValue()).isEqualTo(LocalDateTime.of(2026, 9, 10, 0, 0));
        }
    }

    @Test
    void theContentsLinkToEverySheetAndBack() throws Exception {
        try (var book = ExportWorkbookReader.open(workbook(workshopData()))) {
            var targets = book.getSheet("Contenido").getHyperlinkList().stream().map(link -> link.getAddress()).toList();
            for (int index = 1; index < book.getNumberOfSheets(); index++) {
                var sheet = book.getSheetAt(index);
                assertThat(targets).contains("'" + sheet.getSheetName() + "'!A1");
                assertThat(sheet.getHyperlinkList()).singleElement()
                        .satisfies(link -> assertThat(link.getAddress()).isEqualTo("'Contenido'!A1"));
            }
            assertThat(targets).hasSize(book.getNumberOfSheets() - 1);
        }
    }

    @Test
    void looksLikeTheApplication() throws Exception {
        try (var book = ExportWorkbookReader.open(workbook(workshopData()))) {
            assertThat(book.getAllPictures()).hasSize(1);
            var orders = book.getSheet("Reparaciones");
            assertThat(orders.isDisplayGridlines()).isFalse();
            assertThat(fill(orders.getRow(0).getCell(0))).isEqualTo("FF16171A");
            assertThat(fill(cellAt(orders, "Estado", 0))).isEqualTo("FFFF6A1A");
            // Internal numbers stay in the file without competing with the data.
            assertThat(fill(cellAt(orders, "ID", 0))).isEqualTo("FFEFEEEA");
            assertThat(fill(cellAt(orders, "Estado", 1))).isEqualTo("FF" + ExcelBrand.Tone.VIOLET.fill);
            assertThat(fill(cellAt(orders, "Estado", 2))).isEqualTo("FF" + ExcelBrand.Tone.BLUE.fill);
            assertThat(cellAt(book.getSheet("Cobros"), "Monto", 1).getCellStyle().getDataFormatString()).startsWith("\"$\"");
        }
    }

    @Test
    void aVoidedPaymentCannotBeTakenForAValidOne() throws Exception {
        var data = new HashMap<>(workshopData());
        data.put("cobros", "[{\"id\":\"31\",\"monto\":\"100.00\",\"anulado_at\":null},{\"id\":\"32\",\"monto\":\"200.00\",\"anulado_at\":\"2026-09-11T10:00:00\"}]");
        byte[] workbook = workbook(data);

        assertThat(ExportWorkbookReader.rows(workbook, "Cobros")).extracting(row -> row.get("Estado")).containsExactly("Activo", "Anulado");
        try (var book = ExportWorkbookReader.open(workbook)) {
            var payments = book.getSheet("Cobros");
            assertThat(font(book, cellAt(payments, "Monto", 1)).getStrikeout()).isFalse();
            assertThat(font(book, cellAt(payments, "Monto", 2)).getStrikeout()).isTrue();
            assertThat(cellAt(payments, "Monto", 2).getNumericCellValue()).isEqualTo(200);
        }
    }

    @Test
    void salesHaveTheirOwnSheetsAndTheirPaymentSaysWhichOne() throws Exception {
        var data = new HashMap<>(workshopData());
        data.put("articulos", "[{\"id\":\"9\",\"nombre\":\"Funda\"}]");
        data.put("ventas", "[{\"id\":\"41\",\"numero\":17,\"total\":\"8000.00\",\"vendedor_nombre\":\"Ana\",\"anulada_at\":\"2026-09-11T10:00:00\",\"stock_devuelto\":true}]");
        data.put("venta_items", "[{\"venta_id\":\"41\",\"nombre\":\"Funda iPhone\",\"cantidad\":2,\"precio\":\"4000.00\",\"costo\":null,\"articulo_id\":\"9\"}]");
        data.put("cobros", "[{\"id\":\"33\",\"venta_id\":\"41\",\"monto\":\"8000.00\",\"registrado_por_nombre\":\"Ana\"}]");
        byte[] workbook = workbook(data);

        assertThat(ExportWorkbookReader.rows(workbook, "Ventas").getFirst())
                .containsEntry("N° de venta", "17").containsEntry("Vendió", "Ana").containsEntry("Estado", "Anulada")
                .containsEntry("Volvió al stock", "Sí");
        assertThat(ExportWorkbookReader.rows(workbook, "Productos vendidos").getFirst())
                .containsEntry("Venta", "N.º 17").containsEntry("Producto", "Funda iPhone").containsEntry("Cantidad", "2")
                .containsEntry("Artículo de inventario", "Funda");
        assertThat(ExportWorkbookReader.rows(workbook, "Cobros").getFirst())
                .containsEntry("Venta", "N.º 17").containsEntry("Registrado por", "Ana");
    }

    @Test
    void whatWentOutHasItsOwnSheet() throws Exception {
        var data = new HashMap<>(workshopData());
        data.put("salidas", "[{\"id\":\"51\",\"fecha\":\"2026-09-10\",\"monto\":\"8000.00\",\"metodo\":\"MERCADOPAGO\",\"categoria\":\"SERVICIOS\",\"detalle\":\"Luz\",\"registrada_por_nombre\":\"Ana\",\"anulada_at\":\"2026-09-11T10:00:00\",\"motivo_anulacion\":\"Repetida\"}]");

        assertThat(ExportWorkbookReader.rows(workbook(data), "Salidas").getFirst())
                .containsEntry("Categoría", "Alquiler, servicios e impuestos").containsEntry("Método", "Mercado Pago")
                .containsEntry("Detalle", "Luz").containsEntry("Registrada por", "Ana").containsEntry("Estado", "Anulada")
                .containsEntry("Motivo de anulación", "Repetida");
    }

    @Test
    void theCashClosingsHaveTheirOwnSheet() throws Exception {
        var data = new HashMap<>(workshopData());
        data.put("arqueos", "[{\"id\":\"61\",\"tipo\":\"CIERRE\",\"hasta\":\"2026-09-10T20:00:00\",\"esperado\":\"1000.00\",\"contado\":\"900.00\",\"diferencia\":\"-100.00\",\"nota\":\"Un vuelto\",\"registrado_por_nombre\":\"Ana\"}]");

        assertThat(ExportWorkbookReader.rows(workbook(data), "Cierres de caja").getFirst())
                .containsEntry("Tipo", "Cierre").containsEntry("Cerrada por", "Ana").containsEntry("Nota", "Un vuelto")
                .containsKeys("Tendría que haber", "Contado", "Diferencia");
    }

    @Test
    void numbersExcelCannotHoldExactlyStayAsText() throws Exception {
        var data = new HashMap<>(workshopData());
        data.put("clientes", "[{\"id\":\"9007199254740993\",\"nombre\":\"Ana\"}]");
        data.put("subscription_payments", "[{\"id\":\"1\",\"amount\":\"12345678901234567.89\"}]");

        byte[] workbook = workbook(data);

        assertThat(ExportWorkbookReader.rows(workbook, "Clientes").getFirst()).containsEntry("ID", "9007199254740993");
        assertThat(ExportWorkbookReader.rows(workbook, "Pagos de suscripción").getFirst()).containsEntry("Importe", "12345678901234567.89");
    }

    @Test
    void customerTextNeverBecomesAFormula() throws Exception {
        try (var book = ExportWorkbookReader.open(workbook(workshopData()))) {
            var name = book.getSheet("Clientes").getRow(ExportWorkbookReader.HEADING_ROW + 2).getCell(0);
            assertThat(name.getCellType()).isEqualTo(CellType.STRING);
            assertThat(name.getStringCellValue()).isEqualTo("=HYPERLINK(\"http://x\")");
            assertThat(name.getCellStyle().getQuotePrefixed()).isTrue();
        }
    }

    @Test
    void photosPointToTheirFileOrSayWhyItIsMissing() throws Exception {
        var photos = ExportWorkbookReader.rows(workbook(workshopData()), "Fotos");

        assertThat(photos.getFirst()).containsEntry("Orden", "ORD-2026-0042").containsEntry("Momento", "Ingreso")
                .containsEntry("Archivo en el ZIP", "archivos/fotos/" + PHOTO + ".png");
        assertThat(photos.get(1)).containsEntry("Orden", "ORD-2026-0042").containsEntry("Archivo en el ZIP", "No está en el ZIP");
    }

    @Test
    void noFieldOfTheExportIsLeftOutWithoutADecision() {
        var column = Pattern.compile("\\b[a-z]\\.([a-z_]+)");
        for (var query : ExportBusinessCatalog.queries()) {
            var fields = new TreeSet<String>();
            String select = query.sql().substring(0, query.sql().indexOf("_relaciones_validas"));
            // The relation check starts at the first EXISTS or literal; what comes before is the exported projection.
            var matcher = column.matcher(select.split("\\(|EXISTS|TRUE", 2)[0]);
            while (matcher.find()) fields.add(matcher.group(1));
            assertThat(fields).as(query.category()).isNotEmpty();
            assertThat(new TreeSet<>(ExportWorkbookLayout.coveredFields(query.category()))).as(query.category()).isEqualTo(fields);
        }
    }

    @Test
    void customerDataNeverTouchesTheDisk(@TempDir Path temporary) throws Exception {
        String previous = System.getProperty("java.io.tmpdir");
        System.setProperty("java.io.tmpdir", temporary.toString());
        try {
            var rows = new ArrayList<String>();
            for (int id = 1; id <= 5_000; id++) rows.add("{\"id\":\"" + id + "\",\"nombre\":\"Cliente " + id + "\"}");
            var data = new HashMap<>(workshopData());
            data.put("clientes", "[" + String.join(",", rows) + "]");
            var before = modified(temporary);
            assertThat(ExportWorkbookReader.rows(workbook(data), "Clientes")).hasSize(5_000);
            assertThat(modified(temporary)).isEqualTo(before);
        } finally {
            System.setProperty("java.io.tmpdir", previous);
        }
    }

    @Test
    void theSameDataGivesTheSameBytes() throws Exception {
        byte[] first = workbook(workshopData());
        // Entry times have a precision of two seconds.
        Thread.sleep(2_100);
        assertThat(workbook(workshopData())).isEqualTo(first);
    }

    @Test
    void aWorkbookOverTheLimitReportsCapacityInsteadOfAnUnreadableFile() {
        assertThatThrownBy(() -> ExportWorkbook.write(snapshot(workshopData()), java.util.Set.of(), 4_096))
                .isInstanceOfSatisfying(ExportPackageException.class,
                        failure -> assertThat(failure.code()).isEqualTo(ExportPackageException.Code.CAPACITY_EXCEEDED));
    }

    private static List<Object> modified(Path directory) throws Exception {
        return List.of(Files.getLastModifiedTime(directory), Files.list(directory).toList());
    }

    private static org.apache.poi.ss.usermodel.Cell cell(org.apache.poi.ss.usermodel.Sheet sheet, String heading) {
        for (var candidate : sheet.getRow(ExportWorkbookReader.HEADING_ROW)) {
            if (candidate.getStringCellValue().equals(heading)) return sheet.getRow(ExportWorkbookReader.HEADING_ROW + 1).getCell(candidate.getColumnIndex());
        }
        throw new AssertionError("No column " + heading);
    }

    private static org.apache.poi.xssf.usermodel.XSSFCell cellAt(org.apache.poi.xssf.usermodel.XSSFSheet sheet, String heading, int row) {
        return sheet.getRow(ExportWorkbookReader.HEADING_ROW + row).getCell(cell(sheet, heading).getColumnIndex());
    }

    private static String fill(org.apache.poi.xssf.usermodel.XSSFCell cell) {
        return cell.getCellStyle().getFillForegroundXSSFColor().getARGBHex();
    }

    private static org.apache.poi.xssf.usermodel.XSSFFont font(org.apache.poi.xssf.usermodel.XSSFWorkbook book, org.apache.poi.xssf.usermodel.XSSFCell cell) {
        return book.getFontAt(cell.getCellStyle().getFontIndex());
    }

    private static byte[] workbook(Map<String, String> data) {
        return ExportWorkbook.write(snapshot(data), java.util.Set.of(), WorkshopExportSnapshotService.MAX_BYTES);
    }

    private static ExportSnapshot snapshot(Map<String, String> data) {
        var files = new ArrayList<ExportFile>();
        for (String path : ExportArtifactSnapshotCodec.requiredPaths()) {
            if (path.equals("LEEME.txt")) continue;
            String json = data.getOrDefault(path.substring("datos/".length(), path.length() - ".json".length()), "[]");
            int records = json.equals("[]") ? 0 : json.split("\\},\\{").length;
            files.add(new ExportFile(path, "application/json", records, json.getBytes(StandardCharsets.UTF_8)));
        }
        files.add(new ExportFile("LEEME.txt", "text/plain", -1, new byte[0]));
        return new ExportSnapshot(3, 1, Instant.parse("2026-09-12T15:00:00Z"), files,
                List.of(new ExportSnapshot.PendingPhoto(PHOTO, "archivos/fotos/" + PHOTO + ".png", "a".repeat(64), 16)));
    }

    private static Map<String, String> workshopData() {
        return Map.of(
                "talleres", "[{\"id\":\"1\",\"nombre\":\"Taller Sur\",\"activo\":true,\"recargo\":\"40.00\"}]",
                "users", "[{\"id\":\"3\",\"username\":\"lucia\",\"role\":\"ADMIN\",\"active\":true}]",
                "clientes", "[{\"id\":\"5\",\"nombre\":\"Ana\",\"apellido\":\"Pérez\"},{\"id\":\"6\",\"nombre\":\"=HYPERLINK(\\\"http://x\\\")\",\"apellido\":null}]",
                "equipos", "[{\"id\":\"7\",\"marca\":\"Lenovo\",\"modelo\":\"M70\",\"tipo\":\"PC_ESCRITORIO\",\"cliente_id\":\"5\"}]",
                "reparaciones", "[{\"id\":\"11\",\"numero_orden\":\"ORD-2026-0042\",\"estado\":\"ESPERANDO_REPUESTO\",\"equipo_id\":\"7\",\"tecnico_id\":\"3\","
                        + "\"mojado\":true,\"trabajo_en_placa\":false,\"precio_final\":null,\"fecha_ingreso\":\"2026-09-10\"},"
                        + "{\"id\":\"12\",\"numero_orden\":null,\"estado\":\"INGRESADO\",\"equipo_id\":\"7\"}]",
                "presupuestos", "[{\"id\":\"21\",\"reparacion_id\":\"11\",\"tipo\":\"ORIGINAL\",\"estado\":\"PENDIENTE\",\"total\":\"100.00\"}]",
                "presupuesto_items", "[{\"presupuesto_id\":\"21\",\"descripcion\":\"Cambio de fuente\",\"cantidad\":1,\"tipo_item\":\"MANO_DE_OBRA\"},{\"presupuesto_id\":\"21\",\"descripcion\":\"Precio total\",\"cantidad\":1,\"tipo_item\":\"SIN_DESGLOSE\"}]",
                "cobros", "[{\"id\":\"31\",\"reparacion_id\":\"11\",\"monto\":\"48000.50\",\"metodo\":\"TRANSFERENCIA\",\"created_at\":\"2026-09-10T10:11:12\",\"anulado_por_id\":\"3\"}]",
                "fotos_privadas", "[{\"id\":\"" + PHOTO + "\",\"reparacion_original_id\":\"11\",\"momento\":\"INGRESO\",\"asociada_en\":\"2026-09-11T15:30:00Z\",\"archivo_estado\":\"INCLUIDA\"},"
                        + "{\"id\":\"" + GONE + "\",\"reparacion_original_id\":\"11\",\"momento\":\"INGRESO\",\"archivo_estado\":\"NO_DISPONIBLE_EN_SNAPSHOT\"}]");
    }
}
