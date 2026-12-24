package com.leonardorozza.mvgrreparacionesbackend.importacion;

import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.stream.IntStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What comes out of the file, and the files that are refused before they can cost anything. */
class PlanillaExcelTest {

    private static void rechaza(byte[] archivo, String codigo) {
        assertThatThrownBy(() -> PlanillaExcel.leer(archivo, null)).isInstanceOf(BadRequestException.class)
                .extracting(e -> ((BadRequestException) e).getCode()).isEqualTo(codigo);
    }

    @Test
    void readsTextAndNumbersWithTheirExcelRow() {
        PlanillaExcel p = PlanillaExcel.leer(Excel.con(new Object[]{"Artículo", "Costo"}, new Object[]{}, new Object[]{" Funda ", 1500.5},
                new Object[]{7790001112223L, null, "x"}), null);
        assertThat(p.filas()).extracting(PlanillaExcel.Fila::numero).containsExactly(1, 3, 4); // blank rows are not rows
        assertThat(p.filas().get(1).celda(0)).isEqualTo("Funda");
        assertThat(p.filas().get(1).celda(1)).isEqualTo(new BigDecimal("1500.5"));
        assertThat(p.filas().get(2).celda(0)).isEqualTo(new BigDecimal("7790001112223"));
        assertThat(p.filas().get(2).celda(1)).isNull();
        assertThat(p.filas().get(2).celda(9)).isNull();
    }

    @Test
    void aFormulaGivesItsLastResultAndIsNeverRun() throws Exception {
        try (var libro = new XSSFWorkbook(); var salida = new ByteArrayOutputStream()) {
            var fila = libro.createSheet().createRow(0);
            fila.createCell(0).setCellValue("Cable");
            fila.createCell(1).setCellFormula("1000*1.21");
            libro.getCreationHelper().createFormulaEvaluator().evaluateAll();
            libro.write(salida);
            assertThat((BigDecimal) PlanillaExcel.leer(salida.toByteArray(), null).filas().getFirst().celda(1))
                    .isEqualByComparingTo("1210");
        }
    }

    @Test
    void takesTheFirstSheetWithDataOrTheChosenOne() {
        byte[] archivo = Excel.hojas(new String[]{"Tapa", "Fundas", "Cables"},
                new Object[][][]{{}, {{"Funda"}}, {{"Cable"}}});
        PlanillaExcel p = PlanillaExcel.leer(archivo, null);
        assertThat(p.hojas()).containsExactly("Tapa", "Fundas", "Cables");
        assertThat(p.hoja()).isEqualTo(1);
        assertThat(PlanillaExcel.leer(archivo, 2).filas().getFirst().celda(0)).isEqualTo("Cable");
        assertThatThrownBy(() -> PlanillaExcel.leer(archivo, 7)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void refusesWhatIsNotAnExcelFileWithData() {
        rechaza("Funda;1500".getBytes(StandardCharsets.UTF_8), "EXCEL_FORMATO");
        rechaza(new byte[]{(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, 0, 0, 0, 0}, "EXCEL_FORMATO");
        rechaza(new byte[]{'P', 'K', 3, 4, 9, 9, 9}, "EXCEL_ILEGIBLE");
        rechaza(new byte[0], "EXCEL_FORMATO");
        rechaza(Excel.con(), "EXCEL_VACIO");
    }

    @Test
    void refusesMoreRowsThanItCanReview() {
        Object[][] filas = IntStream.rangeClosed(0, PlanillaExcel.MAX_FILAS + 1).mapToObj(i -> new Object[]{"A" + i}).toArray(Object[][]::new);
        rechaza(Excel.con(filas), "EXCEL_MUCHAS_FILAS");
    }

    @Test
    void refusesASmallFileThatGrowsWhenItIsOpened() throws Exception {
        var salida = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(salida)) {
            zip.putNextEntry(new ZipEntry("xl/worksheets/sheet1.xml"));
            byte[] ceros = new byte[1024 * 1024];
            for (int i = 0; i < 60; i++) zip.write(ceros);
        }
        assertThat(salida.size()).isLessThan(200_000);
        rechaza(salida.toByteArray(), "EXCEL_ILEGIBLE");
    }
}
