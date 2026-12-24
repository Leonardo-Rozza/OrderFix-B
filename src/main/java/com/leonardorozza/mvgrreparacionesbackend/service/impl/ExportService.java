package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.clientes.persistence.Cliente;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Cobro;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.export.ExcelBrand;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.export.ExcelBrand.Tone;
import com.leonardorozza.mvgrreparacionesbackend.equipos.persistence.Equipo;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Presupuesto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoPago;
import com.leonardorozza.mvgrreparacionesbackend.clientes.persistence.ClienteRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.CobroRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.PresupuestoRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.ReparacionRepository;
import com.leonardorozza.mvgrreparacionesbackend.salidas.persistence.Salida;
import com.leonardorozza.mvgrreparacionesbackend.salidas.persistence.SalidaRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.finanzas.EstadoCuentaOrden;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reporte operativo del taller actual: Clientes, Órdenes, Cobros, Presupuestos y Salidas.
 * Disponible para su titular en cualquier plan. No es una exportación integral
 * ni un comprobante fiscal; los cobros describen registros manuales del taller.
 */
@Service
@RequiredArgsConstructor
public class ExportService {

    private static final String ALCANCE = "Reporte operativo de clientes, órdenes, cobros, presupuestos y salidas. "
            + "No incluye todas las categorías de datos ni archivos del taller. "
            + "Los cobros son registros manuales de pagos recibidos fuera de OrdenFix; "
            + "no acreditan pagos verificados por la app. Documento informativo, sin validez fiscal.";

    private final ClienteRepository clienteRepository;
    private final ReparacionRepository reparacionRepository;
    private final CobroRepository cobroRepository;
    private final PresupuestoRepository presupuestoRepository;
    private final SalidaRepository salidaRepository;
    private final TenantService tenantService;
    private final BusinessCalendar businessCalendar;

    /** Filas 0-2: taller, momento de generación y período. La fila 3 es el encabezado de columnas. */
    private static final int FILA_ENCABEZADO = 3;
    private static final int PRIMERA_FILA_DATOS = FILA_ENCABEZADO + 1;
    private static final int FILAS_EN_MEMORIA = 100;
    private static final DateTimeFormatter MOMENTO = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final String TOTAL_ORDENES = "Total (sin canceladas ni abandonadas)";
    private static final String TOTAL_COBROS = "Total cobrado (sin anulados)";
    private static final String TOTAL_SALIDAS = "Total de salidas (sin anuladas)";

    private record Cabecera(String taller, String generado, String periodo) {
        Cabecera conPeriodo(String texto) {
            return new Cabecera(taller, generado, texto);
        }
    }

    @Transactional(readOnly = true)
    public byte[] exportarExcel(RangoExport rango) {
        Taller taller = tenantService.currentTallerRef();
        Long tallerId = taller.getId();
        Cabecera cabecera = new Cabecera(taller.getNombre(),
                "Generado el " + MOMENTO.format(businessCalendar.ahora()), "Período: " + rango.etiqueta());

        // Las filas ya escritas pasan a un archivo temporal comprimido, que se borra al cerrar: con el libro entero en
        // memoria, la descarga de un solo taller grande podía agotar la de toda la aplicación.
        try (XSSFWorkbook libro = new XSSFWorkbook();
             SXSSFWorkbook wb = new SXSSFWorkbook(libro, FILAS_EN_MEMORIA, true)) {
            Estilos estilos = new Estilos(libro);
            libro.getProperties().getCoreProperties().setTitle("OrdenFix — reporte operativo");
            libro.getProperties().getCoreProperties().setDescription(ALCANCE);

            hojaClientes(wb, estilos, cabecera.conPeriodo("Clientes: lista completa, sin filtro de período"),
                    clienteRepository.findAllByTallerIdOrderByApellidoAscNombreAscIdAsc(tallerId));
            hojaOrdenes(wb, estilos, cabecera, rango.acotado()
                    ? reparacionRepository.findExportablesEntre(tallerId, rango.desde(), rango.hasta())
                    : reparacionRepository.findAllByTallerIdOrderByFechaIngresoAscIdAsc(tallerId));
            hojaCobros(wb, estilos, cabecera, rango.acotado()
                    ? cobroRepository.findAllByTallerIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByIdAsc(
                            tallerId, rango.desdeHora(), rango.hastaHora())
                    : cobroRepository.findAllByTallerIdOrderByIdAsc(tallerId));
            hojaPresupuestos(wb, estilos, cabecera, rango.acotado()
                    ? presupuestoRepository.findAllByTallerIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByIdAsc(
                            tallerId, rango.desdeHora(), rango.hastaHora())
                    : presupuestoRepository.findAllByTallerIdOrderByIdAsc(tallerId));
            hojaSalidas(wb, estilos, cabecera, rango.acotado()
                    ? salidaRepository.findAllByTallerIdAndFechaGreaterThanEqualAndFechaLessThanOrderByFechaAscIdAsc(
                            tallerId, rango.desde(), rango.hasta())
                    : salidaRepository.findAllByTallerIdOrderByFechaAscIdAsc(tallerId));

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo generar el Excel de exportación", e);
        }
    }

