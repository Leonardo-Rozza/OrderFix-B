package com.leonardorozza.mvgrreparacionesbackend.config.security;

import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.WorkshopClosureAccess;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.projection.AccountSessionSnapshot;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Identity rebuilt from the persisted user/workshop on each request. Restricted access remains
 * authenticated, but admission and sensitive services must enforce its narrower operations.
 */
public final class AuthenticatedUserPrincipal
        extends org.springframework.security.core.userdetails.User {

    private final Long userId;
    private final Long tallerId;
    private final long tokenVersion;
    private final boolean emailVerificado;
    private final WorkshopClosureAccess.Mode workshopAccessMode;

    public AuthenticatedUserPrincipal(User user) {
        this(user, Instant.now());
    }

    public AuthenticatedUserPrincipal(User user, Instant observedAt) {
        this(AccountSessionSnapshot.fromUser(user), observedAt);
    }

    /** Builds the principal from scalar state, without loading a managed account or workshop graph. */
    public static AuthenticatedUserPrincipal fromSnapshot(AccountSessionSnapshot state, Instant observedAt) {
        return new AuthenticatedUserPrincipal(Objects.requireNonNull(state, "state"), observedAt);
    }

    private AuthenticatedUserPrincipal(AccountSessionSnapshot state, Instant observedAt) {
        this(state, WorkshopClosureAccess.modeFromSnapshot(state, observedAt));
    }

    private AuthenticatedUserPrincipal(AccountSessionSnapshot state, WorkshopClosureAccess.Mode mode) {
        // Spring requires a non-null password; an account without one (Google only) can never match any.
        super(state.email(), state.password() == null ? "" : state.password(), mode != WorkshopClosureAccess.Mode.DENIED,
                true, true, true, state.role() == null ? List.of()
                        : List.of(new SimpleGrantedAuthority("ROLE_" + state.role().name())));
        this.userId = state.userId();
        this.tallerId = state.tallerId();
        this.tokenVersion = state.tokenVersion();
        this.emailVerificado = Boolean.TRUE.equals(state.emailVerificado());
        this.workshopAccessMode = mode;
    }

    public Long getUserId() { return userId; }
    public Long getTallerId() { return tallerId; }
    public long getTokenVersion() { return tokenVersion; }
    public boolean isEmailVerificado() { return emailVerificado; }
    public WorkshopClosureAccess.Mode getWorkshopAccessMode() { return workshopAccessMode; }
    public boolean isWorkshopRestricted() { return workshopAccessMode == WorkshopClosureAccess.Mode.RESTRICTED; }
}
