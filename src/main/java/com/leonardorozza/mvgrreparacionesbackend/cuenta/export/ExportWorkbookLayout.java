package com.leonardorozza.mvgrreparacionesbackend.cuenta.export;

import com.leonardorozza.mvgrreparacionesbackend.cuenta.export.ExcelBrand.Tone;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoPresupuesto;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What each sheet of the exported workbook shows. Every exported field is either a column or listed as hidden
 * with the sheet, so adding one to {@link ExportBusinessCatalog} without deciding here breaks a test.
 */
final class ExportWorkbookLayout {
    enum Kind {
        TEXT(28), LONG_TEXT(44), INTEGER(14), AMOUNT(18), DOLLARS(16), DECIMAL(16), YES_NO(15), DATE(20), VOIDED(14);

        final int width;

        final boolean numeric;

        Kind(int width) {
            this.width = width;
            this.numeric = Set.of("INTEGER", "AMOUNT", "DOLLARS", "DECIMAL").contains(name());
        }
    }

    /** What an ID points to, so the sheet can show a name instead of a number. */
    enum Reference { CUSTOMER, DEVICE, DEVICE_CUSTOMER, ORDER, ORDER_CUSTOMER, QUOTE_ORDER, SALE, USER, ITEM, PHOTO_FILE }

    /** Order and names of the sections in the contents; the colour marks the tabs. */
    enum Group {
        WORK("Órdenes y clientes", ExcelBrand.ORANGE), MONEY("Cobros y stock", ExcelBrand.INK), ACCOUNT("Taller y cuenta", "A3A29C");

        final String title;
        final String colour;

        Group(String title, String colour) {
            this.title = title;
            this.colour = colour;
        }
    }

    /** {@code technical}: internal numbers, kept but shown in grey. */
    record Column(String field, String heading, Kind kind, Reference reference, Map<String, String> labels,
                  Map<String, Tone> tones, boolean technical) {
        /** Shown as a coloured label. */
        boolean label() { return kind == Kind.VOIDED || !tones.isEmpty(); }
    }

    /** {@code hidden}: exported fields left out on purpose because they repeat what the sheet or the manifest already says. */
    record Sheet(Group group, String category, String title, String contents, Set<String> hidden, List<Column> columns) { }

    private static final Map<String, String> QUOTE_TYPE = Map.of("ORIGINAL", "Original", "ADICIONAL", "Adicional");
    private static final Map<String, String> QUOTE_STATE = Map.of("PENDIENTE", "Pendiente", "APROBADO", "Aprobado", "RECHAZADO", "Rechazado");
    private static final Map<String, String> ORDER_STATE = Arrays.stream(EstadoReparacion.values())
            .collect(Collectors.toUnmodifiableMap(Enum::name, EstadoReparacion::etiqueta));
    private static final Map<String, Tone> ORDER_TONE = Arrays.stream(EstadoReparacion.values())
            .collect(Collectors.toUnmodifiableMap(Enum::name, Tone::of));
    private static final Map<String, Tone> QUOTE_TONE = Arrays.stream(EstadoPresupuesto.values())
            .collect(Collectors.toUnmodifiableMap(Enum::name, Tone::of));
    private static final Map<String, String> MOMENT = Map.of("INGRESO", "Ingreso", "POST_REPARACION", "Después de reparar");

