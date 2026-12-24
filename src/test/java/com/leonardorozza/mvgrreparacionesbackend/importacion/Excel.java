package com.leonardorozza.mvgrreparacionesbackend.importacion;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

/** Small .xlsx files for the tests, with real numeric cells next to text ones. */
public final class Excel {

    private Excel() {
    }

    public static byte[] con(Object[]... filas) {
        return hojas(new String[]{"Hoja 1"}, new Object[][][]{filas});
    }

    public static byte[] hojas(String[] nombres, Object[][][] hojas) {
        try (var libro = new XSSFWorkbook(); var salida = new ByteArrayOutputStream()) {
            for (int h = 0; h < nombres.length; h++) {
                var hoja = libro.createSheet(nombres[h]);
                for (int f = 0; f < hojas[h].length; f++) {
                    var fila = hoja.createRow(f);
                    for (int c = 0; c < hojas[h][f].length; c++) {
                        Object valor = hojas[h][f][c];
                        if (valor instanceof Number numero) fila.createCell(c).setCellValue(numero.doubleValue());
                        else if (valor != null) fila.createCell(c).setCellValue(valor.toString());
                    }
                }
            }
            libro.write(salida);
            return salida.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
