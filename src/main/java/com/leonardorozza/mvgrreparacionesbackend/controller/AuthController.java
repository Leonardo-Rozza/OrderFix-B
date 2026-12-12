package com.leonardorozza.mvgrreparacionesbackend.controller;


import com.leonardorozza.mvgrreparacionesbackend.config.filter.TrustedProxyClientAddressResolver;
import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.config.security.RateLimitProperties;
import com.leonardorozza.mvgrreparacionesbackend.consent.ClientEvidence;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.AuthResponseDto;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.LoginRequestDto;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.RegisterRequestDto;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.cuenta.OlvidePasswordRequestDto;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.cuenta.ResetPasswordRequestDto;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.cuenta.VerificarEmailRequestDto;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.AuthService;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.CuentaService;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.RegistroService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Login", description = "Inicio de sesion")
public class AuthController {

    private final AuthService authService;
    private final RegistroService registroService;
    private final CuentaService cuentaService;
    private final TrustedProxyClientAddressResolver clientAddressResolver;

    public AuthController(AuthService authService, RegistroService registroService,
                          CuentaService cuentaService, RateLimitProperties rateLimitProperties) {
        this.authService = authService;
        this.registroService = registroService;
        this.cuentaService = cuentaService;
        // Same resolution as the rate-limit filter, so both see the same client address.
        this.clientAddressResolver = new TrustedProxyClientAddressResolver(rateLimitProperties.getTrustedProxyCidrs());
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponseDto> login(@Valid @RequestBody LoginRequestDto request,
                                                 HttpServletRequest httpRequest) {
        return ResponseEntity.ok(authService.login(request.email(), request.password(),
                clientAddressResolver.resolve(httpRequest)));
    }

    @Operation(summary = "Renovar la sesión activa (requiere Bearer válido; 401 SESION_VENCIDA pasada la vida máxima)")
    @PostMapping("/refresh")
    public ResponseEntity<AuthResponseDto> refresh(@AuthenticationPrincipal AuthenticatedUserPrincipal principal,
                                                   @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization) {
        String token = authorization.startsWith("Bearer ") ? authorization.substring(7) : "";
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(authService.refresh(principal, token));
    }

    @PostMapping("/register")
    public ResponseEntity<AuthResponseDto> register(@Valid @RequestBody RegisterRequestDto request,
                                                    HttpServletRequest httpRequest,
                                                    HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader(HttpHeaders.ETAG, null);
        return ResponseEntity.status(201).contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.CACHE_CONTROL, "no-store").body(registroService.registrar(request,
                        ClientEvidence.of(clientAddressResolver.resolve(httpRequest), httpRequest.getHeader(HttpHeaders.USER_AGENT))));
    }

    // ---------- Olvido / reset de contraseña ----------

    @Operation(summary = "Pedir link de reset de contraseña por email (siempre 200: no revela si el email existe)")
    @PostMapping("/password/olvide")
    public ResponseEntity<Map<String, String>> olvidePassword(@Valid @RequestBody OlvidePasswordRequestDto request) {
        cuentaService.olvidePassword(request.email());
        return ResponseEntity.ok(Map.of(
                "message", "Si el email está registrado, te enviamos un link para restablecer la contraseña."));
    }

    @Operation(summary = "Restablecer la contraseña con el token del email (un solo uso, vence en 1 h)")
    @PostMapping("/password/reset")
    public ResponseEntity<Map<String, String>> resetPassword(@Valid @RequestBody ResetPasswordRequestDto request) {
        cuentaService.resetPassword(request.token(), request.nuevaPassword());
        return ResponseEntity.ok(Map.of("message", "Contraseña actualizada. Ya podés iniciar sesión."));
    }

    // ---------- Verificación de email ----------

    @Operation(summary = "Confirmar el email con el token del email de bienvenida")
    @PostMapping("/verificar-email")
    public ResponseEntity<Map<String, String>> verificarEmail(@Valid @RequestBody VerificarEmailRequestDto request) {
        cuentaService.verificarEmail(request.token());
        return ResponseEntity.ok(Map.of("message", "Email confirmado. ¡Gracias!"));
    }

    @Operation(summary = "Reenviar el email de verificación (siempre 200: no revela si el email existe)")
    @PostMapping("/verificar-email/reenviar")
    public ResponseEntity<Map<String, String>> reenviarVerificacion(@Valid @RequestBody OlvidePasswordRequestDto request) {
        cuentaService.reenviarVerificacion(request.email());
        return ResponseEntity.ok(Map.of(
                "message", "Si el email está registrado y sin confirmar, te reenviamos el link de verificación."));
    }
}
