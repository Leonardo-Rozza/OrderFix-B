package com.leonardorozza.mvgrreparacionesbackend.auth.google;

import com.leonardorozza.mvgrreparacionesbackend.config.filter.TrustedProxyClientAddressResolver;
import com.leonardorozza.mvgrreparacionesbackend.config.security.RateLimitProperties;
import com.leonardorozza.mvgrreparacionesbackend.consent.ClientEvidence;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Login", description = "Inicio de sesion")
public class GoogleAuthController {

    private final GoogleLoginService service;
    private final TrustedProxyClientAddressResolver clientAddressResolver;

    public GoogleAuthController(GoogleLoginService service, RateLimitProperties rateLimitProperties) {
        this.service = service;
        // Same resolution as the rate-limit filter, so both see the same client address.
        this.clientAddressResolver = new TrustedProxyClientAddressResolver(rateLimitProperties.getTrustedProxyCidrs());
    }

    @Operation(summary = "Entrar (o registrarse) con Google: 200 SESION o REGISTRO_PENDIENTE; 404 si está deshabilitado")
    @PostMapping("/google")
    public ResponseEntity<GoogleLoginResponse> google(@Valid @RequestBody GoogleLoginRequest request,
                                                      HttpServletRequest httpRequest) {
        String address = clientAddressResolver.resolve(httpRequest);
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(service.login(request, address, ClientEvidence.of(address, httpRequest.getHeader(HttpHeaders.USER_AGENT))));
    }
}