    private void hojaClientes(Workbook wb, Estilos estilos, Cabecera cabecera, List<Cliente> clientes) {
        Sheet hoja = nuevaHoja(wb, "Clientes", estilos, cabecera,
                "ID", "Nombre", "Apellido", "Teléfono", "Email", "Dirección");
        Columna[] columnas = {
                col(10, Formato.ENTERO), col(24), col(24), col(23), col(36), col(44)};
        int fila = PRIMERA_FILA_DATOS;
        for (Cliente c : clientes) {
            Row r = hoja.createRow(fila++);
            numero(r, 0, c.getId());
            texto(r, 1, c.getNombre());
            texto(r, 2, c.getApellido());
            texto(r, 3, c.getTelefono());
            texto(r, 4, c.getEmail());
            texto(r, 5, c.getDireccion());
            estilizarFila(r, estilos, columnas);
        }
        terminarHoja(hoja, fila - 1, columnas);
    }

    private void hojaOrdenes(Workbook wb, Estilos estilos, Cabecera cabecera, List<Reparacion> reparaciones) {
        Sheet hoja = nuevaHoja(wb, "Órdenes", estilos, cabecera,
                "N° orden", "Fecha ingreso", "Cliente", "Teléfono", "Equipo", "Tipo de equipo", "Serie / IMEI",
                "Problema", "Estado de reparación", "Técnico", "Total", "Cobrado", "Pendiente de cobro",
                "Excedente", "Requiere revisión", "Estado de pago", "Fecha entrega",
                "Garantía hasta", "Código seguimiento");

        Map<Long, BigDecimal> cobradoPorOrden = cobradoPorOrden(reparaciones);

        BigDecimal totalGeneral = BigDecimal.ZERO;
        BigDecimal totalCobrado = BigDecimal.ZERO;
        BigDecimal totalPendiente = BigDecimal.ZERO;
        BigDecimal totalExcedente = BigDecimal.ZERO;
        Columna[] columnas = {
                col(19), col(17, Formato.FECHA), col(30), col(23), col(28), col(24), col(23),
                col(48), col(24), col(23), col(22, Formato.MONEDA), col(22, Formato.MONEDA),
                col(22, Formato.MONEDA), col(22, Formato.MONEDA), col(19), col(23),
                col(17, Formato.FECHA), col(17, Formato.FECHA), col(28)};
        int fila = PRIMERA_FILA_DATOS;
        for (Reparacion rep : reparaciones) {
            Cliente cliente = rep.getEquipo().getCliente();
            BigDecimal cobrado = cobradoPorOrden.getOrDefault(rep.getId(), BigDecimal.ZERO);
            EstadoCuentaOrden cuenta = EstadoCuentaOrden.de(rep.calcularTotal(), cobrado);
            // Una orden cancelada o abandonada no representa plata a cobrar: queda en la hoja, fuera de los totales.
            if (rep.getEstado() != EstadoReparacion.CANCELADO && rep.getEstado() != EstadoReparacion.ABANDONADO) {
                totalGeneral = totalGeneral.add(cuenta.total());
                totalCobrado = totalCobrado.add(cuenta.cobrado());
                totalPendiente = totalPendiente.add(cuenta.saldo());
                totalExcedente = totalExcedente.add(cuenta.excedente());
            }

            Row r = hoja.createRow(fila++);
            texto(r, 0, numeroOrden(rep));
            fecha(r, 1, rep.getFechaIngreso());
            texto(r, 2, unir(cliente.getNombre(), cliente.getApellido()));
            texto(r, 3, cliente.getTelefono());
            texto(r, 4, unir(rep.getEquipo().getMarca(), rep.getEquipo().getModelo()));
            texto(r, 5, tipoEquipo(rep.getEquipo()));
            texto(r, 6, rep.getEquipo().getImei());
            texto(r, 7, rep.getDescripcionProblema());
            texto(r, 8, EtiquetasExport.estadoOrden(rep.getEstado()));
            texto(r, 9, rep.getTecnico() != null ? rep.getTecnico().getUsername() : null);
            numero(r, 10, cuenta.total());
            numero(r, 11, cuenta.cobrado());
            numero(r, 12, cuenta.saldo());
            numero(r, 13, cuenta.excedente());
            texto(r, 14, cuenta.requiereRevision() ? "Sí" : "No");
            texto(r, 15, EtiquetasExport.estadoPago(EstadoPago.de(cuenta.total(), cuenta.cobrado())));
            fecha(r, 16, rep.getFechaEntrega());
            fecha(r, 17, rep.getGarantiaFin());
            texto(r, 18, rep.getCodigoSeguimiento());
            estilizarFila(r, estilos, columnas);
            if (rep.getEstado() != null) r.getCell(8).setCellStyle(estilos.tono(Tone.of(rep.getEstado())));
        }
        terminarHoja(hoja, fila - 1, columnas);
        filaTotales(hoja, estilos, fila + 1, TOTAL_ORDENES, 9,
                Map.of(10, totalGeneral, 11, totalCobrado, 12, totalPendiente, 13, totalExcedente));
    }

