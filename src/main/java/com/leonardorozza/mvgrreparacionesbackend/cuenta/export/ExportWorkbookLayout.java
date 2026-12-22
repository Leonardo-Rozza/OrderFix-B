package com.leonardorozza.mvgrreparacionesbackend.cuenta.export;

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
        TEXT(24), LONG_TEXT(44), INTEGER(13), AMOUNT(16), YES_NO(13), DATE(18);

        final int width;

        Kind(int width) { this.width = width; }
    }

    /** What an ID points to, so the sheet can show a name instead of a number. */
    enum Reference { CUSTOMER, DEVICE, DEVICE_CUSTOMER, ORDER, ORDER_CUSTOMER, QUOTE_ORDER, USER, ITEM, PHOTO_FILE }

    record Column(String field, String heading, Kind kind, Reference reference, Map<String, String> labels) { }

    /** {@code hidden}: exported fields left out on purpose because they repeat what the sheet or the manifest already says. */
    record Sheet(String category, String title, String contents, Set<String> hidden, List<Column> columns) { }

    private static final Map<String, String> QUOTE_TYPE = Map.of("ORIGINAL", "Original", "ADICIONAL", "Adicional");
    private static final Map<String, String> QUOTE_STATE = Map.of("PENDIENTE", "Pendiente", "APROBADO", "Aprobado", "RECHAZADO", "Rechazado");
    private static final Map<String, String> ORDER_STATE = Arrays.stream(EstadoReparacion.values())
            .collect(Collectors.toUnmodifiableMap(Enum::name, EstadoReparacion::etiqueta));
    private static final Map<String, String> MOMENT = Map.of("INGRESO", "Ingreso", "POST_REPARACION", "Después de reparar");

    static final List<Sheet> SHEETS = List.of(
            sheet("talleres", "Taller", "Datos del taller y de cobro", Set.of(),
                    text("nombre", "Nombre"), text("email_contacto", "Email de contacto"), text("telefono", "Teléfono"),
                    yesNo("activo", "Activo"), text("alias_cobro", "Alias de cobro"), text("titular_cobro", "Titular de cobro"),
                    text("entidad_cobro", "Banco o billetera"), yesNo("mostrar_en_resumen", "Cobro visible en el resumen"),
                    amount("dolar_propio", "Dólar propio"), date("dolar_propio_fecha", "Fecha del dólar propio"),
                    amount("recargo", "Recargo (%)"), integer("secuencia_orden", "Último número de orden"),
                    integer("anio_secuencia_orden", "Año de la numeración"), date("created_at", "Creado"),
                    date("updated_at", "Modificado"), integer("id", "ID")),
            sheet("users", "Usuarios", "Titular y empleados del taller", Set.of("taller_id"),
                    text("username", "Usuario"), text("email", "Email"),
                    labeled("role", "Rol", Map.of("ADMIN", "Administrador", "USER", "Empleado")),
                    yesNo("active", "Activo"), yesNo("email_verificado", "Email verificado"), integer("id", "ID")),
            sheet("clientes", "Clientes", "Nombre y datos de contacto de cada cliente", Set.of("taller_id"),
                    text("nombre", "Nombre"), text("apellido", "Apellido"), text("telefono", "Teléfono"), text("email", "Email"),
                    longText("direccion", "Dirección"), integer("id", "ID")),
            sheet("equipos", "Equipos", "Equipos de cada cliente", Set.of("taller_id"),
                    labeled("tipo", "Tipo", Map.of("CELULAR", "Celular", "TABLET", "Tablet", "JOYSTICK", "Joystick", "NOTEBOOK", "Notebook",
                            "CONSOLA", "Consola", "PC_ESCRITORIO", "PC de escritorio", "MONITOR", "Monitor", "TV", "TV", "OTRO", "Otro")),
                    text("marca", "Marca"), text("modelo", "Modelo"), reference("cliente_id", "Cliente", Reference.CUSTOMER),
                    text("imei", "Serie / IMEI"), text("color", "Color"), longText("descripcion", "Descripción"),
                    integer("id", "ID"), integer("cliente_id", "ID cliente")),
            sheet("reparaciones", "Reparaciones", "Órdenes con su equipo, estado, precios, fechas y garantía", Set.of("taller_id"),
                    reference("id", "N° de orden", Reference.ORDER), date("fecha_ingreso", "Ingreso"),
                    reference("equipo_id", "Cliente", Reference.DEVICE_CUSTOMER), reference("equipo_id", "Equipo", Reference.DEVICE),
                    labeled("estado", "Estado", ORDER_STATE), longText("descripcion_problema", "Problema"),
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
                    date("updated_at", "Modificada"), text("numero_orden", "Número asignado"), integer("id", "ID"),
                    integer("equipo_id", "ID equipo"), integer("tecnico_id", "ID técnico"), integer("reparacion_origen_id", "ID orden original")),
            sheet("reparacion_avisos", "Avisos a clientes", "Avisos registrados en cada orden", Set.of("taller_id"),
                    reference("reparacion_id", "Orden", Reference.ORDER), reference("reparacion_id", "Cliente", Reference.ORDER_CUSTOMER),
                    labeled("estado", "Estado avisado", ORDER_STATE),
                    labeled("canal", "Canal", Map.of("WHATSAPP", "WhatsApp", "MANUAL", "Manual", "EMAIL", "Email")),
                    text("usuario_nombre", "Registrado por"), date("created_at", "Fecha"), integer("id", "ID"),
                    integer("reparacion_id", "ID orden"), integer("usuario_id", "ID usuario")),
            sheet("repuestos", "Repuestos", "Repuestos cargados, con su precio, costo y orden", Set.of("taller_id"),
                    text("nombre", "Nombre"), longText("descripcion", "Descripción"), integer("cantidad", "Cantidad"),
                    amount("precio", "Precio"), amount("costo", "Costo"), reference("reparacion_id", "Orden", Reference.ORDER),
                    reference("articulo_id", "Artículo de inventario", Reference.ITEM), integer("id", "ID"),
                    integer("reparacion_id", "ID orden"), integer("articulo_id", "ID artículo")),
            sheet("articulos", "Inventario", "Artículos, stock, precios y costos", Set.of("taller_id"),
                    text("nombre", "Nombre"), text("sku", "SKU"), longText("descripcion", "Descripción"), integer("stock", "Stock"),
                    integer("stock_minimo", "Stock mínimo"), amount("precio", "Precio"), amount("costo", "Costo"),
                    amount("costo_usd", "Costo (US$)"), yesNo("activo", "Activo"), date("created_at", "Creado"),
                    date("updated_at", "Modificado"), integer("id", "ID")),
            sheet("presupuestos", "Presupuestos", "Presupuestos de cada orden y su respuesta", Set.of("taller_id"),
                    reference("reparacion_id", "Orden", Reference.ORDER), reference("reparacion_id", "Cliente", Reference.ORDER_CUSTOMER),
                    labeled("tipo", "Tipo", QUOTE_TYPE), labeled("estado", "Estado", QUOTE_STATE), amount("total", "Total"),
                    integer("validez_dias", "Validez (días)"), date("valido_hasta", "Válido hasta"), date("fecha_respuesta", "Respondido"),
                    longText("observaciones", "Observaciones"), date("created_at", "Creado"), date("updated_at", "Modificado"),
                    integer("id", "ID"), integer("reparacion_id", "ID orden")),
            sheet("presupuesto_items", "Ítems de presupuestos", "Detalle de cada presupuesto", Set.of(),
                    reference("presupuesto_id", "Orden", Reference.QUOTE_ORDER), longText("descripcion", "Descripción"),
                    labeled("tipo_item", "Tipo", Map.of("MANO_DE_OBRA", "Mano de obra", "REPUESTO", "Repuesto")),
                    labeled("calidad", "Calidad", Map.of("ORIGINAL", "Original", "ALTERNATIVO", "Alternativo",
                            "USADO_REACONDICIONADO", "Usado o reacondicionado")),
                    integer("cantidad", "Cantidad"), amount("precio_unitario", "Precio unitario"), integer("presupuesto_id", "ID presupuesto")),
            sheet("cobros", "Cobros", "Cobros registrados, incluidos los anulados", Set.of("taller_id"),
                    date("created_at", "Fecha"), reference("reparacion_id", "Orden", Reference.ORDER),
                    reference("reparacion_id", "Cliente", Reference.ORDER_CUSTOMER), amount("monto", "Monto"),
                    labeled("metodo", "Método", Map.of("EFECTIVO", "Efectivo", "TRANSFERENCIA", "Transferencia", "TARJETA", "Tarjeta",
                            "MERCADOPAGO", "Mercado Pago", "OTRO", "Otro")),
                    text("referencia", "Referencia"), longText("observaciones", "Observaciones"), date("anulado_at", "Anulado el"),
                    reference("anulado_por_id", "Anulado por", Reference.USER), longText("motivo_anulacion", "Motivo de anulación"),
                    integer("id", "ID"), integer("reparacion_id", "ID orden"), integer("anulado_por_id", "ID de quien anuló")),
            sheet("suscripciones", "Suscripción", "Plan del taller en OrdenFix", Set.of("taller_id"),
                    labeled("plan", "Plan", Map.of("FREE", "Gratis", "PRO", "PRO")),
                    labeled("estado", "Estado", Map.of("TRIAL", "Prueba", "ACTIVA", "Activa", "VENCIDA", "Vencida", "CANCELADA", "Cancelada")),
                    date("fecha_inicio", "Inicio"), date("fecha_fin_trial", "Fin de la prueba"), date("proximo_cobro", "Próximo cobro"),
                    text("consumo_mes", "Mes de consumo"), integer("reparaciones_mes", "Reparaciones del mes"),
                    text("mp_status", "Estado en Mercado Pago"), date("mp_next_payment_at", "Próximo cobro en Mercado Pago"),
                    text("mp_preapproval_id", "Suscripción en Mercado Pago"), date("created_at", "Creada"),
                    date("updated_at", "Modificada"), integer("id", "ID")),
            sheet("subscription_payments", "Pagos de suscripción", "Pagos del taller a OrdenFix", Set.of(),
                    date("debit_at", "Débito"), amount("amount", "Importe"), text("currency", "Moneda"),
                    text("payment_status", "Estado del pago"), text("invoice_status", "Estado de la cuota"), text("status_detail", "Detalle"),
                    text("provider", "Procesador"), text("external_payment_id", "Pago en el procesador"),
                    text("external_authorized_payment_id", "Cuota en el procesador"), date("provider_created_at", "Creado en el procesador"),
                    date("provider_modified_at", "Modificado en el procesador"), date("created_at", "Registrado"),
                    date("updated_at", "Modificado"), integer("id", "ID"), integer("suscripcion_id", "ID suscripción")),
            // Size, type and hash of each included image are in the manifest; archivo_estado is what the file column says.
            sheet("fotos_privadas", "Fotos", "Fotos de las órdenes y su archivo en el ZIP",
                    Set.of("taller_id", "reparacion_id", "mime_type", "bytes", "sha256", "archivo_estado"),
                    reference("reparacion_original_id", "Orden", Reference.ORDER), reference("reparacion_original_id", "Cliente", Reference.ORDER_CUSTOMER),
                    labeled("momento", "Momento", MOMENT), reference("id", "Archivo en el ZIP", Reference.PHOTO_FILE),
                    text("nombre", "Nombre original"), reference("user_id", "Subida por", Reference.USER),
                    labeled("estado", "Estado", Map.of("AUTORIZADA", "Sin subir", "SUBIDA", "Sin confirmar", "ASOCIADA", "Guardada",
                            "EXPIRADA", "Vencida", "FALLIDA", "Falló la subida", "LIMPIEZA_PENDIENTE", "En eliminación", "ELIMINADA", "Eliminada")),
                    date("confirmado_en", "Confirmada el"), date("asociada_en", "Asociada el"), date("expira_en", "Vencimiento de la subida"),
                    date("retener_hasta", "Se conserva hasta"), text("id", "ID"), integer("reparacion_original_id", "ID orden"),
                    integer("user_id", "ID usuario")),
            sheet("fotos_legacy", "Fotos anteriores", "Fotos de un sistema anterior: solo su referencia", Set.of("url_excluida"),
                    reference("reparacion_id", "Orden", Reference.ORDER), labeled("momento", "Momento", MOMENT),
                    labeled("motivo_exclusion", "Por qué no está la imagen", Map.of("ORIGEN_NO_ACREDITADO", "Origen no acreditado")),
                    integer("reparacion_id", "ID orden")),
            sheet("aceptaciones_propias", "Aceptaciones legales", "Documentos legales que aceptaste", Set.of(),
                    longText("titulo", "Documento"), text("version", "Versión"), text("tipo", "Tipo"), date("aceptado_en", "Aceptado el"),
                    text("contexto", "Momento"), longText("sha256", "Huella del documento"), integer("id", "ID"),
                    integer("documento_id", "ID documento"))
    );

    /** The QR travels as an image; its only data are the file path and hash, both in the manifest. */
    static final Set<String> CATEGORIES_WITHOUT_SHEET = Set.of("qr_cobro");

    private ExportWorkbookLayout() { }

    static Set<String> coveredFields(String category) {
        return SHEETS.stream().filter(sheet -> sheet.category().equals(category))
                .flatMap(sheet -> Stream.concat(sheet.columns().stream().map(Column::field), sheet.hidden().stream()))
                .collect(Collectors.toUnmodifiableSet());
    }

    private static Sheet sheet(String category, String title, String contents, Set<String> hidden, Column... columns) {
        return new Sheet(category, title, contents, hidden, List.of(columns));
    }
    private static Column column(String field, String heading, Kind kind) { return new Column(field, heading, kind, null, Map.of()); }
    private static Column text(String field, String heading) { return column(field, heading, Kind.TEXT); }
    private static Column longText(String field, String heading) { return column(field, heading, Kind.LONG_TEXT); }
    private static Column integer(String field, String heading) { return column(field, heading, Kind.INTEGER); }
    private static Column amount(String field, String heading) { return column(field, heading, Kind.AMOUNT); }
    private static Column yesNo(String field, String heading) { return column(field, heading, Kind.YES_NO); }
    /** A day or a moment: the value itself says which. */
    private static Column date(String field, String heading) { return column(field, heading, Kind.DATE); }
    private static Column labeled(String field, String heading, Map<String, String> labels) {
        return new Column(field, heading, Kind.TEXT, null, labels);
    }
    private static Column reference(String field, String heading, Reference reference) {
        return new Column(field, heading, Kind.TEXT, reference, Map.of());
    }
}
