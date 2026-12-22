package com.leonardorozza.mvgrreparacionesbackend.cuenta.export;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.export.ExportWorkbookLayout.Column;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.export.ExportWorkbookLayout.Kind;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.export.ExportWorkbookLayout.Reference;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.streaming.DeferredSXSSFSheet;
import org.apache.poi.xssf.streaming.DeferredSXSSFWorkbook;
import org.apache.poi.xssf.usermodel.*;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The workshop's data as one workbook a person can read, built from the exact JSON of the snapshot.
 * Rows go straight from the snapshot to the output: no temporary files, which would leave customer data on disk.
 */
final class ExportWorkbook {
    static final String PATH = "datos-del-taller.xlsx";
    static final String MEDIA_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final ObjectMapper MAPPER = new ObjectMapper(new JsonFactory());
    private static final ZoneId ZONE = ZoneId.of("America/Argentina/Buenos_Aires");
    private static final DateTimeFormatter MOMENT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final int ROWS_IN_MEMORY = 100;
    private static final int CONTENTS_HEADING_ROW = 3;
    /** Excel keeps 15 significant digits; a longer number would come out changed. */
    private static final int EXACT_DIGITS = 15;
    private static final String GREEN = "0B6F66";

    private final ExportSnapshot snapshot;
    private final Map<String, ExportFile> data = new HashMap<>();
    private final Map<Reference, Map<String, String>> names = new EnumMap<>(Reference.class);

    private ExportWorkbook(ExportSnapshot snapshot) {
        this.snapshot = snapshot;
        for (var file : snapshot.files()) data.put(file.path(), file);
        for (var reference : Reference.values()) names.put(reference, new HashMap<>());
    }

    static byte[] write(ExportSnapshot snapshot, int maximumBytes) {
        var output = new ExportBuffer(maximumBytes);
        try {
            new ExportWorkbook(snapshot).write(output);
            return output.toByteArray();
        } catch (IOException | RuntimeException failure) {
            throw output.exceeded() ? ExportArtifactCodec.capacity() : ExportArtifactCodec.invalid();
        }
    }

    private void write(OutputStream output) throws IOException {
        readNames();
        try (var book = new XSSFWorkbook(); var streaming = new StableWorkbook(book)) {
            var styles = new Styles(book);
            var properties = book.getProperties().getCoreProperties();
            properties.setTitle("OrdenFix — datos del taller");
            properties.setCreated(Optional.of(Date.from(snapshot.observedAt())));
            contents(streaming, styles);
            for (var layout : ExportWorkbookLayout.SHEETS) {
                if (file(layout.category()).records() > 0) sheet(streaming, styles, layout);
            }
            streaming.writeAvoidingTempFiles(output);
        }
    }

    private void contents(DeferredSXSSFWorkbook book, Styles styles) throws IOException {
        var workshop = new String[]{""};
        each("talleres", row -> workshop[0] = text(row, "nombre"));
        var sheet = book.createSheet("Contenido");
        int[] widths = {28, 13, 60};
        for (int column = 0; column < widths.length; column++) sheet.setColumnWidth(column, widths[column] * 256);
        sheet.createFreezePane(0, CONTENTS_HEADING_ROW + 1);
        sheet.setRowGenerator(target -> {
            put(target.createRow(0), 0, workshop[0], styles.title);
            put(target.createRow(1), 0, "Datos al " + MOMENT.format(snapshot.observedAt().atZone(ZONE)) + ", hora de Argentina", styles.detail);
            put(target.createRow(2), 0, "Los cobros son registros del taller. Este archivo no es un comprobante fiscal.", styles.detail);
            headings(target.createRow(CONTENTS_HEADING_ROW), styles, List.of("Hoja", "Registros", "Qué tiene"));
            int index = CONTENTS_HEADING_ROW + 1;
            for (var layout : ExportWorkbookLayout.SHEETS) {
                var row = target.createRow(index++);
                put(row, 0, layout.title(), styles.text);
                var count = row.createCell(1);
                count.setCellValue(file(layout.category()).records());
                count.setCellStyle(styles.integer);
                put(row, 2, layout.contents(), styles.text);
            }
        });
    }

