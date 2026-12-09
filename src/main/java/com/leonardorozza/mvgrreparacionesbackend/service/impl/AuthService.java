package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.AuthResponseDto;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private final AuthenticationManager authenticationManager;
    private final AccountSessionPolicy accountSessionPolicy;
    private final LoginAttemptLimiter loginAttemptLimiter;

    public AuthService(AuthenticationManager authenticationManager, AccountSessionPolicy accountSessionPolicy,
                       LoginAttemptLimiter loginAttemptLimiter) {
        this.authenticationManager = authenticationManager;
        this.accountSessionPolicy = accountSessionPolicy;
        this.loginAttemptLimiter = loginAttemptLimiter;
    }

    public AuthResponseDto login(String email, String password, String clientAddress) {
        // Backoff por cuenta+IP antes de gastar BCrypt: el intento se reserva de forma atómica,
        // también para emails inexistentes (sin enumeración). El éxito limpia el contador.
        loginAttemptLimiter.reserveAttempt(email, clientAddress);
        AuthResponseDto response = authenticate(email, password);
        loginAttemptLimiter.recordSuccess(email, clientAddress);
        return response;
    }

    private AuthResponseDto authenticate(String email, String password) {
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(email, password)
        );
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof AuthenticatedUserPrincipal principal)) {
            throw new BadCredentialsException("Usuario o contraseña incorrectos");
        }

        // El provider puede borrar las credenciales de su resultado. Revalidamos el argumento
        // original contra una lectura actual, sin combinar datos de dos versiones de la cuenta.
        return accountSessionPolicy.issueSession(principal.getUserId(), principal.getTallerId(), password);
    }
}