    private static String tipoEquipo(Equipo equipo) {
        if (equipo.getTipo() == null) return "Otro / sin clasificar";
        return switch (equipo.getTipo()) {
            case CELULAR -> "Celular";
            case TABLET -> "Tablet";
            case JOYSTICK -> "Joystick";
            case NOTEBOOK -> "Notebook";
            case CONSOLA -> "Consola";
            case PC_ESCRITORIO -> "PC de escritorio";
            case MONITOR -> "Monitor";
            case TV -> "TV";
            case OTRO -> "Otro / sin clasificar";
        };
    }

    private void hojaCobros(Workbook wb, Estilos estilos, Cabecera cabecera, List<Cobro> cobros) {
        Sheet hoja = nuevaHoja(wb, "Cobros", estilos, cabecera,
                "Fecha", "Orden o venta", "Monto", "Método de cobro", "Referencia", "Estado",
                "Anulado el", "Anulado por", "Motivo de anulación", "Observaciones");
        BigDecimal totalActivos = BigDecimal.ZERO;
        Columna[] columnas = {
                col(23, Formato.FECHA_HORA), col(19), col(22, Formato.MONEDA), col(23),
                col(30), col(17), col(23, Formato.FECHA_HORA), col(23), col(44), col(48)};
        int fila = PRIMERA_FILA_DATOS;
        for (Cobro c : cobros) {
            if (!c.estaAnulado() && c.getMonto() != null) totalActivos = totalActivos.add(c.getMonto());
            Row r = hoja.createRow(fila++);
            fechaHora(r, 0, c.getCreatedAt());
            texto(r, 1, c.getVenta() == null ? numeroOrden(c.getReparacion()) : "Venta N.º " + c.getVenta().getNumero());
            numero(r, 2, c.getMonto());
            texto(r, 3, EtiquetasExport.metodo(c.getMetodo()));
            texto(r, 4, c.getReferencia());
            texto(r, 5, c.estaAnulado() ? "Anulado" : "Activo");
            fechaHora(r, 6, c.getAnuladoAt());
            texto(r, 7, c.getAnuladoPor() != null ? c.getAnuladoPor().getUsername() : null);
            texto(r, 8, c.getMotivoAnulacion());
            texto(r, 9, c.getObservaciones());
            estilizarFila(r, estilos, columnas);
            r.getCell(5).setCellStyle(estilos.tono(c.estaAnulado() ? Tone.RED : Tone.GREEN));
            if (c.estaAnulado()) r.getCell(2).setCellStyle(estilos.monedaAnulada(r.getRowNum()));
        }
        terminarHoja(hoja, fila - 1, columnas);
        filaTotales(hoja, estilos, fila + 1, TOTAL_COBROS, 1, Map.of(2, totalActivos));
    }

