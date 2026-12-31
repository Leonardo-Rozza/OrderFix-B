package com.leonardorozza.mvgrreparacionesbackend.auth.google;

import com.leonardorozza.mvgrreparacionesbackend.shared.Textos;
import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.consent.ClientEvidence;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.RegisterRequestDto;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.AccountSessionPolicy;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.LegacyRegistrationAccountWriter;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.LoginAttemptLimiter;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.TitularAccessGuard;
import org.springframework.security.authentication.AccountStatusException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Sign in (or sign up) with a Google access token. The session is the usual one: Google only replaces the password.
 * Not transactional: linking commits first, then the session is read from committed state, like the password login.
 */
@Service
public class GoogleLoginService {

    private static final int MAX_USERNAME = 50;

    private final GoogleAuthProperties properties;
    private final GoogleTokenVerifier verifier;
    private final GoogleAccountLinker linker;
    private final AccountSessionPolicy sessionPolicy;
    private final LoginAttemptLimiter limiter;
    private final TitularAccessGuard titularAccess;
    private final LegacyRegistrationAccountWriter registrationWriter;

    public GoogleLoginService(GoogleAuthProperties properties, GoogleTokenVerifier verifier, GoogleAccountLinker linker,
                              AccountSessionPolicy sessionPolicy, LoginAttemptLimiter limiter,
                              TitularAccessGuard titularAccess, LegacyRegistrationAccountWriter registrationWriter) {
        this.properties = properties;
        this.verifier = verifier;
        this.linker = linker;
        this.sessionPolicy = sessionPolicy;
        this.limiter = limiter;
        this.titularAccess = titularAccess;
        this.registrationWriter = registrationWriter;
    }

    public GoogleLoginResponse login(GoogleLoginRequest request, String clientAddress, ClientEvidence evidence) {
        if (!properties.isEnabled()) {
            throw new ResourceNotFoundException("Recurso no encontrado");
        }
        GoogleIdentity identity = verifier.verify(request.accessToken());

        // Same backoff as the password login, keyed by the (Google-verified) email and the client address.
        LoginAttemptLimiter.Reservation reservation = limiter.reserveAttempt(identity.email(), clientAddress);
        GoogleLoginResponse response;
        try {
            response = resolve(identity, request, evidence);
        } catch (BadCredentialsException | AccountStatusException | com.leonardorozza.mvgrreparacionesbackend.exceptions.ForbiddenException
                 | com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException accountOutcome) {
            throw accountOutcome;
        } catch (RuntimeException | Error infrastructureFailure) {
            // Says nothing about the person: an outage must not lock them out.
            limiter.release(reservation);
            throw infrastructureFailure;
        }
        limiter.recordSuccess(identity.email(), clientAddress);
        return response;
    }

    private GoogleLoginResponse resolve(GoogleIdentity identity, GoogleLoginRequest request, ClientEvidence evidence) {
        Optional<AuthenticatedUserPrincipal> existing = linker.linkOrFind(identity);
        if (existing.isPresent()) {
            AuthenticatedUserPrincipal principal = existing.get();
            // Without PRO access only the titular enters (same rule as the password login).
            titularAccess.requireAccess(principal);
            return GoogleLoginResponse.sesion(
                    sessionPolicy.issueFederatedSession(principal.getUserId(), principal.getTallerId()));
        }
        if (!request.quiereRegistrarse()) {
            return GoogleLoginResponse.registroPendiente(identity.email(), identity.name());
        }
        var register = new RegisterRequestDto(request.nombreTaller(), request.telefonoTaller(),
                adminName(request, identity), identity.email(), null, request.documentosAceptados());
        var account = registrationWriter.createVerifiedWithGoogle(register, identity.sub(), evidence);
        return GoogleLoginResponse.sesion(sessionPolicy.issueFederatedSession(account.userId(), account.tallerId()));
    }

    private static String adminName(GoogleLoginRequest request, GoogleIdentity identity) {
        String name = request.nombreAdmin();
        if (name == null || name.isBlank()) name = Textos.sinEmojis(identity.name());
        if (name == null || name.isBlank()) name = identity.email().substring(0, identity.email().indexOf('@'));
        name = name.trim();
        return name.length() > MAX_USERNAME ? name.substring(0, MAX_USERNAME) : name;
    }
}
