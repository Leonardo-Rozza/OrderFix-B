package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.AuthToken;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoAuthToken;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.AuthTokenRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryGuard;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** Token writes follow durable admission and finish before any SMTP call. */
final class AccountEmailTokenIssue {
    record Delivery(String recipient, String displayName, String rawToken, int validityHours,
                    EmailDeliveryGuard.Permit permit) {
        @Override public String toString() { return "AccountTokenDelivery[redacted]"; }
    }
    private final UserRepository users;
    private final AuthTokenRepository tokens;
    private final EmailDeliveryGuard guard;
    private final TransactionTemplate write;
    private final SecureRandom random;
    private final Supplier<LocalDateTime> now;
    private final int hours;

    AccountEmailTokenIssue(UserRepository users, AuthTokenRepository tokens, int hours, SecureRandom random,
            Supplier<LocalDateTime> now, EmailDeliveryGuard guard, PlatformTransactionManager manager) {
        this.users = Objects.requireNonNull(users);
        this.tokens = Objects.requireNonNull(tokens);
        this.hours = hours;
        this.random = Objects.requireNonNull(random);
        this.now = Objects.requireNonNull(now);
        this.guard = Objects.requireNonNull(guard);
        write = new TransactionTemplate(Objects.requireNonNull(manager));
        write.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        write.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        write.setTimeout(5);
    }

    Optional<Delivery> issue(Supplier<Optional<User>> lookup, TipoAuthToken kind, Long expectedUser, Long expectedWorkshop) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) return Optional.empty();
        // Both repository queries fetch the workshop graph. Capture scalars, not managed entities.
        User target = lookup.get().orElse(null);
        if (!valid(target, kind) || (expectedUser != null && !Objects.equals(expectedUser, target.getId()))
                || (expectedWorkshop != null && !Objects.equals(expectedWorkshop, target.getTaller().getId()))) return Optional.empty();
        Long userId = target.getId();
        Long workshopId = target.getTaller().getId();
        String recipient = target.getEmail();
        var admission = guard.reserve(recipient, EmailDeliveryGuard.Channel.ACCOUNT);
        if (admission == null || !admission.admitted()) return Optional.empty();
        return write.execute(status -> {
            User current = users.findSessionByIdAndTallerId(userId, workshopId).orElse(null);
            if (!valid(current, kind) || !Objects.equals(recipient, current.getEmail())
                    || !Objects.equals(userId, current.getId())
                    || !Objects.equals(workshopId, current.getTaller().getId())) return Optional.empty();
            LocalDateTime expiresAt = Objects.requireNonNull(now.get()).plusHours(hours);
            byte[] bytes = new byte[32];
            String raw;
            try { random.nextBytes(bytes); raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes); }
            finally { Arrays.fill(bytes, (byte) 0); }
            String hash = sha256(raw);
            tokens.deleteByUserIdAndTipo(userId, kind);
            tokens.save(AuthToken.builder().user(current).tipo(kind).tokenHash(hash).expiraEn(expiresAt).build());
            return Optional.of(new Delivery(current.getEmail(), current.getUsername(), raw, hours, admission.permit()));
        });
    }

    private static boolean valid(User user, TipoAuthToken kind) {
        return user != null && user.getId() != null && user.getId() > 0 && user.getTaller() != null
                && user.getTaller().getId() != null && user.getTaller().getId() > 0
                && Boolean.TRUE.equals(user.getActive()) && Boolean.TRUE.equals(user.getTaller().getActivo())
                && (kind != TipoAuthToken.VERIFICACION_EMAIL || !Boolean.TRUE.equals(user.getEmailVerificado()))
                && user.getEmail() != null && !user.getEmail().isBlank();
    }
    private static String sha256(String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        byte[] hash = null;
        try { hash = MessageDigest.getInstance("SHA-256").digest(bytes); return HexFormat.of().formatHex(hash); }
        catch (NoSuchAlgorithmException unavailable) { throw new IllegalStateException("SHA-256 unavailable"); }
        finally { Arrays.fill(bytes, (byte) 0); if (hash != null) Arrays.fill(hash, (byte) 0); }
    }
}
