package com.leonardorozza.mvgrreparacionesbackend.service.email;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Fails startup when mail is enabled but {@code mail.from} (env {@code MAIL_FROM}) is not one
 * valid mailbox, instead of failing on every send. The offending value is never printed.
 */
@Component
public final class MailFromValidator {
    MailFromValidator(@Value("${mail.enabled:false}") boolean mailEnabled,
                      @Value("${mail.from:}") String from) {
        requireValid(mailEnabled, from);
    }

    static void requireValid(boolean mailEnabled, String from) {
        if (mailEnabled && !ResendEmailClient.isValidMailbox(from)) {
            throw new IllegalStateException("MAIL_FROM (mail.from) es inválido: debe ser un único remitente, "
                    + "sin comillas, formato: Nombre <email@dominio>.");
        }
    }
}
