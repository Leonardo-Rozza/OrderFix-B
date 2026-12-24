package com.leonardorozza.mvgrreparacionesbackend.importacion;

import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.shared.Textos;
import org.apache.poi.openxml4j.exceptions.OpenXML4JException;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.util.XMLHelper;
import org.apache.poi.xssf.eventusermodel.ReadOnlySharedStringsTable;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
import org.xml.sax.SAXException;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipInputStream;

/**
 * The values of one sheet of an .xlsx file. It is read as a stream and bounded before it is parsed: the usual workbook
 * object takes many times the size of the file in memory, and 1 MB of zip can hold gigabytes.
 *
 * @param hojas names of every sheet
 * @param hoja  index of the one that was read
 * @param filas rows with at least one value
 */
record PlanillaExcel(List<String> hojas, int hoja, List<Fila> filas) {

    static final int MAX_FILAS = 2000;
    static final int MAX_COLUMNAS = 40;
    private static final long MAX_DESCOMPRIMIDO = 20L * 1024 * 1024;
    private static final int MAX_ENTRADAS = 1000;
    /** Excel keeps 15 significant digits; the rest is noise of the binary number (1500.0999999999999). */
    private static final MathContext PRECISION = new MathContext(15);

    /** @param numero row number as Excel shows it */
    record Fila(int numero, List<Object> celdas) {

        /** A text, a {@link BigDecimal}, or null when the cell is empty or does not exist. */
        Object celda(Integer columna) {
            return columna == null || columna >= celdas.size() ? null : celdas.get(columna);
        }

        String texto(Integer columna) {
            Object valor = celda(columna);
            return valor instanceof BigDecimal numero ? numero.toPlainString() : (String) valor;
        }
    }

    /** @param hojaElegida index of the sheet, or null for the first one with data */
    static PlanillaExcel leer(byte[] archivo, Integer hojaElegida) {
        if (archivo.length < 4 || archivo[0] != 'P' || archivo[1] != 'K' || archivo[2] != 3 || archivo[3] != 4) {
            throw new BadRequestException("EXCEL_FORMATO",
                    "Ese archivo no es un Excel .xlsx. Abrilo en Excel o Google Sheets y guardalo como .xlsx, sin contraseña.");
        }
        try {
            exigirTamanoRazonable(archivo);
            return leerHojas(archivo, hojaElegida);
        } catch (IOException | OpenXML4JException | SAXException | XMLStreamException | IllegalArgumentException
                 | IllegalStateException | IndexOutOfBoundsException | org.apache.poi.ooxml.POIXMLException e) {
            throw ilegible();
        }
    }

    private static void exigirTamanoRazonable(byte[] archivo) throws IOException {
        long total = 0;
        int entradas = 0;
        byte[] buffer = new byte[16 * 1024];
        try (var zip = new ZipInputStream(new ByteArrayInputStream(archivo))) {
            while (zip.getNextEntry() != null) {
                if (++entradas > MAX_ENTRADAS) throw ilegible();
                for (int leidos; (leidos = zip.read(buffer)) != -1; ) {
                    total += leidos;
                    if (total > MAX_DESCOMPRIMIDO) {
                        throw new BadRequestException("EXCEL_ILEGIBLE",
                                "El archivo es demasiado pesado por dentro. Copiá solo tu lista a un Excel nuevo y subí ese.");
                    }
                }
            }
        }
        if (entradas == 0) throw ilegible();
    }

    private static PlanillaExcel leerHojas(byte[] archivo, Integer hojaElegida)
            throws IOException, OpenXML4JException, SAXException, XMLStreamException {
        try (OPCPackage paquete = OPCPackage.open(new ByteArrayInputStream(archivo))) {
            var textos = new ReadOnlySharedStringsTable(paquete, false);
            var lector = new XSSFReader(paquete);
            FormatosDeCelda formatos;
            try (InputStream estilos = lector.getStylesData()) {
                formatos = FormatosDeCelda.leer(estilos);
            }
            var hojas = (XSSFReader.SheetIterator) lector.getSheetsData();
            List<String> nombres = new ArrayList<>();
            List<Fila> filas = List.of();
            int leida = -1;
            while (hojas.hasNext()) {
                try (InputStream contenido = hojas.next()) {
                    int indice = nombres.size();
                    nombres.add(hojas.getSheetName());
                    if (hojaElegida == null ? filas.isEmpty() : hojaElegida == indice) {
                        filas = leerFilas(contenido, textos, formatos);
                        leida = indice;
                    }
                }
            }
            if (hojaElegida != null && leida == -1) {
                throw new BadRequestException("EXCEL_HOJA", "Esa hoja no está en el archivo.");
            }
            if (filas.isEmpty()) {
                throw new BadRequestException("EXCEL_VACIO", hojaElegida == null
                        ? "El archivo no tiene datos." : "Esa hoja no tiene datos.");
            }
            return new PlanillaExcel(List.copyOf(nombres), leida, filas);
        }
    }