    private void hojaPresupuestos(Workbook wb, Estilos estilos, Cabecera cabecera, List<Presupuesto> presupuestos) {
        Sheet hoja = nuevaHoja(wb, "Presupuestos", estilos, cabecera,
                "Fecha", "N° orden", "Tipo de presupuesto", "Estado de presupuesto", "Total", "Válido hasta", "Respondido");
        Columna[] columnas = {
                col(23, Formato.FECHA_HORA), col(19), col(24), col(24), col(22, Formato.MONEDA),
                col(23, Formato.FECHA_HORA), col(23, Formato.FECHA_HORA)};
        int fila = PRIMERA_FILA_DATOS;
        for (Presupuesto p : presupuestos) {
            Row r = hoja.createRow(fila++);
            fechaHora(r, 0, p.getCreatedAt());
            texto(r, 1, numeroOrden(p.getReparacion()));
            texto(r, 2, EtiquetasExport.tipoPresupuesto(p.getTipo()));
            texto(r, 3, EtiquetasExport.estadoPresupuesto(p.getEstadoEfectivo()));
            numero(r, 4, p.getTotal());
            fechaHora(r, 5, p.getValidoHasta());
            fechaHora(r, 6, p.getFechaRespuesta());
            estilizarFila(r, estilos, columnas);
            r.getCell(3).setCellStyle(estilos.tono(Tone.of(p.getEstadoEfectivo())));
        }
        // Un presupuesto no es plata recibida: sin fila de totales.
        terminarHoja(hoja, fila - 1, columnas);
    }

    private void hojaSalidas(Workbook wb, Estilos estilos, Cabecera cabecera, List<Salida> salidas) {
        Sheet hoja = nuevaHoja(wb, "Salidas", estilos, cabecera,
                "Fecha", "Categoría", "Monto", "Método", "Detalle", "Estado",
                "Registrada por", "Anulada el", "Anulada por", "Motivo de anulación");
        BigDecimal totalActivas = BigDecimal.ZERO;
        Columna[] columnas = {
                col(17, Formato.FECHA), col(32), col(22, Formato.MONEDA), col(23), col(48), col(17), col(23),
                col(23, Formato.FECHA_HORA), col(23), col(44)};
        int fila = PRIMERA_FILA_DATOS;
        for (Salida s : salidas) {
            if (!s.estaAnulada()) totalActivas = totalActivas.add(s.getMonto());
            Row r = hoja.createRow(fila++);
            fecha(r, 0, s.getFecha());
            texto(r, 1, EtiquetasExport.categoriaSalida(s.getCategoria()));
            numero(r, 2, s.getMonto());
            texto(r, 3, EtiquetasExport.metodo(s.getMetodo()));
            texto(r, 4, s.getDetalle());
            texto(r, 5, s.estaAnulada() ? "Anulada" : "Activa");
            texto(r, 6, s.getRegistradaPorNombre());
            fechaHora(r, 7, s.getAnuladaAt());
            texto(r, 8, s.getAnuladaPorNombre());
            texto(r, 9, s.getMotivoAnulacion());
            estilizarFila(r, estilos, columnas);
            r.getCell(5).setCellStyle(estilos.tono(s.estaAnulada() ? Tone.RED : Tone.GREEN));
            if (s.estaAnulada()) r.getCell(2).setCellStyle(estilos.monedaAnulada(r.getRowNum()));
        }
        terminarHoja(hoja, fila - 1, columnas);
        filaTotales(hoja, estilos, fila + 1, TOTAL_SALIDAS, 1, Map.of(2, totalActivas));
    }