    static final List<Sheet> SHEETS = List.of(
            sheet(Group.WORK, "reparaciones", "Reparaciones", "Órdenes con su equipo, estado, precios, fechas y garantía", Set.of("taller_id"),
                    reference("id", "N° de orden", Reference.ORDER), date("fecha_ingreso", "Ingreso"),
                    reference("equipo_id", "Cliente", Reference.DEVICE_CUSTOMER), reference("equipo_id", "Equipo", Reference.DEVICE),
                    state("estado", "Estado", ORDER_STATE, ORDER_TONE), longText("descripcion_problema", "Problema"),
                    reference("tecnico_id", "Técnico", Reference.USER), amount("precio_estimado", "Precio estimado"),
                    amount("precio_final", "Precio final"), date("fecha_estimada_entrega", "Entrega estimada"),
                    date("fecha_entrega", "Entregada"), date("estado_desde", "En este estado desde"),
                    longText("accesorios", "Accesorios"), longText("condiciones_ingreso", "Condiciones de ingreso"),
                    longText("observaciones", "Observaciones"), yesNo("mojado", "Mojado"), yesNo("trabajo_en_placa", "Trabajo en placa"),
                    yesNo("no_testeable_al_ingreso", "No se pudo probar al ingresar"), yesNo("tiene_bloqueo_pantalla", "Tiene bloqueo de pantalla"),
                    labeled("tiene_cuenta_vinculada", "Cuenta vinculada",
                            Map.of("NINGUNA", "Ninguna", "ICLOUD", "iCloud", "GOOGLE", "Google", "OTRA", "Otra")),
                    yesNo("cliente_conoce_credenciales", "El cliente conoce sus claves"),
                    date("fecha_conformidad_entrega", "Conformidad de entrega"), integer("garantia_dias", "Garantía (días)"),
                    date("garantia_inicio", "Inicio de garantía"), date("garantia_fin", "Fin de garantía"),
                    longText("garantia_condiciones", "Condiciones de garantía"), yesNo("es_garantia", "Reclamo en garantía"),
                    reference("reparacion_origen_id", "Orden original", Reference.ORDER), date("created_at", "Creada"),
                    date("updated_at", "Modificada"), technicalText("numero_orden", "Número asignado"), technical("id", "ID"),
                    technical("equipo_id", "ID equipo"), technical("tecnico_id", "ID técnico"), technical("reparacion_origen_id", "ID orden original")),
            sheet(Group.WORK, "clientes", "Clientes", "Nombre y datos de contacto de cada cliente", Set.of("taller_id"),
                    text("nombre", "Nombre"), text("apellido", "Apellido"), text("telefono", "Teléfono"), text("email", "Email"),
                    longText("direccion", "Dirección"), technical("id", "ID")),
            sheet(Group.WORK, "equipos", "Equipos", "Equipos de cada cliente", Set.of("taller_id"),
                    labeled("tipo", "Tipo", Map.of("CELULAR", "Celular", "TABLET", "Tablet", "JOYSTICK", "Joystick", "NOTEBOOK", "Notebook",
                            "CONSOLA", "Consola", "PC_ESCRITORIO", "PC de escritorio", "MONITOR", "Monitor", "TV", "TV", "OTRO", "Otro")),
                    text("marca", "Marca"), text("modelo", "Modelo"), reference("cliente_id", "Cliente", Reference.CUSTOMER),
                    text("imei", "Serie / IMEI"), text("color", "Color"), longText("descripcion", "Descripción"),
                    technical("id", "ID"), technical("cliente_id", "ID cliente")),
            sheet(Group.WORK, "presupuestos", "Presupuestos", "Presupuestos de cada orden y su respuesta", Set.of("taller_id"),
                    reference("reparacion_id", "Orden", Reference.ORDER), reference("reparacion_id", "Cliente", Reference.ORDER_CUSTOMER),
                    labeled("tipo", "Tipo", QUOTE_TYPE), state("estado", "Estado", QUOTE_STATE, QUOTE_TONE), amount("total", "Total"),
                    integer("validez_dias", "Validez (días)"), date("valido_hasta", "Válido hasta"), date("fecha_respuesta", "Respondido"),
                    longText("observaciones", "Observaciones"), date("created_at", "Creado"), date("updated_at", "Modificado"),
                    technical("id", "ID"), technical("reparacion_id", "ID orden")),
            sheet(Group.WORK, "presupuesto_items", "Ítems de presupuestos", "Detalle de cada presupuesto", Set.of(),
                    reference("presupuesto_id", "Orden", Reference.QUOTE_ORDER), longText("descripcion", "Descripción"),
                    labeled("tipo_item", "Tipo", Map.of("MANO_DE_OBRA", "Mano de obra", "REPUESTO", "Repuesto",
                            "SIN_DESGLOSE", "Sin desglose")),
                    labeled("calidad", "Calidad", Map.of("ORIGINAL", "Original", "ALTERNATIVO", "Alternativo",
                            "USADO_REACONDICIONADO", "Usado o reacondicionado")),
                    integer("cantidad", "Cantidad"), amount("precio_unitario", "Precio unitario"), technical("presupuesto_id", "ID presupuesto")),
            sheet(Group.WORK, "reparacion_avisos", "Avisos a clientes", "Avisos registrados en cada orden", Set.of("taller_id"),
                    reference("reparacion_id", "Orden", Reference.ORDER), reference("reparacion_id", "Cliente", Reference.ORDER_CUSTOMER),
                    state("estado", "Estado avisado", ORDER_STATE, ORDER_TONE),
                    labeled("canal", "Canal", Map.of("WHATSAPP", "WhatsApp", "MANUAL", "Manual", "EMAIL", "Email")),
                    text("usuario_nombre", "Registrado por"), date("created_at", "Fecha"), technical("id", "ID"),
                    technical("reparacion_id", "ID orden"), technical("usuario_id", "ID usuario")),
            // Size, type and hash of each included image are in the manifest; archivo_estado is what the file column says.
            sheet(Group.WORK, "fotos_privadas", "Fotos", "Fotos de las órdenes y su archivo en el ZIP",
                    Set.of("taller_id", "reparacion_id", "mime_type", "bytes", "sha256", "archivo_estado"),
                    reference("reparacion_original_id", "Orden", Reference.ORDER), reference("reparacion_original_id", "Cliente", Reference.ORDER_CUSTOMER),
                    labeled("momento", "Momento", MOMENT), reference("id", "Archivo en el ZIP", Reference.PHOTO_FILE),
                    text("nombre", "Nombre original"), reference("user_id", "Subida por", Reference.USER),
                    labeled("estado", "Estado", Map.of("AUTORIZADA", "Sin subir", "SUBIDA", "Sin confirmar", "ASOCIADA", "Guardada",
                            "EXPIRADA", "Vencida", "FALLIDA", "Falló la subida", "LIMPIEZA_PENDIENTE", "En eliminación", "ELIMINADA", "Eliminada")),
                    date("confirmado_en", "Confirmada el"), date("asociada_en", "Asociada el"), date("expira_en", "Vencimiento de la subida"),
                    date("retener_hasta", "Se conserva hasta"), technicalText("id", "ID"), technical("reparacion_original_id", "ID orden"),
                    technical("user_id", "ID usuario")),
            sheet(Group.MONEY, "cobros", "Cobros", "Cobros registrados, incluidos los anulados", Set.of("taller_id"),
                    date("created_at", "Fecha"), reference("reparacion_id", "Orden", Reference.ORDER),
                    reference("venta_id", "Venta", Reference.SALE), reference("reparacion_id", "Cliente", Reference.ORDER_CUSTOMER), amount("monto", "Monto"),
                    // The date that voids a payment is easy to miss at the end of the row.
                    column("anulado_at", "Estado", Kind.VOIDED),
                    labeled("metodo", "Método", Map.of("EFECTIVO", "Efectivo", "TRANSFERENCIA", "Transferencia", "TARJETA", "Tarjeta",
                            "MERCADOPAGO", "Mercado Pago", "OTRO", "Otro")),
                    text("referencia", "Referencia"), longText("observaciones", "Observaciones"), text("registrado_por_nombre", "Registrado por"), date("anulado_at", "Anulado el"),
                    reference("anulado_por_id", "Anulado por", Reference.USER), longText("motivo_anulacion", "Motivo de anulación"),
                    technical("id", "ID"), technical("reparacion_id", "ID orden"), technical("venta_id", "ID venta"),
                    technical("anulado_por_id", "ID de quien anuló")),
            sheet(Group.MONEY, "ventas", "Ventas", "Ventas de mostrador, incluidas las anuladas", Set.of("taller_id"),
                    integer("numero", "N° de venta"), date("created_at", "Fecha"), amount("total", "Total"),
                    column("anulada_at", "Estado", Kind.VOIDED), text("vendedor_nombre", "Vendió"), date("anulada_at", "Anulada el"),
                    text("anulada_por_nombre", "Anulada por"), longText("motivo_anulacion", "Motivo de anulación"),
                    yesNo("stock_devuelto", "Volvió al stock"), technical("id", "ID")),
            sheet(Group.MONEY, "venta_items", "Productos vendidos", "Detalle de cada venta, con el precio y el costo de ese día", Set.of(),
                    reference("venta_id", "Venta", Reference.SALE), text("nombre", "Producto"), integer("cantidad", "Cantidad"),
                    amount("precio", "Precio unitario"), amount("costo", "Costo unitario"),
                    reference("articulo_id", "Artículo de inventario", Reference.ITEM), technical("venta_id", "ID venta"),
                    technical("articulo_id", "ID artículo")),
            sheet(Group.MONEY, "salidas", "Salidas", "Gastos, compras y retiros, incluidos los anulados", Set.of("taller_id"),
                    date("fecha", "Fecha"), labeled("categoria", "Categoría", Map.of("MERCADERIA", "Mercadería y repuestos", "ENVIOS", "Envíos",
                            "SERVICIOS", "Alquiler, servicios e impuestos", "SUELDOS", "Sueldos y adelantos", "RETIRO", "Retiro del titular",
                            "OTRO", "Otro gasto")),
                    amount("monto", "Monto"), column("anulada_at", "Estado", Kind.VOIDED),
                    labeled("metodo", "Método", Map.of("EFECTIVO", "Efectivo", "TRANSFERENCIA", "Transferencia", "TARJETA", "Tarjeta",
                            "MERCADOPAGO", "Mercado Pago", "OTRO", "Otro")),
                    longText("detalle", "Detalle"), text("registrada_por_nombre", "Registrada por"), date("created_at", "Registrada el"),
                    date("anulada_at", "Anulada el"), text("anulada_por_nombre", "Anulada por"),
                    longText("motivo_anulacion", "Motivo de anulación"), technical("id", "ID")),
            sheet(Group.MONEY, "arqueos", "Cierres de caja", "Efectivo contado y comparado con lo registrado, incluidos los anulados",
                    Set.of("taller_id"),
                    date("hasta", "Fecha"), labeled("tipo", "Tipo", Map.of("INICIO", "Inicio", "CIERRE", "Cierre")),
                    column("anulado_at", "Estado", Kind.VOIDED), date("desde", "Desde"), amount("inicial", "Había"),
                    amount("cobros", "Cobros en efectivo"), amount("salidas", "Salidas en efectivo"),
                    amount("anulaciones", "Anulaciones de antes"), amount("esperado", "Tendría que haber"), amount("contado", "Contado"),
                    amount("diferencia", "Diferencia"), amount("dejado", "Quedó en la caja"), longText("nota", "Nota"),
                    text("registrado_por_nombre", "Cerrada por"), date("anulado_at", "Anulado el"),
                    text("anulado_por_nombre", "Anulado por"), longText("motivo_anulacion", "Motivo de anulación"), technical("id", "ID")),
            sheet(Group.MONEY, "repuestos", "Repuestos", "Repuestos cargados, con su precio, costo y orden", Set.of("taller_id"),
                    text("nombre", "Nombre"), longText("descripcion", "Descripción"), integer("cantidad", "Cantidad"),
                    amount("precio", "Precio"), amount("costo", "Costo"), reference("reparacion_id", "Orden", Reference.ORDER),
                    reference("articulo_id", "Artículo de inventario", Reference.ITEM), technical("id", "ID"),
                    technical("reparacion_id", "ID orden"), technical("articulo_id", "ID artículo")),
            sheet(Group.MONEY, "articulos", "Inventario", "Artículos, stock, precios y costos", Set.of("taller_id"),
                    text("nombre", "Nombre"), text("sku", "SKU"), text("categoria", "Categoría"), longText("descripcion", "Descripción"), integer("stock", "Stock"),
                    integer("stock_minimo", "Stock mínimo"), amount("precio", "Precio"), amount("costo", "Costo"),
                    column("costo_usd", "Costo (US$)", Kind.DOLLARS), yesNo("activo", "Activo"), date("created_at", "Creado"),
                    date("updated_at", "Modificado"), technical("id", "ID")),
            sheet(Group.ACCOUNT, "talleres", "Taller", "Datos del taller y de cobro", Set.of(),
                    text("nombre", "Nombre"), text("email_contacto", "Email de contacto"), text("telefono", "Teléfono"),
                    yesNo("activo", "Activo"), text("alias_cobro", "Alias de cobro"), text("titular_cobro", "Titular de cobro"),
                    text("entidad_cobro", "Banco o billetera"), yesNo("mostrar_en_resumen", "Cobro visible en el resumen"),
                    amount("dolar_propio", "Dólar propio"), date("dolar_propio_fecha", "Fecha del dólar propio"),
                    column("recargo", "Recargo (%)", Kind.DECIMAL), integer("secuencia_orden", "Último número de orden"),
                    integer("anio_secuencia_orden", "Año de la numeración"), date("created_at", "Creado"),
                    date("updated_at", "Modificado"), technical("id", "ID")),
            sheet(Group.ACCOUNT, "users", "Usuarios", "Titular y empleados del taller", Set.of("taller_id"),
                    text("username", "Usuario"), text("email", "Email"),
                    labeled("role", "Rol", Map.of("ADMIN", "Administrador", "USER", "Empleado")),
                    yesNo("active", "Activo"), yesNo("email_verificado", "Email verificado"), technical("id", "ID")),
            sheet(Group.ACCOUNT, "suscripciones", "Suscripción", "Plan del taller en OrdenFix", Set.of("taller_id"),
                    labeled("plan", "Plan", Map.of("FREE", "Gratis", "PRO", "PRO")),
                    labeled("estado", "Estado", Map.of("TRIAL", "Prueba", "ACTIVA", "Activa", "VENCIDA", "Vencida", "CANCELADA", "Cancelada")),
                    date("fecha_inicio", "Inicio"), date("fecha_fin_trial", "Fin de la prueba"), date("proximo_cobro", "Próximo cobro"),
                    text("consumo_mes", "Mes de consumo"), integer("reparaciones_mes", "Reparaciones del mes"),
                    text("mp_status", "Estado en Mercado Pago"), date("mp_next_payment_at", "Próximo cobro en Mercado Pago"),
                    text("mp_preapproval_id", "Suscripción en Mercado Pago"), date("created_at", "Creada"),
                    date("updated_at", "Modificada"), technical("id", "ID")),
            sheet(Group.ACCOUNT, "subscription_payments", "Pagos de suscripción", "Pagos del taller a OrdenFix", Set.of(),
                    date("debit_at", "Débito"), column("amount", "Importe", Kind.DECIMAL), text("currency", "Moneda"),
                    text("payment_status", "Estado del pago"), text("invoice_status", "Estado de la cuota"), text("status_detail", "Detalle"),
                    text("provider", "Procesador"), text("external_payment_id", "Pago en el procesador"),
                    text("external_authorized_payment_id", "Cuota en el procesador"), date("provider_created_at", "Creado en el procesador"),
                    date("provider_modified_at", "Modificado en el procesador"), date("created_at", "Registrado"),
                    date("updated_at", "Modificado"), technical("id", "ID"), technical("suscripcion_id", "ID suscripción")),
            sheet(Group.ACCOUNT, "aceptaciones_propias", "Aceptaciones legales", "Documentos legales que aceptaste", Set.of(),
                    longText("titulo", "Documento"), text("version", "Versión"), text("tipo", "Tipo"), date("aceptado_en", "Aceptado el"),
                    text("contexto", "Momento"), technicalText("sha256", "Huella del documento"), technical("id", "ID"),
                    technical("documento_id", "ID documento")),
            sheet(Group.ACCOUNT, "fotos_legacy", "Fotos anteriores", "Fotos de un sistema anterior: solo su referencia", Set.of("url_excluida"),
                    reference("reparacion_id", "Orden", Reference.ORDER), labeled("momento", "Momento", MOMENT),
                    labeled("motivo_exclusion", "Por qué no está la imagen", Map.of("ORIGEN_NO_ACREDITADO", "Origen no acreditado")),
                    technical("reparacion_id", "ID orden"))
    );

