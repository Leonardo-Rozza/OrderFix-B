package com.leonardorozza.mvgrreparacionesbackend.importacion;

import java.math.BigDecimal;
import java.util.regex.Pattern;

/**
 * Reads an amount the way people type it in Argentina ("$ 1.500,50"). What is not clearly one number is refused, never
 * guessed: a wrong cost gives a wrong profit in every later sale.
 */
final class NumeroEscrito {

    private static final int LARGO_MAXIMO = 30;
    private static final String MONEDA = "(?:u\\$s|us\\$|usd|ars|\\$)";
    private static final Pattern ANTES = Pattern.compile("^" + MONEDA + "\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern DESPUES = Pattern.compile("(?:\\s*" + MONEDA + "|[.,]-+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern MILES_CON_PUNTO = Pattern.compile("-?[1-9]\\d{0,2}(?:\\.\\d{3})+(?:,\\d+)?");
    private static final Pattern MILES_CON_COMA = Pattern.compile("-?[1-9]\\d{0,2}(?:(?:,\\d{3})+\\.\\d+|(?:,\\d{3}){2,})");
    /** "1,500" is fifteen hundred in one spreadsheet and one and a half in the next one. */
    private static final Pattern DUDOSO = Pattern.compile("-?[1-9]\\d{0,2},\\d{3}");
    private static final Pattern SIMPLE = Pattern.compile("-?\\d+(?:[.,]\\d+)?");

    private NumeroEscrito() {
    }

    /**
     * @param celda a numeric cell, a text one or null
     * @return the number, or null when the cell says nothing (blank, a dash or only the currency sign)
     * @throws NumberFormatException when there is something that is not one clear number
     */
    static BigDecimal leer(Object celda) {
        if (celda == null || celda instanceof BigDecimal) {
            return (BigDecimal) celda;
        }
        String texto = celda.toString().strip();
        if (texto.length() > LARGO_MAXIMO) {
            throw new NumberFormatException();
        }
        texto = DESPUES.matcher(ANTES.matcher(texto).replaceFirst("")).replaceFirst("").strip();
        if (texto.isEmpty() || texto.equals("-")) {
            return null;
        }
        if (MILES_CON_PUNTO.matcher(texto).matches()) {
            return new BigDecimal(texto.replace(".", "").replace(',', '.'));
        }
        if (MILES_CON_COMA.matcher(texto).matches()) {
            return new BigDecimal(texto.replace(",", ""));
        }
        if (DUDOSO.matcher(texto).matches() || !SIMPLE.matcher(texto).matches()) {
            throw new NumberFormatException();
        }
        return new BigDecimal(texto.replace(',', '.'));
    }
}
