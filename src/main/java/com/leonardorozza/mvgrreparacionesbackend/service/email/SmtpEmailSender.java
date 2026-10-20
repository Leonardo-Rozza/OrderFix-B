package com.leonardorozza.mvgrreparacionesbackend.service.email;

import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.util.Objects;

/** Best-effort SMTP with shared admission and no sensitive provider details in logs. */
@Service
@Slf4j
public class SmtpEmailSender implements EmailSender {
    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final boolean enabled;
    private final String from;
    private final EmailDeliveryGuard guard;

    public SmtpEmailSender(ObjectProvider<JavaMailSender> mailSenderProvider,
                           @Value("${mail.enabled:false}") boolean enabled,
                           @Value("${mail.from:}") String from, EmailDeliveryGuard guard) {
        this.mailSenderProvider = Objects.requireNonNull(mailSenderProvider);
        this.enabled = enabled;
        this.from = from;
        this.guard = Objects.requireNonNull(guard);
    }

    @Override
    public void enviar(String para, String asunto, String cuerpoHtml) {
        enviarDirecto(para, asunto, null, cuerpoHtml, false);
    }

    @Override
    public void enviar(String para, String asunto, String cuerpoTexto, String cuerpoHtml) {
        enviarDirecto(para, asunto, cuerpoTexto, cuerpoHtml, true);
    }

    /** The account issuer already reserved before replacing its previous token. */
    @Override
    public EmailDeliveryOutcome enviarReservado(EmailDeliveryGuard.Permit permit, String para, String asunto,
                                                String cuerpoTexto, String cuerpoHtml) {
        if (!enabled) return disabled();
        return enviarMensaje(permit, para, asunto, cuerpoTexto, cuerpoHtml, true);
    }

    private EmailDeliveryOutcome enviarDirecto(String para, String asunto, String cuerpoTexto,
                                               String cuerpoHtml, boolean alternatives) {
        if (!enabled) return disabled();
        final EmailDeliveryGuard.Admission admission;
        try { admission = guard.reserve(para, EmailDeliveryGuard.Channel.ACCOUNT); }
        catch (RuntimeException unavailable) { return finish(EmailDeliveryOutcome.UNAVAILABLE); }
        if (admission == null || !admission.admitted()) return finish(denial(admission));
        return enviarMensaje(admission.permit(), para, asunto, cuerpoTexto, cuerpoHtml, alternatives);
    }

    private EmailDeliveryOutcome enviarMensaje(EmailDeliveryGuard.Permit permit, String para, String asunto,
                                               String cuerpoTexto, String cuerpoHtml, boolean alternatives) {
        JavaMailSender mailSender;
        MimeMessage mensaje;
        try {
            mailSender = mailSenderProvider.getIfAvailable();
            if (mailSender == null) {
                log.warn("Email transaccional omitido: SMTP no configurado.");
                return finish(EmailDeliveryOutcome.PRE_SEND_FAILURE);
            }
            mensaje = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mensaje, "UTF-8");
            helper.setFrom(from);
            helper.setTo(para);
            helper.setSubject(asunto);
            if (alternatives) {
                MimeMultipart content = new MimeMultipart("alternative");
                MimeBodyPart plain = new MimeBodyPart();
                plain.setText(cuerpoTexto, "UTF-8", "plain");
                content.addBodyPart(plain);
                MimeBodyPart html = new MimeBodyPart();
                html.setText(cuerpoHtml, "UTF-8", "html");
                content.addBodyPart(html);
                mensaje.setContent(content);
            } else {
                helper.setText(cuerpoHtml, true);
            }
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
            mailSender.send(mensaje);
            log.info("Email transaccional enviado.");
            return finish(EmailDeliveryOutcome.ACCEPTED);
        } catch (Exception possiblyAccepted) {
            log.error("No se pudo enviar el email transaccional ({}).", possiblyAccepted.getClass().getSimpleName());
            return finish(EmailDeliveryOutcome.UNCERTAIN);
        }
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