    private void sheet(DeferredSXSSFWorkbook book, Styles styles, ExportWorkbookLayout.Sheet layout) {
        DeferredSXSSFSheet sheet = book.createSheet(layout.title());
        var columns = layout.columns();
        for (int index = 0; index < columns.size(); index++) sheet.setColumnWidth(index, columns.get(index).kind().width * 256);
        sheet.createFreezePane(1, 1);
        sheet.setAutoFilter(new CellRangeAddress(0, Math.toIntExact(file(layout.category()).records()), 0, columns.size() - 1));
        sheet.setRowGenerator(target -> {
            headings(target.createRow(0), styles, columns.stream().map(Column::heading).toList());
            var next = new int[]{1};
            each(layout.category(), data -> {
                var row = target.createRow(next[0]++);
                for (int index = 0; index < columns.size(); index++) value(row, index, columns.get(index), data, styles);
            });
        });
    }

    private void value(Row row, int index, Column column, JsonNode data, Styles styles) {
        String value = text(data, column.field());
        if (column.reference() == Reference.PHOTO_FILE) {
            put(row, index, names.get(Reference.PHOTO_FILE).getOrDefault(value, "No está en el ZIP"), styles.text);
            return;
        }
        if (value.isEmpty()) return;
        if (column.reference() != null) {
            put(row, index, named(column.reference(), value), styles.text);
            return;
        }
        switch (column.kind()) {
            case TEXT, LONG_TEXT -> put(row, index, column.labels().getOrDefault(value, value), column.kind() == Kind.LONG_TEXT ? styles.wrapped : styles.text);
            case YES_NO -> put(row, index, value.equals("true") ? "Sí" : "No", styles.text);
            case INTEGER, AMOUNT -> number(row, index, value, column.kind() == Kind.AMOUNT ? styles.amount : styles.integer, styles);
            case DATE -> date(row, index, value, styles);
        }
    }

    private static void number(Row row, int index, String value, CellStyle style, Styles styles) {
        var number = new BigDecimal(value);
        if (number.precision() > EXACT_DIGITS) { put(row, index, value, styles.text); return; }
        var cell = row.createCell(index);
        cell.setCellValue(number.doubleValue());
        cell.setCellStyle(style);
    }

    private static void date(Row row, int index, String value, Styles styles) {
        boolean day = value.length() == "2026-09-10".length();
        LocalDateTime moment = day ? LocalDate.parse(value).atStartOfDay()
                : value.endsWith("Z") ? LocalDateTime.ofInstant(Instant.parse(value), ZONE) : LocalDateTime.parse(value);
        // Excel has no dates before 1900.
        if (moment.getYear() < 1900) { put(row, index, value, styles.text); return; }
        var cell = row.createCell(index);
        cell.setCellValue(moment.withNano(0));
        cell.setCellStyle(day ? styles.day : styles.moment);
    }

    private static void headings(Row row, Styles styles, List<String> headings) {
        row.setHeightInPoints(32);
        for (int index = 0; index < headings.size(); index++) put(row, index, headings.get(index), styles.heading);
    }

    private static void put(Row row, int index, String value, TextStyle style) {
        if (value.isBlank()) return;
        var cell = row.createCell(index);
        cell.setCellValue(value);
        cell.setCellStyle(looksLikeFormula(value) ? style.quoted() : style.plain());
    }

    /** Text a spreadsheet would run as a formula once someone edits the cell. */
    private static boolean looksLikeFormula(String value) {
        return value.charAt(0) == '\t' || value.charAt(0) == '\r' || "=+-@".indexOf(value.stripLeading().charAt(0)) >= 0;
    }

    private void readNames() throws IOException {
        for (var photo : snapshot.pendingPhotos()) names.get(Reference.PHOTO_FILE).put(photo.id().toString(), photo.path());
        name("users", Reference.USER, row -> text(row, "username"));
        name("articulos", Reference.ITEM, row -> text(row, "nombre"));
        name("clientes", Reference.CUSTOMER, row -> (text(row, "nombre") + " " + text(row, "apellido")).strip());
        name("equipos", Reference.DEVICE, row -> (text(row, "marca") + " " + text(row, "modelo")).strip());
        name("equipos", Reference.DEVICE_CUSTOMER, row -> named(Reference.CUSTOMER, text(row, "cliente_id")));
        name("reparaciones", Reference.ORDER, row -> text(row, "numero_orden").isEmpty() ? "#" + text(row, "id") : text(row, "numero_orden"));
        name("reparaciones", Reference.ORDER_CUSTOMER, row -> named(Reference.DEVICE_CUSTOMER, text(row, "equipo_id")));
        name("presupuestos", Reference.QUOTE_ORDER, row -> named(Reference.ORDER, text(row, "reparacion_id")));
    }

