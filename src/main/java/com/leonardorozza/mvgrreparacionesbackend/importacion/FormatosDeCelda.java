package com.leonardorozza.mvgrreparacionesbackend.importacion;

import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.util.XMLHelper;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * What a numeric cell shows. In the file, 10 May 2026 is 46152 and US$ 12 is 12: read without the format, a price that
 * Excel turned into a date becomes a cost of $ 46.152.
 */
final class FormatosDeCelda {

    private enum Clase { NUMERO, FECHA, DOLARES }

    private static final Pattern DOLARES = Pattern.compile("us\\$|u\\$s|usd", Pattern.CASE_INSENSITIVE);
    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final List<Clase> porEstilo;

    private FormatosDeCelda(List<Clase> porEstilo) {
        this.porEstilo = porEstilo;
    }

    /** @param estilos the styles of the file, null when it has none */
    static FormatosDeCelda leer(InputStream estilos) throws XMLStreamException {
        List<Clase> clases = new ArrayList<>();
        if (estilos != null) {
            Map<Integer, String> propios = new HashMap<>();
            boolean enCeldas = false;
            XMLStreamReader xml = XMLHelper.newXMLInputFactory().createXMLStreamReader(estilos);
            while (xml.hasNext()) {
                int evento = xml.next();
                if (evento == XMLStreamConstants.START_ELEMENT) {
                    switch (xml.getLocalName()) {
                        case "numFmt" -> propios.put(entero(xml, "numFmtId"), xml.getAttributeValue(null, "formatCode"));
                        case "cellXfs" -> enCeldas = true;
                        case "xf" -> {
                            if (enCeldas) clases.add(clase(entero(xml, "numFmtId"), propios));
                        }
                        default -> { }
                    }
                } else if (evento == XMLStreamConstants.END_ELEMENT && xml.getLocalName().equals("cellXfs")) {
                    enCeldas = false;
                }
            }
        }
        return new FormatosDeCelda(clases);
    }

    /** The number, or the text a person sees when it is a date or dollars. */
    Object mostrar(BigDecimal numero, String estilo) {
        int indice = estilo == null ? 0 : Integer.parseInt(estilo);
        return switch (indice >= 0 && indice < porEstilo.size() ? porEstilo.get(indice) : Clase.NUMERO) {
            case NUMERO -> numero;
            case DOLARES -> "US$ " + numero.setScale(2, RoundingMode.HALF_UP).toPlainString();
            case FECHA -> {
                var fecha = DateUtil.isValidExcelDate(numero.doubleValue()) ? DateUtil.getLocalDateTime(numero.doubleValue()) : null;
                yield fecha == null ? "fecha" : fecha.format(DIA);
            }
        };
    }

    private static Clase clase(int id, Map<Integer, String> propios) {
        String formato = propios.get(id);
        if (formato != null && DOLARES.matcher(formato).find()) return Clase.DOLARES;
        return DateUtil.isADateFormat(id, formato) ? Clase.FECHA : Clase.NUMERO;
    }

    private static int entero(XMLStreamReader xml, String atributo) {
        String valor = xml.getAttributeValue(null, atributo);
        return valor == null ? 0 : Integer.parseInt(valor);
    }
}
