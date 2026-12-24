package com.leonardorozza.mvgrreparacionesbackend.cuenta.export;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.export.ExportWorkbookLayout.Column;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.export.ExcelBrand.Tone;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.export.ExportWorkbookLayout.Group;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.export.ExportWorkbookLayout.Kind;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.export.ExportWorkbookLayout.Reference;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.common.usermodel.HyperlinkType;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.util.Units;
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
    private static final String CONTENTS = "Contenido";
    private static final int CONTENTS_HEADING_ROW = 4;
    /** Under the name of the sheet and the link back to the contents. */
    private static final int HEADING_ROW = 2;
    private static final int SINGLE_LINE = 23;
    /** Excel keeps 15 significant digits; a longer number would come out changed. */
    private static final int EXACT_DIGITS = 15;

    private final ExportSnapshot snapshot;
    private final Set<UUID> missingPhotos;
    private final Map<String, ExportFile> data = new HashMap<>();
    private final Map<Reference, Map<String, String>> names = new EnumMap<>(Reference.class);

    private ExportWorkbook(ExportSnapshot snapshot, Set<UUID> missingPhotos) {
        this.snapshot = snapshot;
        this.missingPhotos = missingPhotos;
        for (var file : snapshot.files()) data.put(file.path(), file);
        for (var reference : Reference.values()) names.put(reference, new HashMap<>());
    }

    /** {@code missingPhotos}: photos of the snapshot whose stored file no longer exists. */
    static byte[] write(ExportSnapshot snapshot, Set<UUID> missingPhotos, int maximumBytes) {
        var output = new ExportBuffer(maximumBytes);
        try {
            new ExportWorkbook(snapshot, missingPhotos).write(output);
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
                if (records(layout) > 0) sheet(streaming, styles, layout);
            }
            streaming.writeAvoidingTempFiles(output);
        }
    }

    private void contents(DeferredSXSSFWorkbook book, Styles styles) throws IOException {
        var workshop = new String[]{""};
        each("talleres", row -> workshop[0] = text(row, "nombre"));
        var sheet = newSheet(book, CONTENTS, ExcelBrand.ORANGE);
        int[] widths = {11, 30, 14, 64};
        for (int column = 0; column < widths.length; column++) sheet.setColumnWidth(column, widths[column] * 256);
        sheet.createFreezePane(0, CONTENTS_HEADING_ROW + 1);
        logo(book);
        int index = CONTENTS_HEADING_ROW + 1;
        for (var group : Group.values()) {
            index++;
            for (var layout : group(group)) {
                if (records(layout) > 0) link(book, CONTENTS, "B" + (index + 1), layout.title());
                index++;
            }
        }
        sheet.setRowGenerator(target -> {
            band(target, 0, widths.length, 48, styles.title);
            put(target.getRow(0), 1, workshop[0], styles.title);
            band(target, 1, widths.length, 26, styles.detail);
            put(target.getRow(1), 1, "Datos al " + MOMENT.format(snapshot.observedAt().atZone(ZONE)) + ", hora de Argentina", styles.detail);
            var note = target.createRow(2);
            note.setHeightInPoints(28);
            put(note, 1, "Los cobros son registros del taller. Este archivo no es un comprobante fiscal.", styles.note);
            target.createRow(3).setHeightInPoints(4);
            var headings = target.createRow(CONTENTS_HEADING_ROW);
            headings.setHeightInPoints(28);
            put(headings, 1, "Hoja", styles.heading);
            put(headings, 2, "Registros", styles.numberHeading);
            put(headings, 3, "Qué tiene", styles.heading);
            int next = CONTENTS_HEADING_ROW + 1;
            for (var group : Group.values()) {
                var section = target.createRow(next++);
                section.setHeightInPoints(30);
                for (int column = 1; column < widths.length; column++) section.createCell(column).setCellStyle(styles.section.plain());
                put(section, 1, group.title, styles.section);
                for (var layout : group(group)) {
                    long records = records(layout);
                    var row = target.createRow(next++);
                    row.setHeightInPoints(SINGLE_LINE);
                    put(row, 1, layout.title(), records > 0 ? styles.link : styles.look(Look.TECHNICAL, 0));
                    var count = row.createCell(2);
                    count.setCellValue(records);
                    count.setCellStyle(styles.look(records > 0 ? Look.INTEGER : Look.TECHNICAL_NUMBER, 0).plain());
                    put(row, 3, layout.contents(), styles.look(records > 0 ? Look.TEXT : Look.TECHNICAL, 0));
                }
            }
        });
    }

    private void sheet(DeferredSXSSFWorkbook book, Styles styles, ExportWorkbookLayout.Sheet layout) {
        var sheet = newSheet(book, layout.title(), layout.group().colour);
        var columns = layout.columns();
        long records = records(layout);
        for (int index = 0; index < columns.size(); index++) sheet.setColumnWidth(index, columns.get(index).kind().width * 256);
        sheet.createFreezePane(1, HEADING_ROW + 1);
        sheet.setAutoFilter(new CellRangeAddress(HEADING_ROW, Math.toIntExact(HEADING_ROW + records), 0, columns.size() - 1));
        sheet.setRepeatingRows(new CellRangeAddress(HEADING_ROW, HEADING_ROW, -1, -1));
        link(book, layout.title(), "A2", CONTENTS);
        sheet.setRowGenerator(target -> {
            band(target, 0, columns.size(), 34, styles.title);
            put(target.getRow(0), 0, layout.title(), styles.title);
            band(target, 1, columns.size(), 24, styles.detail);
            put(target.getRow(1), 0, "← Volver a " + CONTENTS, styles.back);
            put(target.getRow(1), 1, records == 1 ? "1 registro" : records + " registros", styles.detail);
            var headings = target.createRow(HEADING_ROW);
            headings.setHeightInPoints(36);
            for (int index = 0; index < columns.size(); index++) {
                var column = columns.get(index);
                put(headings, index, column.heading(), column.technical() ? styles.technicalHeading
                        : column.label() ? styles.labelHeading : column.kind().numeric ? styles.numberHeading : styles.heading);
            }
            var next = new int[]{HEADING_ROW + 1};
            each(layout.category(), data -> {
                int band = next[0] % 2;
                var row = target.createRow(next[0]++);
                int lines = 1;
                for (int index = 0; index < columns.size(); index++) {
                    var column = columns.get(index);
                    // Every cell is painted: phone previews show nothing where there is no cell.
                    var cell = row.createCell(index);
                    cell.setCellStyle(styles.look(Look.TEXT, band).plain());
                    value(cell, column, data, styles, band);
                    if (cell.getCellType() == CellType.STRING) lines = Math.max(lines, ExcelBrand.lines(cell.getStringCellValue(), column.kind().width));
                }
                row.setHeightInPoints(lines == 1 ? SINGLE_LINE : Math.min(409, lines * 15 + 8));
            });
        });
    }

    private static DeferredSXSSFSheet newSheet(DeferredSXSSFWorkbook book, String title, String colour) {
        var sheet = book.createSheet(title);
        sheet.setDisplayGridlines(false);
        sheet.setTabColor(ExcelBrand.color(colour));
        sheet.getPrintSetup().setLandscape(true);
        sheet.getPrintSetup().setPaperSize(PrintSetup.A4_PAPERSIZE);
        sheet.getFooter().setRight("&8&P / &N");
        return sheet;
    }

    private static void band(Sheet sheet, int index, int columns, int height, TextStyle style) {
        var row = sheet.createRow(index);
        row.setHeightInPoints(height);
        for (int column = 0; column < columns; column++) row.createCell(column).setCellStyle(style.plain());
    }

    /** Links and pictures belong to the sheet itself, which is written before its rows. */
    private static void link(DeferredSXSSFWorkbook book, String sheet, String cell, String target) {
        var link = (XSSFHyperlink) book.getCreationHelper().createHyperlink(HyperlinkType.DOCUMENT);
        link.setAddress("'" + target + "'!A1");
        link.setCellReference(cell);
        book.getXSSFSheet(sheet).addHyperlink(link);
    }

    private static void logo(DeferredSXSSFWorkbook book) throws IOException {
        try (var image = ExportWorkbook.class.getResourceAsStream("/export/logo.png")) {
            int picture = book.addPicture(image.readAllBytes(), Workbook.PICTURE_TYPE_PNG);
            // Inside one cell: phone previews distort a picture that spans several rows.
            int pixel = Units.EMU_PER_PIXEL;
            var anchor = new XSSFClientAnchor(16 * pixel, 8 * pixel, 64 * pixel, 56 * pixel, 0, 0, 0, 0);
            anchor.setAnchorType(ClientAnchor.AnchorType.DONT_MOVE_AND_RESIZE);
            book.getXSSFSheet(CONTENTS).createDrawingPatriarch().createPicture(anchor, picture);
        }
    }

    private static List<ExportWorkbookLayout.Sheet> group(Group group) {
        return ExportWorkbookLayout.SHEETS.stream().filter(layout -> layout.group() == group).toList();
    }

    private long records(ExportWorkbookLayout.Sheet layout) { return file(layout.category()).records(); }

    private void value(Cell cell, Column column, JsonNode data, Styles styles, int band) {
        String value = text(data, column.field());
        var plain = styles.look(column.technical() ? Look.TECHNICAL : Look.TEXT, band);
        if (column.kind() == Kind.VOIDED) {
            boolean sale = column.field().equals("anulada_at");
            put(cell, value.isEmpty() ? (sale ? "Activa" : "Activo") : (sale ? "Anulada" : "Anulado"), styles.tone(value.isEmpty() ? Tone.GREEN : Tone.RED));
            return;
        }
        if (column.reference() == Reference.PHOTO_FILE) {
            put(cell, names.get(Reference.PHOTO_FILE).getOrDefault(value, "No está en el ZIP"), plain);
            return;
        }
        if (value.isEmpty()) return;
        if (column.reference() != null) {
            put(cell, named(column.reference(), value), plain);
            return;
        }
        switch (column.kind()) {
            case TEXT, LONG_TEXT -> {
                var tone = column.tones().get(value);
                put(cell, column.labels().getOrDefault(value, value), tone == null ? plain : styles.tone(tone));
            }
            case YES_NO -> put(cell, value.equals("true") ? "Sí" : "No", plain);
            case INTEGER -> number(cell, value, styles.look(column.technical() ? Look.TECHNICAL_NUMBER : Look.INTEGER, band), plain);
            case AMOUNT -> number(cell, value, styles.look(text(data, "anulado_at").isEmpty() && text(data, "anulada_at").isEmpty() ? Look.AMOUNT : Look.VOIDED_AMOUNT, band), plain);
            case DOLLARS -> number(cell, value, styles.look(Look.DOLLARS, band), plain);
            case DECIMAL -> number(cell, value, styles.look(Look.DECIMAL, band), plain);
            case DATE -> date(cell, value, styles, band);
            case VOIDED -> throw new IllegalStateException("Handled above");
        }
    }

    private static void number(Cell cell, String value, TextStyle style, TextStyle plain) {
        var number = new BigDecimal(value);
        if (number.precision() > EXACT_DIGITS) { put(cell, value, plain); return; }
        cell.setCellValue(number.doubleValue());
        cell.setCellStyle(style.plain());
    }

    private static void date(Cell cell, String value, Styles styles, int band) {
        boolean day = value.length() == "2026-09-10".length();
        LocalDateTime moment = day ? LocalDate.parse(value).atStartOfDay()
                : value.endsWith("Z") ? LocalDateTime.ofInstant(Instant.parse(value), ZONE) : LocalDateTime.parse(value);
        // Excel has no dates before 1900.
        if (moment.getYear() < 1900) { put(cell, value, styles.look(Look.TEXT, band)); return; }
        cell.setCellValue(moment.withNano(0));
        cell.setCellStyle(styles.look(day ? Look.DAY : Look.MOMENT, band).plain());
    }

    private static void put(Row row, int index, String value, TextStyle style) {
        if (!value.isBlank()) put(row.createCell(index), value, style);
    }

    private static void put(Cell cell, String value, TextStyle style) {
        if (value.isBlank()) return;
        cell.setCellValue(value);
        cell.setCellStyle(looksLikeFormula(value) ? style.quoted() : style.plain());
    }

    /** Text a spreadsheet would run as a formula once someone edits the cell. */
    private static boolean looksLikeFormula(String value) {
        return value.charAt(0) == '\t' || value.charAt(0) == '\r' || "=+-@".indexOf(value.stripLeading().charAt(0)) >= 0;
    }

    private void readNames() throws IOException {
        for (var photo : snapshot.pendingPhotos()) if (!missingPhotos.contains(photo.id())) names.get(Reference.PHOTO_FILE).put(photo.id().toString(), photo.path());
        name("users", Reference.USER, row -> text(row, "username"));
        name("articulos", Reference.ITEM, row -> text(row, "nombre"));
        name("clientes", Reference.CUSTOMER, row -> (text(row, "nombre") + " " + text(row, "apellido")).strip());
        name("equipos", Reference.DEVICE, row -> (text(row, "marca") + " " + text(row, "modelo")).strip());
        name("equipos", Reference.DEVICE_CUSTOMER, row -> named(Reference.CUSTOMER, text(row, "cliente_id")));
        name("reparaciones", Reference.ORDER, row -> text(row, "numero_orden").isEmpty() ? "#" + text(row, "id") : text(row, "numero_orden"));
        name("reparaciones", Reference.ORDER_CUSTOMER, row -> named(Reference.DEVICE_CUSTOMER, text(row, "equipo_id")));
        name("ventas", Reference.SALE, row -> "N.º " + text(row, "numero"));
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

    private enum Look {
        TEXT("General"), TECHNICAL("General"), INTEGER("0"), TECHNICAL_NUMBER("0"),
        AMOUNT("\"$\" #,##0.00"), VOIDED_AMOUNT("\"$\" #,##0.00"), DOLLARS("\"US$\" #,##0.00"), DECIMAL("#,##0.00"),
        DAY("dd/mm/yyyy"), MOMENT("dd/mm/yyyy hh:mm");

        private final String format;

        Look(String format) { this.format = format; }

        private boolean right() { return this != TEXT && this != TECHNICAL && this != DAY && this != MOMENT; }
        private boolean muted() { return this == TECHNICAL || this == TECHNICAL_NUMBER || this == VOIDED_AMOUNT; }
    }

    /** Created before any row: the style table is written first. */
    private static final class Styles {
        private final XSSFWorkbook book;
        private final TextStyle title;
        private final TextStyle detail;
        private final TextStyle back;
        private final TextStyle note;
        private final TextStyle section;
        private final TextStyle link;
        private final TextStyle heading;
        private final TextStyle numberHeading;
        private final TextStyle technicalHeading;
        private final TextStyle labelHeading;
        /** Two of each: odd and even rows. */
        private final Map<Look, TextStyle[]> looks = new EnumMap<>(Look.class);
        private final Map<Tone, TextStyle> tones = new EnumMap<>(Tone.class);

        private Styles(XSSFWorkbook book) {
            this.book = book;
            title = text(style(ExcelBrand.font(book, 18, true, ExcelBrand.WHITE), ExcelBrand.INK));
            detail = text(style(ExcelBrand.font(book, 10, false, ExcelBrand.ON_INK), ExcelBrand.INK));
            back = text(style(ExcelBrand.font(book, 10, true, ExcelBrand.ORANGE), ExcelBrand.INK));
            note = text(style(ExcelBrand.font(book, 10, false, ExcelBrand.MUTED), null));
            var sectionStyle = style(ExcelBrand.font(book, 12, true, ExcelBrand.INK), null);
            sectionStyle.setVerticalAlignment(VerticalAlignment.BOTTOM);
            sectionStyle.setBorderBottom(BorderStyle.MEDIUM);
            sectionStyle.setBottomBorderColor(ExcelBrand.color(ExcelBrand.ORANGE));
            section = text(sectionStyle);
            var linkFont = ExcelBrand.font(book, 11, true, ExcelBrand.ORANGE_TEXT);
            linkFont.setUnderline(FontUnderline.SINGLE);
            link = text(lined(style(linkFont, ExcelBrand.WHITE)));

            var headingFont = ExcelBrand.font(book, 11, true, ExcelBrand.INK);
            var headingStyle = style(headingFont, ExcelBrand.ORANGE);
            headingStyle.setWrapText(true);
            heading = text(headingStyle);
            var numbers = style(headingFont, ExcelBrand.ORANGE);
            numbers.setWrapText(true);
            numbers.setAlignment(HorizontalAlignment.RIGHT);
            numberHeading = text(numbers);
            var labels = style(headingFont, ExcelBrand.ORANGE);
            labels.setAlignment(HorizontalAlignment.CENTER);
            labelHeading = text(labels);
            var technical = style(ExcelBrand.font(book, 10, true, ExcelBrand.MUTED), ExcelBrand.MUTED_SOFT);
            technical.setWrapText(true);
            technicalHeading = text(technical);

            var body = ExcelBrand.font(book, 11, false, ExcelBrand.INK);
            var muted = ExcelBrand.font(book, 10, false, ExcelBrand.MUTED);
            var voided = ExcelBrand.font(book, 11, false, ExcelBrand.MUTED);
            voided.setStrikeout(true);
            for (var look : Look.values()) {
                var bands = new TextStyle[2];
                for (int band = 0; band < bands.length; band++) {
                    var style = lined(style(look == Look.VOIDED_AMOUNT ? voided : look.muted() ? muted : body, band == 0 ? ExcelBrand.WHITE : ExcelBrand.BAND));
                    style.setDataFormat(book.createDataFormat().getFormat(look.format));
                    style.setAlignment(look.right() ? HorizontalAlignment.RIGHT : HorizontalAlignment.LEFT);
                    style.setWrapText(look == Look.TEXT || look == Look.TECHNICAL);
                    bands[band] = text(style);
                }
                looks.put(look, bands);
            }
            for (var tone : Tone.values()) {
                var style = lined(style(ExcelBrand.font(book, 10, true, tone.text), tone.fill));
                style.setAlignment(HorizontalAlignment.CENTER);
                style.setWrapText(true);
                tones.put(tone, text(style));
            }
        }

        private TextStyle look(Look look, int band) { return looks.get(look)[band]; }
        private TextStyle tone(Tone tone) { return tones.get(tone); }

        private XSSFCellStyle style(XSSFFont font, String fill) {
            var style = book.createCellStyle();
            style.setFont(font);
            style.setVerticalAlignment(VerticalAlignment.CENTER);
            style.setAlignment(HorizontalAlignment.LEFT);
            style.setIndention((short) 1);
            if (fill != null) {
                style.setFillForegroundColor(ExcelBrand.color(fill));
                style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            }
            return style;
        }

        private static XSSFCellStyle lined(XSSFCellStyle style) {
            style.setBorderBottom(BorderStyle.THIN);
            style.setBottomBorderColor(ExcelBrand.color(ExcelBrand.LINE));
            return style;
        }

        private TextStyle text(XSSFCellStyle plain) {
            var quoted = book.createCellStyle();
            quoted.cloneStyleFrom(plain);
            quoted.setQuotePrefixed(true);
            return new TextStyle(plain, quoted);
        }
    }
}
