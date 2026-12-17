package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ForbiddenException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Only the workshop owner (titular) signs in while the workshop has no PRO access (decision D2 of the
 * Planes review). The titular is the workshop's ADMIN: there is exactly one per workshop (V26) and the
 * role cannot be changed, so no extra flag can drift from it. Nothing is deleted or deactivated: the
 * other users come back as soon as PRO access returns.
 *
 * <p>Closure has its own access rules; a workshop that is not operational is left to them.
 */
@Component
@RequiredArgsConstructor
public class TitularAccessGuard {

    public static final String CODE = "PLAN_FREE_SOLO_TITULAR";
    public static final String MESSAGE =
            "Tu taller volvió al plan gratis. Pedile al titular que active PRO para volver a entrar.";

    private final SuscripcionRepository subscriptions;
    private final SubscriptionEntitlementService entitlements;

    /** True when this user must be kept out because the workshop lost PRO access. The titular never is. */
    @Transactional(readOnly = true)
    public boolean blocks(AuthenticatedUserPrincipal principal) {
        if (principal == null || principal.getTallerId() == null || isTitular(principal)) {
            return false;
        }
        return subscriptions.findByTallerId(principal.getTallerId())
                .filter(SubscriptionEntitlementPolicy::isOperational)
                .map(subscription -> !entitlements.resolve(subscription).tieneAccesoPro())
                .orElse(false);
    }

    @Transactional(readOnly = true)
    public void requireAccess(AuthenticatedUserPrincipal principal) {
        if (blocks(principal)) {
            throw new ForbiddenException(CODE, MESSAGE);
        }
    }

    private static boolean isTitular(AuthenticatedUserPrincipal principal) {
        return principal.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }
}
