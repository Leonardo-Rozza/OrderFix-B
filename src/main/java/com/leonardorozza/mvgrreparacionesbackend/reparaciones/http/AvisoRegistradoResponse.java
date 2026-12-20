package com.leonardorozza.mvgrreparacionesbackend.reparaciones.http;

/** The notice just recorded and, for WHATSAPP, the link with the message that speaks about the same state. */
public record AvisoRegistradoResponse(AvisoResponse aviso, WhatsappLinkResponse whatsapp) {
}