    // ---- helpers ----

    /** Une las partes no vacías con un espacio, sin imprimir "null" ni espacios de más. */
    private static String unir(String... partes) {
        StringBuilder unido = new StringBuilder();
        for (String parte : partes) {
            if (parte == null || parte.isBlank()) continue;
            if (!unido.isEmpty()) unido.append(' ');
            unido.append(parte.trim());
        }
        return unido.toString();
    }

    /** Cobrado agrupado por orden en una sola query (evita N+1). */
    private Map<Long, BigDecimal> cobradoPorOrden(List<Reparacion> reparaciones) {
        Map<Long, BigDecimal> resultado = new HashMap<>();
        List<Long> ids = reparaciones.stream().map(Reparacion::getId).toList();
        if (!ids.isEmpty()) {
            for (Object[] par : cobroRepository.sumByReparacionIds(ids)) {
                resultado.put((Long) par[0], (BigDecimal) par[1]);
            }
        }
        return resultado;
    }

    private Sheet nuevaHoja(Workbook wb, String nombre, Estilos estilos, Cabecera cabecera, String... columnas) {
        Sheet hoja = wb.createSheet(nombre);
        // Encabezado y filtros: el taller y el período quedan arriba; la tabla empieza en FILA_ENCABEZADO.
        hoja.createFreezePane(0, PRIMERA_FILA_DATOS);
        hoja.setDisplayGridlines(false);
        hoja.setPrintGridlines(false);
        hoja.setRepeatingRows(new CellRangeAddress(FILA_ENCABEZADO, FILA_ENCABEZADO, -1, -1));
        hoja.getPrintSetup().setLandscape(true);
        hoja.getPrintSetup().setPaperSize(PrintSetup.A4_PAPERSIZE);
        hoja.getHeader().setLeft("&BOrdenFix · " + nombre);
        hoja.getFooter().setCenter("&8Informativo, sin validez fiscal. Cobros registrados por el taller.");
        hoja.getFooter().setRight("&8&P / &N");
        ((SXSSFSheet) hoja).setTabColor(ExcelBrand.color(ExcelBrand.ORANGE));

        infoFila(hoja, 0, cabecera.taller(), estilos.titulo, 34, columnas.length);
        infoFila(hoja, 1, cabecera.generado(), estilos.detalle, 20, columnas.length);
        infoFila(hoja, 2, cabecera.periodo(), estilos.detalle, 20, columnas.length);

        Row header = hoja.createRow(FILA_ENCABEZADO);
        header.setHeightInPoints(36);
        for (int i = 0; i < columnas.length; i++) {
            Cell celda = header.createCell(i);
            celda.setCellValue(columnas[i]);
            celda.setCellStyle(estilos.encabezado);
        }

        // El alcance viaja con el archivo, sin desplazar la tabla ni sus filtros.
        CreationHelper helper = wb.getCreationHelper();
        ClientAnchor anchor = helper.createClientAnchor();
        anchor.setCol1(0);
        anchor.setCol2(5);
        anchor.setRow1(PRIMERA_FILA_DATOS);
        anchor.setRow2(PRIMERA_FILA_DATOS + 7);
        Comment nota = hoja.createDrawingPatriarch().createCellComment(anchor);
        nota.setAuthor("OrdenFix");
        nota.setString(helper.createRichTextString(ALCANCE));
        nota.setAddress(FILA_ENCABEZADO, 0);
        return hoja;
    }

