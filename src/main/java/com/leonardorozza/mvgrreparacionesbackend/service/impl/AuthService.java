package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.AuthResponseDto;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.AuthenticationException;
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

    @Autowired
    public AuthService(AuthenticationManager authenticationManager, AccountSessionPolicy accountSessionPolicy,
                       LoginAttemptLimiter loginAttemptLimiter) {
        this.authenticationManager = authenticationManager;
        this.accountSessionPolicy = accountSessionPolicy;
        this.loginAttemptLimiter = loginAttemptLimiter;
    }

    public AuthService(AuthenticationManager authenticationManager, AccountSessionPolicy accountSessionPolicy) {
        this(authenticationManager, accountSessionPolicy, new LoginAttemptLimiter());
    }

    public AuthResponseDto login(String email, String password) {
        // Backoff por cuenta antes de gastar BCrypt; también cuenta emails inexistentes (sin enumeración).
        loginAttemptLimiter.checkAllowed(email);
        try {
            AuthResponseDto response = authenticate(email, password);
            loginAttemptLimiter.recordSuccess(email);
            return response;
        } catch (AuthenticationException failure) {
            loginAttemptLimiter.recordFailure(email);
            throw failure;
        }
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
