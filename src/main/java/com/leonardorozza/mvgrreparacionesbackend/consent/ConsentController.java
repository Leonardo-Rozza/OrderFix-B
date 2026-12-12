package com.leonardorozza.mvgrreparacionesbackend.consent;

import com.leonardorozza.mvgrreparacionesbackend.config.filter.TrustedProxyClientAddressResolver;
import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.config.security.RateLimitProperties;
import com.leonardorozza.mvgrreparacionesbackend.consent.ConsentDtos.AcceptRequest;
import com.leonardorozza.mvgrreparacionesbackend.consent.ConsentDtos.AcceptanceView;
import com.leonardorozza.mvgrreparacionesbackend.consent.ConsentDtos.DocumentView;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Documents are public; pending, history and acceptance belong to the authenticated user only. */
@RestController
@RequestMapping("/api/legales")
public class ConsentController {
    private final ConsentService service;
    private final TrustedProxyClientAddressResolver clientAddressResolver;

    public ConsentController(ConsentService service, RateLimitProperties rateLimitProperties) {
        this.service = service;
        // Same resolution as the rate-limit filter and registration.
        this.clientAddressResolver = new TrustedProxyClientAddressResolver(rateLimitProperties.getTrustedProxyCidrs());
    }

    @GetMapping("/documentos")
    public List<DocumentView> current() {
        return service.current();
    }

    @GetMapping("/documentos/{id}")
    public DocumentView document(@PathVariable long id) {
        return service.document(id);
    }

    @GetMapping("/pendientes")
    @PreAuthorize("hasAnyRole('ADMIN','USER')")
    public ResponseEntity<List<DocumentView>> pending(@AuthenticationPrincipal AuthenticatedUserPrincipal actor) {
        return noStore(service.pending(actor.getUserId()));
    }

    @GetMapping("/aceptaciones")
    @PreAuthorize("hasAnyRole('ADMIN','USER')")
    public ResponseEntity<List<AcceptanceView>> history(@AuthenticationPrincipal AuthenticatedUserPrincipal actor) {
        return noStore(service.history(actor.getUserId()));
    }

    @PostMapping("/aceptaciones")
    @PreAuthorize("hasAnyRole('ADMIN','USER')")
    public ResponseEntity<List<AcceptanceView>> accept(@AuthenticationPrincipal AuthenticatedUserPrincipal actor,
                                                       @Valid @RequestBody AcceptRequest request,
                                                       HttpServletRequest http) {
        var evidence = ClientEvidence.of(clientAddressResolver.resolve(http), http.getHeader("User-Agent"));
        try {
            return noStore(service.accept(actor.getUserId(), actor.getTallerId(), request.documentos(), evidence));
        } catch (DataIntegrityViolationException concurrentAcceptance) {
            // A double click lost the race on the unique key; the retry runs in a new transaction and finds the row.
            return noStore(service.accept(actor.getUserId(), actor.getTallerId(), request.documentos(), evidence));
        }
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
