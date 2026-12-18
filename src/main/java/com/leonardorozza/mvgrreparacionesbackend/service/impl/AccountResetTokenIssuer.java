package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoAuthToken;
import com.leonardorozza.mvgrreparacionesbackend.persistence.projection.AccountSessionSnapshot;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.AuthTokenRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.shared.EmailNormalizer;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryGuard;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.function.Supplier;

/** Independent committed reset-token writes, never under the caller's business transaction. */
@Service
public class AccountResetTokenIssuer {
    private final UserRepository users;
    private final AccountEmailTokenIssue issue;
    @Autowired
    public AccountResetTokenIssuer(UserRepository users, AuthTokenRepository tokens,
            @Value("${auth.token.reset-horas:1}") int hours, EmailDeliveryGuard guard,
            PlatformTransactionManager manager) {
        this(users, tokens, hours, new SecureRandom(), LocalDateTime::now, guard, manager);
    }
    AccountResetTokenIssuer(UserRepository users, AuthTokenRepository tokens, int hours, SecureRandom random,
            Supplier<LocalDateTime> now, EmailDeliveryGuard guard, PlatformTransactionManager manager) {
        this.users = users;
        issue = new AccountEmailTokenIssue(users, tokens, hours, random, now, guard, manager);
    }
    public Optional<Delivery> issue(String email) {
        return issue.issue(() -> users.findByEmail(EmailNormalizer.normalize(email)).map(AccountSessionSnapshot::fromUser), TipoAuthToken.RESET_PASSWORD, null, null)
                .map(value -> new Delivery(value.recipient(), value.displayName(), value.rawToken(), value.validityHours(), value.permit()));
    }
    public record Delivery(String recipient, String displayName, String rawToken, int validityHours,
                           EmailDeliveryGuard.Permit permit) {
        @Override public String toString() { return "ResetTokenDelivery[redacted]"; }
    }
}
