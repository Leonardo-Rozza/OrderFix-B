package com.leonardorozza.mvgrreparacionesbackend.service.email;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Objects;

/** Best-effort HTTPS with shared admission and no sensitive provider details in logs. */
@Service
@Slf4j
public class ResendEmailSender implements EmailSender {
    private final ObjectProvider<ResendEmailClient> clientProvider;
    private final boolean enabled;
    private final String from;
    private final EmailDeliveryGuard guard;

    public ResendEmailSender(ObjectProvider<ResendEmailClient> clientProvider,
                           @Value("${mail.enabled:false}") boolean enabled,
                           @Value("${mail.from:}") String from, EmailDeliveryGuard guard) {
        this.clientProvider = Objects.requireNonNull(clientProvider);
        this.enabled = enabled;
        this.from = from;
        this.guard = Objects.requireNonNull(guard);
    }

    @Override
    public void enviar(String para, String asunto, String cuerpoHtml) {
        enviarDirecto(para, asunto, null, cuerpoHtml);
    }

    @Override
    public void enviar(String para, String asunto, String cuerpoTexto, String cuerpoHtml) {
        enviarDirecto(para, asunto, cuerpoTexto, cuerpoHtml);
    }

    /** The account issuer already reserved before replacing its previous token. */
    @Override
    public EmailDeliveryOutcome enviarReservado(EmailDeliveryGuard.Permit permit, String para, String asunto,
                                                String cuerpoTexto, String cuerpoHtml) {
        return enviarReservado(permit, para, asunto, cuerpoTexto, cuerpoHtml, null);
    }

    @Override
    public EmailDeliveryOutcome enviarReservado(EmailDeliveryGuard.Permit permit, String para, String asunto,
                                                String cuerpoTexto, String cuerpoHtml, String responderA) {
        if (!enabled) return disabled();
        return enviarMensaje(permit, para, asunto, cuerpoTexto, cuerpoHtml, responderA);
    }

    private EmailDeliveryOutcome enviarDirecto(String para, String asunto, String cuerpoTexto,
                                               String cuerpoHtml) {
        if (!enabled) return disabled();
        final EmailDeliveryGuard.Admission admission;
        try { admission = guard.reserve(para, EmailDeliveryGuard.Channel.ACCOUNT); }
        catch (RuntimeException unavailable) { return finish(EmailDeliveryOutcome.UNAVAILABLE); }
        if (admission == null || !admission.admitted()) return finish(denial(admission));
        return enviarMensaje(admission.permit(), para, asunto, cuerpoTexto, cuerpoHtml, null);
    }

    private EmailDeliveryOutcome enviarMensaje(EmailDeliveryGuard.Permit permit, String para, String asunto,
                                               String cuerpoTexto, String cuerpoHtml, String responderA) {
        ResendEmailClient client;
        ResendEmailClient.Prepared prepared;
        try {
            client = clientProvider.getIfAvailable();
            if (client == null) {
                log.warn("Email transaccional omitido: HTTPS no configurado.");
                return finish(EmailDeliveryOutcome.PRE_SEND_FAILURE);
            }
            prepared = client.prepare(new ResendEmailClient.Message(from, para, asunto, cuerpoTexto, cuerpoHtml, responderA));
        } catch (ResendEmailClient.InvalidMessageException invalid) {
            log.error("No se pudo enviar el email transaccional ({}).", describe(invalid.reason()));
            return finish(EmailDeliveryOutcome.PRE_SEND_FAILURE);
        } catch (Exception beforeSend) {
            log.error("No se pudo enviar el email transaccional ({}).", beforeSend.getClass().getSimpleName());
            return finish(EmailDeliveryOutcome.PRE_SEND_FAILURE);
        }
        try {
            if (!guard.consume(permit, para)) return finish(EmailDeliveryOutcome.UNAVAILABLE);
        } catch (RuntimeException unavailable) {
            return finish(EmailDeliveryOutcome.UNAVAILABLE);
        }
        try {
            if (client.send(prepared) == ResendEmailClient.Result.ACCEPTED) {
                log.info("Email transaccional aceptado por el proveedor.");
                return finish(EmailDeliveryOutcome.ACCEPTED);
            }
            log.warn("No se pudo acreditar el envío del email transaccional.");
            return finish(EmailDeliveryOutcome.UNCERTAIN);
        } catch (Exception possiblyAccepted) {
            log.error("No se pudo enviar el email transaccional ({}).", possiblyAccepted.getClass().getSimpleName());
            return finish(EmailDeliveryOutcome.UNCERTAIN);
        }
    }

    /** Names only the invalid part; never the address, subject or body. */
    private static String describe(ResendEmailClient.Reason reason) {
        return switch (reason) {
            case MESSAGE -> "mensaje ausente";
            case SENDER -> "remitente inválido";
            case RECIPIENT -> "destinatario inválido";
            case SUBJECT -> "asunto inválido";
            case BODY -> "contenido inválido";
        };
    }

    private EmailDeliveryOutcome disabled() {
        log.info("Email transaccional omitido: mail.enabled=false.");
        return finish(EmailDeliveryOutcome.DISABLED);
    }

    private EmailDeliveryOutcome finish(EmailDeliveryOutcome outcome) {
        guard.record(EmailDeliveryGuard.Channel.ACCOUNT, outcome);
        return outcome;
    }

    private static EmailDeliveryOutcome denial(EmailDeliveryGuard.Admission admission) {
        if (admission == null || admission.reason() == null) return EmailDeliveryOutcome.UNAVAILABLE;
        return switch (admission.reason()) {
            case DISABLED -> EmailDeliveryOutcome.DISABLED;
            case DAILY_LIMIT -> EmailDeliveryOutcome.DAILY_LIMIT;
            case COOLDOWN -> EmailDeliveryOutcome.COOLDOWN;
            default -> EmailDeliveryOutcome.UNAVAILABLE;
        };
    }
}