    private void name(String category, Reference reference, Function<JsonNode, String> label) throws IOException {
        each(category, row -> names.get(reference).put(text(row, "id"), label.apply(row)));
    }

    private String named(Reference reference, String id) { return names.get(reference).getOrDefault(id, ""); }

    private ExportFile file(String category) {
        var file = data.get("datos/" + category + ".json");
        if (file == null) throw ExportArtifactCodec.invalid();
        return file;
    }

    /** One row at a time: a category can hold tens of thousands. */
    private void each(String category, Consumer<JsonNode> action) throws IOException {
        var source = new ExportBuffer(WorkshopExportSnapshotService.MAX_BYTES);
        file(category).writeTo(source);
        byte[] bytes = source.toByteArray();
        try (var parser = MAPPER.createParser(bytes)) {
            if (parser.nextToken() != JsonToken.START_ARRAY) throw ExportArtifactCodec.invalid();
            while (parser.nextToken() == JsonToken.START_OBJECT) action.accept(MAPPER.readTree(parser));
            if (parser.currentToken() != JsonToken.END_ARRAY) throw ExportArtifactCodec.invalid();
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    private static String text(JsonNode row, String field) {
        var value = row.path(field);
        return value.isNull() || value.isMissingNode() ? "" : value.asText();
    }

    /** Same data, same bytes: the library stamps each entry with the current time. */
    private static final class StableWorkbook extends DeferredSXSSFWorkbook {
        private StableWorkbook(XSSFWorkbook book) { super(book, ROWS_IN_MEMORY); }

        @Override
        protected ZipArchiveOutputStream createArchiveOutputStream(OutputStream output) {
            return new ZipArchiveOutputStream(output) {
                @Override
                public void putArchiveEntry(ZipArchiveEntry entry) throws IOException {
                    entry.setTimeLocal(LocalDateTime.of(1980, 1, 1, 0, 0));
                    super.putArchiveEntry(entry);
                }
            };
        }
    }

    /** {@code quoted} tells Excel to keep the value as text. */
    private record TextStyle(CellStyle plain, CellStyle quoted) { }

    /** Created before any row: the style table is written first. */
    private static final class Styles {
        private final XSSFWorkbook book;
        private final TextStyle title;
        private final TextStyle detail;
        private final TextStyle heading;
        private final TextStyle text;
        private final TextStyle wrapped;
        private final CellStyle integer;
        private final CellStyle amount;
        private final CellStyle day;
        private final CellStyle moment;

        private Styles(XSSFWorkbook book) {
            this.book = book;
            var body = font(11, false, "0E1726");
            title = text(style(font(16, true, GREEN)));
            detail = text(style(font(11, false, "475569")));
            var header = style(font(11, true, "FFFFFF"));
            header.setFillForegroundColor(color(GREEN));
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            header.setVerticalAlignment(VerticalAlignment.CENTER);
            header.setWrapText(true);
            heading = text(header);
            text = text(style(body));
            var multiline = style(body);
            multiline.setWrapText(true);
            wrapped = text(multiline);
            integer = formatted(body, "0");
            amount = formatted(body, "#,##0.00");
            day = formatted(body, "dd/mm/yyyy");
            moment = formatted(body, "dd/mm/yyyy hh:mm");
        }

        private XSSFFont font(int size, boolean bold, String color) {
            var font = book.createFont();
            font.setFontName("Arial");
            font.setFontHeightInPoints((short) size);
            font.setBold(bold);
            font.setColor(color(color));
            return font;
        }

        private XSSFCellStyle style(XSSFFont font) {
            var style = book.createCellStyle();
            style.setFont(font);
            style.setVerticalAlignment(VerticalAlignment.TOP);
            return style;
        }

        private TextStyle text(XSSFCellStyle plain) {
            var quoted = book.createCellStyle();
            quoted.cloneStyleFrom(plain);
            quoted.setQuotePrefixed(true);
            return new TextStyle(plain, quoted);
        }

        private CellStyle formatted(XSSFFont font, String format) {
            var style = style(font);
            style.setDataFormat(book.createDataFormat().getFormat(format));
            return style;
        }

        private static XSSFColor color(String hex) { return new XSSFColor(HexFormat.of().parseHex(hex), null); }
    }
}