    private void infoFila(Sheet hoja, int indice, String texto, CellStyle estilo, int alto, int columnas) {
        Row fila = hoja.createRow(indice);
        fila.setHeightInPoints(alto);
        for (int col = 0; col < columnas; col++) fila.createCell(col).setCellStyle(estilo);
        fila.getCell(0).setCellValue(texto == null ? "" : texto);
    }

    /**
     * Fila de totales debajo de los datos, separada por una fila en blanco y fuera del rango del filtro.
     * Los importes son valores calculados acá, no fórmulas; la etiqueta abarca las columnas hasta {@code ultimaColEtiqueta}.
     */
    private void filaTotales(Sheet hoja, Estilos estilos, int indice, String etiqueta, int ultimaColEtiqueta,
                             Map<Integer, BigDecimal> totales) {
        Row fila = hoja.createRow(indice);
        fila.setHeightInPoints(28);
        for (int col = 0; col <= ultimaColEtiqueta; col++) {
            fila.createCell(col).setCellStyle(estilos.totalEtiqueta);
        }
        fila.getCell(0).setCellValue(etiqueta);
        if (ultimaColEtiqueta > 0) {
            hoja.addMergedRegion(new CellRangeAddress(indice, indice, 0, ultimaColEtiqueta));
        }
        totales.forEach((col, valor) -> {
            Cell celda = fila.createCell(col);
            celda.setCellValue(valor.doubleValue());
            celda.setCellStyle(estilos.totalMoneda);
        });
    }

    private enum Formato {
        TEXTO("@"), ENTERO("0"), MONEDA("\"$\" #,##0.00;[Red]\"$\" -#,##0.00"),
        FECHA("dd/mm/yyyy"), FECHA_HORA("dd/mm/yyyy hh:mm");

        private final String patron;

        Formato(String patron) {
            this.patron = patron;
        }
    }

    private record Columna(int ancho, Formato formato) {}

    private static Columna col(int ancho) {
        return col(ancho, Formato.TEXTO);
    }

    private static Columna col(int ancho, Formato formato) {
        return new Columna(ancho, formato);
    }

    /** Cantidad fija de estilos por libro; nunca se crea uno por celda o fila. */
    private static final class Estilos {
        private final CellStyle encabezado;
        private final CellStyle titulo;
        private final CellStyle detalle;
        private final CellStyle totalEtiqueta;
        private final CellStyle totalMoneda;
        private final Map<Formato, CellStyle[]> cuerpo = new EnumMap<>(Formato.class);
        /** Variantes con quotePrefix, creadas bajo demanda: a lo sumo una por formato y banda. */
        private final Map<Formato, CellStyle[]> cuerpoProtegido = new EnumMap<>(Formato.class);
        private final Map<Tone, CellStyle> tonos = new EnumMap<>(Tone.class);
        private final CellStyle[] anulada = new CellStyle[2];
        private XSSFFont tachada;
        private final XSSFWorkbook libro;

