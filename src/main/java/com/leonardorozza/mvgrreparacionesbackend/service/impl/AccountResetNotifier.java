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
import java.util.Optional;

/** Best effort only after any ambient caller has committed; public responses remain generic. */
@Service
public class AccountResetNotifier {
    private static final Logger LOG = LoggerFactory.getLogger(AccountResetNotifier.class);
    private final AccountResetTokenIssuer issuer;
    private final EmailSender sender;
    private final String publicUrl;
    public AccountResetNotifier(AccountResetTokenIssuer issuer, EmailSender sender,
            @Value("${app.public-url:http://localhost:5173}") String publicUrl) {
        this.issuer = issuer; this.sender = sender; this.publicUrl = publicUrl;
    }
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void notifyReset(String email) {
        final Optional<AccountResetTokenIssuer.Delivery> result;
        try { result = issuer.issue(email); }
        catch (RuntimeException unknownCommit) { LOG.warn("Recuperación de contraseña omitida: TOKEN_ISSUANCE_FAILED (causa: {}).", FailureCause.of(unknownCommit)); return; }
        if (result == null || result.isEmpty()) return;
        var value = result.get();
        final String link;
        try { link = AccountEmailLinks.passwordReset(publicUrl, value.rawToken()); }
        catch (IllegalArgumentException invalidLink) { LOG.warn("Recuperación de contraseña omitida: INVALID_ACCOUNT_LINK."); return; }
        try {
            var content = AccountEmailTemplate.passwordReset(value.displayName(), link, value.validityHours());
            sender.enviarReservado(value.permit(), value.recipient(), content.subject(), content.plainText(), content.html());
        } catch (RuntimeException failed) { LOG.warn("Recuperación de contraseña omitida: DELIVERY_FAILED (causa: {}).", FailureCause.of(failed)); }
    }
}
