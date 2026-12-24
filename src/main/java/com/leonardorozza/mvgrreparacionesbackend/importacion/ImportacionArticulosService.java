package com.leonardorozza.mvgrreparacionesbackend.importacion;

import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.importacion.OpcionesImportacion.Moneda;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** The three steps of the import. Each one reads the file again: the server keeps nothing between them. */
@Service
@RequiredArgsConstructor
public class ImportacionArticulosService {

    private static final int EJEMPLOS = 3;

    private final CargaArticulos carga;

    public LecturaResponse leer(MultipartFile archivo, Integer hoja) {
        PlanillaExcel planilla = abrir(archivo, hoja);
        Columnas columnas = Columnas.de(planilla);
        List<PlanillaExcel.Fila> datos = planilla.filas().stream()
                .filter(f -> f.numero() > columnas.filaTitulos()).toList();
        PlanillaExcel.Fila titulos = planilla.filas().stream()
                .filter(f -> f.numero() == columnas.filaTitulos()).findFirst().orElse(null);
        Columnas.Propuesta p = columnas.propuesta();
        return new LecturaResponse(planilla.hojas(), planilla.hoja(), datos.size(), describir(titulos, datos),
                new LecturaResponse.Propuesta(p.nombre(), p.sumarAlNombre(), p.costo(), p.stock(), p.precio(), p.codigo(), p.categoria(),
                        p.dolares() || casiTodoEnDolares(datos, p.costo()) ? Moneda.USD : Moneda.ARS));
    }

    public RevisionResponse revisar(MultipartFile archivo, OpcionesImportacion opciones) {
        return carga.revisar(abrir(archivo, opciones), opciones);
    }

    public RevisionResponse.Resultado importar(MultipartFile archivo, OpcionesImportacion opciones) {
        return carga.guardar(abrir(archivo, opciones), opciones);
    }

    private PlanillaExcel abrir(MultipartFile archivo, OpcionesImportacion opciones) {
        if (opciones == null) {
            throw new BadRequestException("EXCEL_COLUMNAS", "Decinos en qué columna está cada dato.");
        }
        opciones.exigirColumnasDistintas();
        return abrir(archivo, opciones.hoja());
    }

    private PlanillaExcel abrir(MultipartFile archivo, Integer hoja) {
        carga.exigirPlan();
        try {
            return PlanillaExcel.leer(archivo == null ? new byte[0] : archivo.getBytes(), hoja);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The title may not say it, but the cells do: "US$ 12". */
    private static boolean casiTodoEnDolares(List<PlanillaExcel.Fila> datos, Integer costo) {
        List<Object> costos = datos.stream().map(f -> f.celda(costo)).filter(Objects::nonNull).toList();
        return costos.stream().filter(NumeroEscrito::diceDolares).count() * 2 > costos.size();
    }

    private static List<LecturaResponse.Columna> describir(PlanillaExcel.Fila titulos, List<PlanillaExcel.Fila> datos) {
        List<LecturaResponse.Columna> columnas = new ArrayList<>();
        for (int c = 0; c < PlanillaExcel.MAX_COLUMNAS; c++) {
            int columna = c;
            String titulo = titulos == null ? null : titulos.texto(columna);
            List<String> ejemplos = datos.stream().map(f -> ejemplo(f.celda(columna))).filter(Objects::nonNull)
                    .distinct().limit(EJEMPLOS).toList();
            if (titulo != null || !ejemplos.isEmpty()) {
                columnas.add(new LecturaResponse.Columna(columna, titulo, ejemplos));
            }
        }
        return columnas;
    }

    private static String ejemplo(Object celda) {
        if (celda instanceof BigDecimal numero) return numero.toPlainString().replace('.', ',');
        String texto = (String) celda;
        return texto != null && texto.length() > 60 ? texto.substring(0, 60) + "…" : texto;
    }
}