        private Estilos(XSSFWorkbook wb) {
            libro = wb;
            XSSFFont fuente = ExcelBrand.font(wb, 11, false, ExcelBrand.INK);
            XSSFFont negrita = ExcelBrand.font(wb, 11, true, ExcelBrand.INK);
            XSSFCellStyle header = relleno(wb, negrita, ExcelBrand.ORANGE);
            header.setWrapText(true);
            encabezado = header;
            titulo = relleno(wb, ExcelBrand.font(wb, 18, true, ExcelBrand.WHITE), ExcelBrand.INK);
            detalle = relleno(wb, ExcelBrand.font(wb, 10, false, ExcelBrand.ON_INK), ExcelBrand.INK);

            DataFormat formatos = wb.createDataFormat();
            XSSFCellStyle etiquetaTotal = wb.createCellStyle();
            etiquetaTotal.setFont(negrita);
            etiquetaTotal.setAlignment(HorizontalAlignment.RIGHT);
            etiquetaTotal.setVerticalAlignment(VerticalAlignment.CENTER);
            etiquetaTotal.setBorderTop(BorderStyle.MEDIUM);
            etiquetaTotal.setTopBorderColor(ExcelBrand.color(ExcelBrand.ORANGE));
            etiquetaTotal.setFillForegroundColor(ExcelBrand.color(ExcelBrand.ORANGE_SOFT));
            etiquetaTotal.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            totalEtiqueta = etiquetaTotal;
            XSSFCellStyle monedaTotal = wb.createCellStyle();
            monedaTotal.cloneStyleFrom(etiquetaTotal);
            monedaTotal.setDataFormat(formatos.getFormat(Formato.MONEDA.patron));
            totalMoneda = monedaTotal;

            for (Formato formato : Formato.values()) {
                CellStyle[] filas = new CellStyle[2];
                for (int banda = 0; banda < filas.length; banda++) {
                    XSSFCellStyle estilo = wb.createCellStyle();
                    estilo.setFont(fuente);
                    estilo.setDataFormat(formatos.getFormat(formato.patron));
                    estilo.setFillForegroundColor(ExcelBrand.color(banda == 0 ? ExcelBrand.WHITE : ExcelBrand.BAND));
                    estilo.setFillPattern(FillPatternType.SOLID_FOREGROUND);
                    estilo.setVerticalAlignment(VerticalAlignment.CENTER);
                    estilo.setAlignment(formato == Formato.MONEDA || formato == Formato.ENTERO
                            ? HorizontalAlignment.RIGHT : HorizontalAlignment.LEFT);
                    estilo.setIndention((short) 1);
                    estilo.setBorderBottom(BorderStyle.THIN);
                    estilo.setBottomBorderColor(ExcelBrand.color(ExcelBrand.LINE));
                    estilo.setWrapText(formato == Formato.TEXTO);
                    filas[banda] = estilo;
                }
                cuerpo.put(formato, filas);
            }
        }

        private static XSSFCellStyle relleno(XSSFWorkbook wb, XSSFFont fuente, String fondo) {
            XSSFCellStyle estilo = wb.createCellStyle();
            estilo.setFont(fuente);
            estilo.setFillForegroundColor(ExcelBrand.color(fondo));
            estilo.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            estilo.setVerticalAlignment(VerticalAlignment.CENTER);
            estilo.setAlignment(HorizontalAlignment.LEFT);
            estilo.setIndention((short) 1);
            return estilo;
        }

        /** Los mismos colores que las etiquetas de estado en pantalla. */
        private CellStyle tono(Tone tono) {
            return tonos.computeIfAbsent(tono, ignored -> {
                XSSFCellStyle estilo = relleno(libro, ExcelBrand.font(libro, 10, true, tono.text), tono.fill);
                estilo.setVerticalAlignment(VerticalAlignment.CENTER);
                estilo.setWrapText(true);
                estilo.setBorderBottom(BorderStyle.THIN);
                estilo.setBottomBorderColor(ExcelBrand.color(ExcelBrand.LINE));
                return estilo;
            });
        }

        /** Importe de un cobro anulado: tachado, para que no se confunda con uno válido. */
        private CellStyle monedaAnulada(int fila) {
            int banda = (fila - PRIMERA_FILA_DATOS) % 2;
            if (anulada[banda] == null) {
                if (tachada == null) {
                    tachada = ExcelBrand.font(libro, 11, false, ExcelBrand.MUTED);
                    tachada.setStrikeout(true);
                }
                XSSFCellStyle estilo = libro.createCellStyle();
                estilo.cloneStyleFrom(cuerpo.get(Formato.MONEDA)[banda]);
                estilo.setFont(tachada);
                anulada[banda] = estilo;
            }
            return anulada[banda];
        }

