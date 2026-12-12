package com.leonardorozza.mvgrreparacionesbackend.consent;

import com.leonardorozza.mvgrreparacionesbackend.config.filter.TrustedProxyClientAddressResolver;
import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.config.security.RateLimitProperties;
import com.leonardorozza.mvgrreparacionesbackend.consent.ConsentDtos.AcceptRequest;
import com.leonardorozza.mvgrreparacionesbackend.consent.ConsentDtos.AcceptanceView;
import com.leonardorozza.mvgrreparacionesbackend.consent.ConsentDtos.DocumentView;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.hibernate.exception.ConstraintViolationException;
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
    static final String UNIQUE_ACCEPTANCE = "uk_legal_acceptance_user_document";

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
        } catch (DataIntegrityViolationException violation) {
            if (!lostAcceptanceRace(violation)) throw violation;
            // A double click lost the race. This method must stay non-transactional: the retry needs
            // a new transaction to see the row the winner committed.
            return noStore(service.accept(actor.getUserId(), actor.getTallerId(), request.documentos(), evidence));
        }
    }

    private static boolean lostAcceptanceRace(DataIntegrityViolationException violation) {
        return violation.getCause() instanceof ConstraintViolationException cause
                && UNIQUE_ACCEPTANCE.equals(cause.getConstraintName());
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
