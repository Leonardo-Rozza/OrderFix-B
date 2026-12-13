package com.leonardorozza.mvgrreparacionesbackend.reparaciones.http;

/**
 * Link de WhatsApp (wa.me) listo para que el taller avise al cliente.
 * El front puede abrir {@code url} en una pestaña nueva.
 */
public record WhatsappLinkResponse(
        String url,
        String telefono,
        String mensaje,
        String linkSeguimiento
) {
}
