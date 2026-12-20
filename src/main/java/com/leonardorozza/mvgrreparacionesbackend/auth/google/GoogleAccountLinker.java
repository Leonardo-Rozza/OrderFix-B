package com.leonardorozza.mvgrreparacionesbackend.auth.google;

import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ForbiddenException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoAuthToken;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.UserRole;
import com.leonardorozza.mvgrreparacionesbackend.persistence.projection.AccountSessionSnapshot;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.AuthTokenRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.AccountSessionPolicy;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.UserSecurityStateLock;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Optional;

/**
 * Finds the account a verified Google identity belongs to, linking it on first use. The match is by Google's
 * stable {@code sub} first, then by email: Google proved the email, so an existing account with it is linked.
 */
@Component
public class GoogleAccountLinker {

    public static final String CODE_ALREADY_LINKED = "GOOGLE_CUENTA_YA_VINCULADA";
    public static final String CODE_PENDING_INVITATION = "INVITACION_PENDIENTE";

    private final UserRepository users;
    private final AuthTokenRepository authTokens;
    private final UserSecurityStateLock securityState;
    private final AccountSessionPolicy sessionPolicy;
    private final Clock clock;

    public GoogleAccountLinker(UserRepository users, AuthTokenRepository authTokens, UserSecurityStateLock securityState,
                               AccountSessionPolicy sessionPolicy, Clock clock) {
        this.users = users;
        this.authTokens = authTokens;
        this.securityState = securityState;
        this.sessionPolicy = sessionPolicy;
        this.clock = clock;
    }

    /**
     * @return the principal of the (possibly just linked) account, or empty when the person has no account yet
     * @throws BadCredentialsException  the account cannot sign in (inactive user, closed workshop): same as a password login
     * @throws ForbiddenException       an employee invitation is still pending and must be accepted from the email
     * @throws ConflictException        the account is already linked to a different Google identity
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Optional<AuthenticatedUserPrincipal> linkOrFind(GoogleIdentity identity) {
        User user = users.findByGoogleSub(identity.sub()).orElse(null);
        boolean linkedBySub = user != null;
        if (user == null) user = users.findByEmail(identity.email()).orElse(null);
        if (user == null) return Optional.empty();

        securityState.refreshAndLock(user);
        if (!sessionPolicy.canHoldSession(AccountSessionSnapshot.fromUser(user))) {
            throw new BadCredentialsException("Usuario o contraseña incorrectos");
        }
        if (!linkedBySub) {
            if (pendingInvitation(user)) {
                throw new ForbiddenException(CODE_PENDING_INVITATION,
                        "Tenés una invitación pendiente. Aceptala desde el email que te enviamos para crear tu acceso.");
            }
            if (user.getGoogleSub() != null && !user.getGoogleSub().equals(identity.sub())) {
                throw new ConflictException(CODE_ALREADY_LINKED,
                        "Esa cuenta ya está vinculada a otra cuenta de Google.");
            }
            user.vincularGoogle(identity.sub());
            users.save(user);
        }
        return Optional.of(new AuthenticatedUserPrincipal(user, clock.instant()));
    }

    /** Same notion the invitation flow uses: an employee who never accepted and still holds an unused invitation. */
    private boolean pendingInvitation(User user) {
        return user.getRole() == UserRole.USER && !Boolean.TRUE.equals(user.getEmailVerificado())
                && authTokens.existsByUserIdAndTipoAndUsadoEnIsNull(user.getId(), TipoAuthToken.INVITACION);
    }
}
