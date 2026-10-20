package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.service.email.RepairReadyEmailTemplate;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryGuard;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryOutcome;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.net.URI;
import java.util.Objects;

/** Fenced SMTP adapter only: no event claiming, recipient lookup, scheduling or retry. */
@Service
@ConditionalOnProperty(name = {"mail.enabled", "ordenfix.reparaciones.email.enabled",
        "ordenfix.reparaciones.email.delivery-enabled"}, havingValue = "true")
public final class SmtpRepairReadyEmailTransport implements RepairReadyEmailTransport {
    private final ObjectProvider<JavaMailSender> provider;
    private final String from;
    private final String publicUrl;
    private final boolean captureEnabled;
    private final boolean mailEnabled;
    private final boolean deliveryEnabled;
    private final String quarantine;
    private final EmailDeliveryGuard guard;

    public SmtpRepairReadyEmailTransport(ObjectProvider<JavaMailSender> provider,
            @Value("${mail.from:}") String from, @Value("${app.public-url:http://localhost:5173}") String publicUrl,
            @Value("${ordenfix.reparaciones.email.enabled:false}") boolean captureEnabled,
            @Value("${mail.enabled:false}") boolean mailEnabled,
            @Value("${ordenfix.reparaciones.email.delivery-enabled:false}") boolean deliveryEnabled,
            @Value("${ordenfix.recovery.quarantine:false}") String quarantine, EmailDeliveryGuard guard) {
        this.provider = Objects.requireNonNull(provider);
        this.from = from;
        this.publicUrl = publicUrl;
        this.captureEnabled = captureEnabled;
        this.mailEnabled = mailEnabled;
        this.deliveryEnabled = deliveryEnabled;
        this.quarantine = quarantine;
        this.guard = Objects.requireNonNull(guard);
    }

    @Override
    public Result send(Request request, Permit permit) {
        if (blocked()) return finish(Result.DISABLED, EmailDeliveryOutcome.DISABLED);
        JavaMailSender transport;
        MimeMessage message;
        try {
            if (request == null) throw new IllegalArgumentException("Invalid repair email request");
            InternetAddress recipient = singleAddress(request.recipient(), false);
            InternetAddress sender = singleAddress(from, true);
            var content = RepairReadyEmailTemplate.completed(trackingUrl(publicUrl, request.trackingCode()));
            if (blocked()) return finish(Result.DISABLED, EmailDeliveryOutcome.DISABLED);
            if (!permitted(permit)) return finish(Result.PRE_SEND_FAILURE, EmailDeliveryOutcome.PRE_SEND_FAILURE);
            if (blocked()) return finish(Result.DISABLED, EmailDeliveryOutcome.DISABLED);
            transport = provider.getIfAvailable();
            if (transport == null) return finish(Result.PRE_SEND_FAILURE, EmailDeliveryOutcome.PRE_SEND_FAILURE);
            message = transport.createMimeMessage();
            var helper = new MimeMessageHelper(message, "UTF-8");
            helper.setFrom(sender);
            helper.setTo(recipient);
            helper.setSubject(content.subject());
            var alternatives = new MimeMultipart("alternative");
            var plain = new MimeBodyPart();
            plain.setText(content.plainText(), "UTF-8", "plain");
            alternatives.addBodyPart(plain);
            var html = new MimeBodyPart();
            html.setText(content.html(), "UTF-8", "html");
            alternatives.addBodyPart(html);
            message.setContent(alternatives);
        } catch (Exception beforeSend) {
            // No send occurred. Do not retain/log addresses, bearer links, provider details or causes.
            return finish(Result.PRE_SEND_FAILURE, EmailDeliveryOutcome.PRE_SEND_FAILURE);
        }
        // Provider/MIME initialization must not introduce SMTP under a caller transaction.
        if (blocked()) return finish(Result.DISABLED, EmailDeliveryOutcome.DISABLED);
        final EmailDeliveryGuard.Admission admission;
        try { admission = guard.reserve(request.recipient(), EmailDeliveryGuard.Channel.REPAIR); }
        catch (RuntimeException unavailable) {
            return finish(Result.PRE_SEND_FAILURE, EmailDeliveryOutcome.UNAVAILABLE);
        }
        if (admission == null || !admission.admitted()) {
            return finish(Result.PRE_SEND_FAILURE, denial(admission));
        }
        // Admission may wait for a database lock: recheck the event authorization afterwards.
        if (!permitted(permit)) return finish(Result.PRE_SEND_FAILURE, EmailDeliveryOutcome.PRE_SEND_FAILURE);
        if (blocked()) return finish(Result.DISABLED, EmailDeliveryOutcome.DISABLED);
        try {
            if (!guard.consume(admission.permit(), request.recipient())) {
                return finish(Result.PRE_SEND_FAILURE, EmailDeliveryOutcome.UNAVAILABLE);
            }
        } catch (RuntimeException unavailable) {
            return finish(Result.PRE_SEND_FAILURE, EmailDeliveryOutcome.UNAVAILABLE);
        }
        try {
            transport.send(message);
            return finish(Result.ACCEPTED, EmailDeliveryOutcome.ACCEPTED);
        } catch (Exception possiblyAccepted) {
            // A send exception may follow acceptance; this adapter never retries or manufactures a SQL ACK.
            return finish(Result.UNCERTAIN, EmailDeliveryOutcome.UNCERTAIN);
        }
    }

    private Result finish(Result result, EmailDeliveryOutcome outcome) {
        guard.record(EmailDeliveryGuard.Channel.REPAIR, outcome);
        return result;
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

    private boolean blocked() {
        return !captureEnabled || !mailEnabled || !deliveryEnabled || !"false".equals(quarantine)
                || TransactionSynchronizationManager.isActualTransactionActive();
    }

    private static boolean permitted(Permit permit) {
        try {
            return permit != null && permit.allows();
        } catch (Exception refusedOrUnknown) {
            // Authorization never entered SMTP. Do not retain or log private database details.
            return false;
        }
    }

    private static InternetAddress singleAddress(String value, boolean allowName) throws Exception {
        if (value == null || value.isBlank() || value.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid mail address");
        var addresses = InternetAddress.parse(value, true);
        if (addresses.length != 1 || addresses[0].isGroup()
                || (!allowName && (addresses[0].getPersonal() != null || !value.equals(addresses[0].getAddress()))))
            throw new IllegalArgumentException("Invalid mail address");
        addresses[0].validate();
        return addresses[0];
    }

    private static String trackingUrl(String base, String code) {
        if (base == null || base.chars().anyMatch(Character::isISOControl)
                || code == null || !code.matches("[A-Za-z0-9_-]{1,20}"))
            throw new IllegalArgumentException("Invalid tracking destination");
        URI uri = URI.create(base);
        String host = uri.getHost();
        boolean loopback = "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "[::1]".equals(host);
        if (host == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || !(uri.getRawPath().isEmpty() || "/".equals(uri.getRawPath()))
                || !("https".equalsIgnoreCase(uri.getScheme()) || (loopback && "http".equalsIgnoreCase(uri.getScheme())))
                || uri.getPort() == 0 || uri.getPort() > 65535)
            throw new IllegalArgumentException("Invalid tracking origin");
        return base.replaceFirst("/$", "") + "/seguimiento/" + code;
    }
}
