package com.leonardorozza.mvgrreparacionesbackend.cuenta.export;

import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.StreamSupport;

/** Reads the exported workbook the way a person sees it: formatted text under each heading. */
public final class ExportWorkbookReader {
    /** Title and links sit above the headings of every data sheet. */
    static final int HEADING_ROW = 2;

    private ExportWorkbookReader() { }

    public static List<String> sheets(byte[] workbook) throws IOException {
        try (var book = open(workbook)) {
            return StreamSupport.stream(book.spliterator(), false).map(Sheet::getSheetName).toList();
        }
    }

    /** Rows below the heading row, keyed by heading; blank cells are empty strings. */
    public static List<Map<String, String>> rows(byte[] workbook, String sheetName, int headingRow) throws IOException {
        try (var book = open(workbook)) {
            var formatter = new DataFormatter(Locale.forLanguageTag("es-AR"));
            var sheet = book.getSheet(sheetName);
            Row headings = sheet.getRow(headingRow);
            var rows = new ArrayList<Map<String, String>>();
            for (int index = headingRow + 1; index <= sheet.getLastRowNum(); index++) {
                var values = new LinkedHashMap<String, String>();
                for (int column = headings.getFirstCellNum(); column < headings.getLastCellNum(); column++) {
                    values.put(headings.getCell(column).getStringCellValue(), formatter.formatCellValue(sheet.getRow(index).getCell(column)));
                }
                rows.add(values);
            }
            return rows;
        }
    }

    public static List<Map<String, String>> rows(byte[] workbook, String sheetName) throws IOException {
        return rows(workbook, sheetName, HEADING_ROW);
    }

    /** Every visible text of the workbook, to assert what is and is not in it. */
    public static String text(byte[] workbook) throws IOException {
        try (var book = open(workbook)) {
            var formatter = new DataFormatter(Locale.forLanguageTag("es-AR"));
            var text = new StringBuilder();
            for (Sheet sheet : book) for (Row row : sheet) row.forEach(cell -> text.append(formatter.formatCellValue(cell)).append('\n'));
            return text.toString();
        }
    }

    static XSSFWorkbook open(byte[] workbook) throws IOException {
        return new XSSFWorkbook(new ByteArrayInputStream(workbook));
    }
}