    /** The QR travels as an image; its only data are the file path and hash, both in the manifest. */
    static final Set<String> CATEGORIES_WITHOUT_SHEET = Set.of("qr_cobro");

    private ExportWorkbookLayout() { }

    static Set<String> coveredFields(String category) {
        return SHEETS.stream().filter(sheet -> sheet.category().equals(category))
                .flatMap(sheet -> Stream.concat(sheet.columns().stream().map(Column::field), sheet.hidden().stream()))
                .collect(Collectors.toUnmodifiableSet());
    }

    private static Sheet sheet(Group group, String category, String title, String contents, Set<String> hidden, Column... columns) {
        return new Sheet(group, category, title, contents, hidden, List.of(columns));
    }
    private static Column column(String field, String heading, Kind kind) { return new Column(field, heading, kind, null, Map.of(), Map.of(), false); }
    private static Column text(String field, String heading) { return column(field, heading, Kind.TEXT); }
    private static Column longText(String field, String heading) { return column(field, heading, Kind.LONG_TEXT); }
    private static Column integer(String field, String heading) { return column(field, heading, Kind.INTEGER); }
    private static Column amount(String field, String heading) { return column(field, heading, Kind.AMOUNT); }
    private static Column yesNo(String field, String heading) { return column(field, heading, Kind.YES_NO); }
    /** A day or a moment: the value itself says which. */
    private static Column date(String field, String heading) { return column(field, heading, Kind.DATE); }
    private static Column labeled(String field, String heading, Map<String, String> labels) {
        return new Column(field, heading, Kind.TEXT, null, labels, Map.of(), false);
    }
    private static Column state(String field, String heading, Map<String, String> labels, Map<String, Tone> tones) {
        return new Column(field, heading, Kind.TEXT, null, labels, tones, false);
    }
    private static Column technical(String field, String heading) {
        return new Column(field, heading, Kind.INTEGER, null, Map.of(), Map.of(), true);
    }
    private static Column technicalText(String field, String heading) {
        return new Column(field, heading, Kind.LONG_TEXT, null, Map.of(), Map.of(), true);
    }
    private static Column reference(String field, String heading, Reference reference) {
        return new Column(field, heading, Kind.TEXT, reference, Map.of(), Map.of(), false);
    }
}