    private static List<Fila> leerFilas(InputStream contenido, ReadOnlySharedStringsTable textos, FormatosDeCelda formatos)
            throws XMLStreamException {
        List<Fila> filas = new ArrayList<>();
        // POI's factory has external entities and DTDs turned off.
        XMLStreamReader xml = XMLHelper.newXMLInputFactory().createXMLStreamReader(contenido);
        int numero = 0;
        int columna = -1;
        String tipo = null;
        String estilo = null;
        StringBuilder valor = new StringBuilder();
        List<Object> celdas = new ArrayList<>();
        while (xml.hasNext()) {
            int evento = xml.next();
            if (evento == XMLStreamConstants.START_ELEMENT) {
                switch (xml.getLocalName()) {
                    case "row" -> {
                        String r = xml.getAttributeValue(null, "r");
                        numero = r == null ? numero + 1 : Integer.parseInt(r);
                        columna = -1;
                        celdas = new ArrayList<>();
                    }
                    case "c" -> {
                        String r = xml.getAttributeValue(null, "r");
                        columna = r == null ? columna + 1 : new CellReference(r).getCol();
                        tipo = xml.getAttributeValue(null, "t");
                        estilo = xml.getAttributeValue(null, "s");
                        valor.setLength(0);
                    }
                    case "v", "t" -> valor.append(xml.getElementText());
                    default -> { }
                }
            } else if (evento == XMLStreamConstants.END_ELEMENT && xml.getLocalName().equals("c")) {
                Object leido = convertir(tipo, valor.toString(), textos);
                if (leido instanceof BigDecimal numerico) leido = formatos.mostrar(numerico, estilo);
                if (leido != null && columna >= 0 && columna < MAX_COLUMNAS) {
                    while (celdas.size() <= columna) celdas.add(null);
                    celdas.set(columna, leido);
                }
            } else if (evento == XMLStreamConstants.END_ELEMENT && xml.getLocalName().equals("row") && !celdas.isEmpty()) {
                if (filas.size() > MAX_FILAS) { // the titles are one more
                    throw new BadRequestException("EXCEL_MUCHAS_FILAS",
                            "El archivo tiene más de " + MAX_FILAS + " filas. Dividilo en partes y cargalas de a una.");
                }
                filas.add(new Fila(numero, celdas));
            }
        }
        return filas;
    }

    private static Object convertir(String tipo, String valor, ReadOnlySharedStringsTable textos) {
        if (valor.isBlank()) {
            return null;
        }
        if (tipo == null || tipo.equals("n")) {
            BigDecimal numero = new BigDecimal(valor.strip()).round(PRECISION).stripTrailingZeros();
            if (Math.abs((long) numero.scale()) > 400) throw new NumberFormatException(); // beyond any Excel number
            return numero.scale() < 0 ? numero.setScale(0) : numero;
        }
        if (tipo.equals("b")) {
            return valor.strip().equals("1") ? "VERDADERO" : "FALSO"; // it would read as a cost of $ 1
        }
        String texto = tipo.equals("s") ? textos.getItemAt(Integer.parseInt(valor.strip())).getString() : valor;
        return Textos.limpiarEspacios(texto.replace('\u00a0', ' '));
    }

    private static BadRequestException ilegible() {
        return new BadRequestException("EXCEL_ILEGIBLE",
                "No pudimos abrir el archivo. Abrilo en Excel o Google Sheets, guardalo de nuevo como .xlsx y probá otra vez.");
    }
}
