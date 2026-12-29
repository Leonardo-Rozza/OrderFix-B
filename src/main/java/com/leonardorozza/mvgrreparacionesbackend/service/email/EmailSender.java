package com.leonardorozza.mvgrreparacionesbackend.service.email;

/**
 * Envío de emails transaccionales (reset de contraseña, verificación de email).
 * La implementación real usa la API HTTPS de Resend; en tests se reemplaza por una que graba.
 */
public interface EmailSender {

    void enviar(String para, String asunto, String cuerpoHtml);

    /** Existing senders retain their HTML contract; the provider may receive both alternatives. */
    default void enviar(String para, String asunto, String cuerpoTexto, String cuerpoHtml) {
        enviar(para, asunto, cuerpoHtml);
    }
    /** A reserved account send must never reserve again or silently bypass admission. */
    default EmailDeliveryOutcome enviarReservado(EmailDeliveryGuard.Permit permit, String para, String asunto,
                                                 String cuerpoTexto, String cuerpoHtml) {
        throw new UnsupportedOperationException("Reserved email delivery is not implemented");
    }

    /** Same, for the emails a person may answer: the answer goes to {@code responderA} instead of the sender. */
    default EmailDeliveryOutcome enviarReservado(EmailDeliveryGuard.Permit permit, String para, String asunto,
                                                 String cuerpoTexto, String cuerpoHtml, String responderA) {
        throw new UnsupportedOperationException("Reserved email delivery with a reply address is not implemented");
    }
}
