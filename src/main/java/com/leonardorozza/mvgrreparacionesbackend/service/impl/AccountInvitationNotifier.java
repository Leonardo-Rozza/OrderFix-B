package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;
import com.leonardorozza.mvgrreparacionesbackend.service.email.AccountEmailLinks;
import com.leonardorozza.mvgrreparacionesbackend.service.email.AccountEmailTemplate;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.Optional;

/** Best-effort invitation email, only after the token transaction has committed on its own. */
@Service
public class AccountInvitationNotifier {
    private static final Logger LOG = LoggerFactory.getLogger(AccountInvitationNotifier.class);
    private final AccountInvitationTokenIssuer issuer;
    private final EmailSender emailSender;
    private final String publicUrl;

    public AccountInvitationNotifier(AccountInvitationTokenIssuer issuer, EmailSender emailSender,
            @Value("${app.public-url:http://localhost:5173}") String publicUrl) {
        this.issuer = Objects.requireNonNull(issuer, "issuer");
        this.emailSender = Objects.requireNonNull(emailSender, "emailSender");
        this.publicUrl = Objects.requireNonNull(publicUrl, "publicUrl");
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void notifyInvitation(Long userId, Long tallerId) {
        final Optional<AccountInvitationTokenIssuer.Delivery> delivery;
        try {
            delivery = Objects.requireNonNull(issuer.issue(userId, tallerId), "invitation result");
        } catch (RuntimeException issuanceFailure) {
            LOG.warn("Invitación omitida: TOKEN_ISSUANCE_FAILED (causa: {}).", FailureCause.of(issuanceFailure));
            return;
        }
        if (delivery.isEmpty()) return;
        try {
            var value = delivery.get();
            String link = AccountEmailLinks.invitacion(publicUrl, value.rawToken());
            var content = AccountEmailTemplate.invitation(value.displayName(), link, value.validityHours());
            emailSender.enviarReservado(value.permit(), value.recipient(), content.subject(), content.plainText(), content.html());
        } catch (RuntimeException deliveryFailure) {
            LOG.warn("Invitación omitida: DELIVERY_FAILED (causa: {}).", FailureCause.of(deliveryFailure));
        }
    }
}
