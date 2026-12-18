package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.AuthResponseDto;
import com.leonardorozza.mvgrreparacionesbackend.shared.EmailNormalizer;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.AccountStatusException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private final AuthenticationManager authenticationManager;
    private final AccountSessionPolicy accountSessionPolicy;
    private final LoginAttemptLimiter loginAttemptLimiter;
    private final TitularAccessGuard titularAccess;

    public AuthService(AuthenticationManager authenticationManager, AccountSessionPolicy accountSessionPolicy,
                       LoginAttemptLimiter loginAttemptLimiter, TitularAccessGuard titularAccess) {
        this.authenticationManager = authenticationManager;
        this.accountSessionPolicy = accountSessionPolicy;
        this.loginAttemptLimiter = loginAttemptLimiter;
        this.titularAccess = titularAccess;
    }

    public AuthResponseDto login(String rawEmail, String password, String clientAddress) {
        String email = EmailNormalizer.normalize(rawEmail);
        // Backoff por cuenta+IP antes de gastar BCrypt: el intento se reserva de forma atómica,
        // también para emails inexistentes (sin enumeración). El éxito limpia el contador.
        LoginAttemptLimiter.Reservation reservation = loginAttemptLimiter.reserveAttempt(email, clientAddress);
        AuthResponseDto response;
        try {
            response = authenticate(email, password);
        } catch (BadCredentialsException | UsernameNotFoundException | AccountStatusException credentialFailure) {
            // Credential-guessing signals (wrong password, unknown user, disabled/locked/expired
            // account) stay counted: they also keep the response uniform for unknown emails.
            throw credentialFailure;
        } catch (RuntimeException | Error infrastructureFailure) {
            // Anything else (DB outage, InternalAuthenticationServiceException, bugs) says nothing
            // about the credentials and must not lock a real user out.
            loginAttemptLimiter.release(reservation);
            throw infrastructureFailure;
        }
        loginAttemptLimiter.recordSuccess(email, clientAddress);
        return response;
    }

    /** Renews the caller's session while it is active and inside its absolute lifetime. */
    public AuthResponseDto refresh(AuthenticatedUserPrincipal principal, String accessToken) {
        titularAccess.requireAccess(principal);
        return accountSessionPolicy.refreshSession(principal.getUserId(), principal.getTallerId(), accessToken);
    }

    private AuthResponseDto authenticate(String email, String password) {
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(email, password)
        );
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof AuthenticatedUserPrincipal principal)) {
            throw new BadCredentialsException("Usuario o contraseña incorrectos");
        }

        // Without PRO access only the titular enters. Checked after the password, so nothing is revealed
        // to someone who does not hold valid credentials.
        titularAccess.requireAccess(principal);

        // El provider puede borrar las credenciales de su resultado. Revalidamos el argumento
        // original contra una lectura actual, sin combinar datos de dos versiones de la cuenta.
        return accountSessionPolicy.issueSession(principal.getUserId(), principal.getTallerId(), password);
    }
}