        private CellStyle celda(Formato formato, int fila) {
            return cuerpo.get(formato)[(fila - PRIMERA_FILA_DATOS) % 2];
        }

        /** Igual que {@link #celda} pero con quotePrefix, para texto que Excel podría leer como fórmula. */
        private CellStyle celdaProtegida(Formato formato, int fila) {
            int banda = (fila - PRIMERA_FILA_DATOS) % 2;
            CellStyle[] variantes = cuerpoProtegido.computeIfAbsent(formato, ignored -> new CellStyle[2]);
            if (variantes[banda] == null) {
                XSSFCellStyle estilo = libro.createCellStyle();
                estilo.cloneStyleFrom(cuerpo.get(formato)[banda]);
                estilo.setQuotePrefixed(true);
                variantes[banda] = estilo;
            }
            return variantes[banda];
        }
    }

    /** Pone el filtro sobre encabezado + datos y los anchos de columna. */
    private void terminarHoja(Sheet hoja, int ultimaFilaDatos, Columna... columnas) {
        hoja.setAutoFilter(new CellRangeAddress(FILA_ENCABEZADO, ultimaFilaDatos, 0, columnas.length - 1));
        for (int i = 0; i < columnas.length; i++) {
            hoja.setColumnWidth(i, columnas[i].ancho() * 256);
        }
    }

    /** Va apenas se completa la fila: una fila que ya pasó al archivo temporal no se puede volver a tocar. */
    private void estilizarFila(Row row, Estilos estilos, Columna... columnas) {
        int lineas = 1;
        for (int i = 0; i < columnas.length; i++) {
            Cell cell = row.getCell(i, Row.MissingCellPolicy.CREATE_NULL_AS_BLANK);
            if (cell.getCellType() == CellType.STRING && empiezaComoFormula(cell.getStringCellValue())) {
                cell.setCellStyle(estilos.celdaProtegida(columnas[i].formato(), row.getRowNum()));
            } else {
                cell.setCellStyle(estilos.celda(columnas[i].formato(), row.getRowNum()));
            }
            if (cell.getCellType() == CellType.STRING) {
                lineas = Math.max(lineas, ExcelBrand.lines(cell.getStringCellValue(), columnas[i].ancho()));
            }
        }
        // POI no calcula el alto de texto envuelto. Se reserva aire y se respeta
        // el máximo de Excel; el valor completo sigue disponible en la celda.
        row.setHeightInPoints(Math.min(409, Math.max(24, lineas * 15 + 8)));
    }

    /**
     * Prefijos que las planillas interpretan como fórmula (inyección CSV/fórmulas) si el usuario edita la celda:
     * el primer carácter que no es espacio, o un tabulador / retorno al inicio.
     */
    private static boolean empiezaComoFormula(String valor) {
        if (valor == null || valor.isEmpty()) return false;
        if (valor.charAt(0) == '\t' || valor.charAt(0) == '\r') return true;
        String sinEspacios = valor.stripLeading();
        if (sinEspacios.isEmpty()) return false;
        char inicial = sinEspacios.charAt(0);
        return inicial == '=' || inicial == '+' || inicial == '-' || inicial == '@';
    }

    private void texto(Row fila, int col, String valor) {
        if (valor != null && !valor.isBlank()) {
            fila.createCell(col).setCellValue(valor);
        }
    }

    private void numero(Row fila, int col, Number valor) {
        if (valor != null) {
            fila.createCell(col).setCellValue(valor.doubleValue());
        }
    }

    private String numeroOrden(Reparacion rep) {
        return rep.getNumeroOrden() != null ? rep.getNumeroOrden() : "#" + rep.getId();
    }

    private void fecha(Row fila, int col, LocalDate valor) {
        if (valor != null) {
            fila.createCell(col).setCellValue(valor);
        }
    }

    private void fechaHora(Row fila, int col, LocalDateTime valor) {
        if (valor != null) {
            fila.createCell(col).setCellValue(valor);
        }
    }
}
