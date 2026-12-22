package com.leonardorozza.mvgrreparacionesbackend.cuenta.export;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoPresupuesto;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.util.HexFormat;

/** Palette of the application for the Excel files: the operating report and the workbook of the ZIP backup. */
public final class ExcelBrand {
    public static final String INK = "16171A";
    public static final String ORANGE = "FF6A1A";
    /** Orange that can be read as text on white. */
    public static final String ORANGE_TEXT = "C2410C";
    public static final String ORANGE_SOFT = "FFEDE3";
    public static final String WHITE = "FFFFFF";
    public static final String BAND = "FAFAF8";
    public static final String LINE = "E2E1DC";
    public static final String MUTED = "77766F";
    public static final String MUTED_SOFT = "EFEEEA";
    /** Secondary text over {@link #INK}. */
    public static final String ON_INK = "D4D3CD";

    /** Colours of the status labels on screen, with a text dark enough for a small cell. */
    public enum Tone {
        BLUE("1D4ED8", "DCE7FE"), CYAN("0E7490", "D3EFF7"), PINK("BE185D", "FBE2EE"), AMBER("92500A", "FBEACB"),
        VIOLET("6D28D9", "EBE2FE"), GREEN("0F6B3A", "D6F2E0"), INDIGO("4338CA", "E4E2FD"), GRAY("475569", "E7E8EA"), RED("B42318", "FDE0E0");

        public final String text;
        public final String fill;

        Tone(String text, String fill) {
            this.text = text;
            this.fill = fill;
        }

        public static Tone of(EstadoReparacion state) {
            return switch (state) {
                case INGRESADO -> BLUE;
                case EN_DIAGNOSTICO -> CYAN;
                case PRESUPUESTADO, ESPERANDO_ADICIONAL -> PINK;
                case EN_PROCESO -> AMBER;
                case ESPERANDO_REPUESTO -> VIOLET;
                case COMPLETADO -> GREEN;
                case LISTO_SIN_REPARAR -> INDIGO;
                case ENTREGADO, ABANDONADO -> GRAY;
                case NO_REPARABLE, CANCELADO -> RED;
            };
        }

        public static Tone of(EstadoPresupuesto state) {
            return switch (state) {
                case PENDIENTE -> AMBER;
                case APROBADO -> GREEN;
                case RECHAZADO -> RED;
                case VENCIDO -> GRAY;
            };
        }
    }

    private ExcelBrand() { }

    public static XSSFColor color(String hex) { return new XSSFColor(HexFormat.of().parseHex(hex), null); }

    public static XSSFFont font(XSSFWorkbook book, int size, boolean bold, String color) {
        var font = book.createFont();
        font.setFontName("Arial");
        font.setFontHeightInPoints((short) size);
        font.setBold(bold);
        font.setColor(color(color));
        return font;
    }

    /** Lines a wrapped text needs in a column of that width; the library does not compute row heights. */
    public static int lines(String text, int width) {
        int lines = 0;
        int available = Math.max(1, width - 3);
        for (String line : text.split("\\R", -1)) {
            // Room for whole words and characters wider than the average.
            lines += Math.max(1, (int) Math.ceil(line.length() / (available * 0.85)));
        }
        return lines;
    }
}
