package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoAuthToken;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.AuthTokenRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryGuard;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** Admission precedes token replacement; an uncertain token commit never returns delivery data. */
@Service
public class AccountVerificationTokenIssuer {
    private final UserRepository users;
    private final AccountEmailTokenIssue issue;
    @Autowired
    public AccountVerificationTokenIssuer(UserRepository users, AuthTokenRepository tokens,
            @Value("${auth.token.verificacion-horas:48}") int hours, EmailDeliveryGuard guard,
            PlatformTransactionManager manager) {
        this(users, tokens, hours, new SecureRandom(), LocalDateTime::now, guard, manager);
    }
    AccountVerificationTokenIssuer(UserRepository users, AuthTokenRepository tokens, int hours, SecureRandom random,
            Supplier<LocalDateTime> now, EmailDeliveryGuard guard, PlatformTransactionManager manager) {
        this.users = Objects.requireNonNull(users);
        issue = new AccountEmailTokenIssue(users, tokens, hours, random, now, guard, manager);
    }
    public Optional<Delivery> issue(Long userId, Long tallerId) {
        if (userId == null || userId <= 0 || tallerId == null || tallerId <= 0) return Optional.empty();
        return issue.issue(() -> users.findSessionSnapshotByIdAndTallerId(userId, tallerId), TipoAuthToken.VERIFICACION_EMAIL, userId, tallerId)
                .map(value -> new Delivery(value.recipient(), value.displayName(), value.rawToken(), value.validityHours(), value.permit()));
    }
    public record Delivery(String recipient, String displayName, String rawToken, int validityHours,
                           EmailDeliveryGuard.Permit permit) {
        public Delivery { Objects.requireNonNull(recipient); Objects.requireNonNull(displayName); Objects.requireNonNull(rawToken); Objects.requireNonNull(permit); }
        @Override public String toString() { return "Delivery[redacted]"; }
    }
}
