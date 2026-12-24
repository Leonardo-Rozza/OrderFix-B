package com.leonardorozza.mvgrreparacionesbackend.importacion;

import java.math.BigDecimal;
import java.util.regex.Pattern;

/**
 * Reads an amount the way people type it in Argentina ("$ 1.500,50"). What is not clearly one number is refused, never
 * guessed: a wrong cost gives a wrong profit in every later sale.
 */
final class NumeroEscrito {

    private static final int LARGO_MAXIMO = 30;
    private static final String MONEDA = "(?:u\\$s|us\\$|usd|ars|ar\\$|pesos?|\\$)";
    private static final Pattern ANTES = Pattern.compile("^" + MONEDA + "\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern DESPUES = Pattern.compile("(?:\\s*" + MONEDA + "|[.,]-+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern MILES_CON_PUNTO = Pattern.compile("-?[1-9]\\d{0,2}(?:\\.\\d{3})+(?:,\\d+)?");
    private static final Pattern MILES_CON_COMA = Pattern.compile("-?[1-9]\\d{0,2}(?:(?:,\\d{3})+\\.\\d+|(?:,\\d{3}){2,})");
    /** "1,500" is fifteen hundred in one spreadsheet and one and a half in the next one. */
    private static final Pattern DUDOSO = Pattern.compile("-?[1-9]\\d{0,2},\\d{3}");
    private static final Pattern EN_DOLARES = Pattern.compile(".*(?:u\\$s|us\\$|usd).*", Pattern.CASE_INSENSITIVE);
    private static final Pattern EN_PESOS = Pattern.compile(".*(?:ars|ar\\$|pesos?).*", Pattern.CASE_INSENSITIVE);
    private static final Pattern UNIDADES = Pattern.compile("(?<=\\d)\\s*(?:u|un|uni|unid|unidad|unidades)\\.?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern NO_HAY = Pattern.compile("sin stock|agotad[oa]s?|no hay", Pattern.CASE_INSENSITIVE);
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

    /** Nobody writes a third of a cent of a peso, so in pesos "1,500" can only be fifteen hundred. */
    static BigDecimal leerPesos(Object celda) {
        if (celda instanceof String texto) {
            String numero = DESPUES.matcher(ANTES.matcher(texto.strip()).replaceFirst("")).replaceFirst("").strip();
            if (DUDOSO.matcher(numero).matches()) return new BigDecimal(numero.replace(",", ""));
        }
        return leer(celda);
    }

    /** "12 unid." is 12 and "agotado" is 0. */
    static BigDecimal leerCantidad(Object celda) {
        if (!(celda instanceof String texto)) return leer(celda);
        return NO_HAY.matcher(texto.strip()).matches() ? BigDecimal.ZERO
                : leer(UNIDADES.matcher(texto.strip()).replaceFirst(""));
    }

    static boolean diceDolares(Object celda) {
        return celda instanceof String texto && EN_DOLARES.matcher(texto).matches();
    }

    /** "$ 3.500": pesos or dollars, depending on what surrounds it. */
    static boolean soloSigno(Object celda) {
        return celda instanceof String texto && texto.contains("$") && !diceDolares(celda);
    }

    static boolean dicePesos(Object celda) {
        return celda instanceof String texto && EN_PESOS.matcher(texto).matches();
    }
}
