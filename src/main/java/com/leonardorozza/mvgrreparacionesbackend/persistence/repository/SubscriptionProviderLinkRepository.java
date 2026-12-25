package com.leonardorozza.mvgrreparacionesbackend.persistence.repository;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.SubscriptionProviderLink;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface SubscriptionProviderLinkRepository extends JpaRepository<SubscriptionProviderLink, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from SubscriptionProviderLink l where l.id = :id")
    Optional<SubscriptionProviderLink> findByIdForUpdate(@Param("id") Long id);

    Optional<SubscriptionProviderLink> findFirstBySuscripcionIdAndCurrentTrueOrderByIdDesc(Long suscripcionId);

    Optional<SubscriptionProviderLink> findFirstByProviderAndExternalSubscriptionId(
            String provider, String externalSubscriptionId);

    Optional<SubscriptionProviderLink> findFirstByProviderAndExternalReference(
            String provider, String externalReference);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select l from SubscriptionProviderLink l
            join fetch l.suscripcion s
            join fetch s.taller
            where l.provider = 'MERCADO_PAGO' and l.externalSubscriptionId = :externalId
            """)
    Optional<SubscriptionProviderLink> findMercadoPagoByExternalId(@Param("externalId") String externalId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select l from SubscriptionProviderLink l
            join fetch l.suscripcion s
            join fetch s.taller
            where l.provider = 'MERCADO_PAGO' and l.externalReference = :externalReference
            """)
    Optional<SubscriptionProviderLink> findMercadoPagoByExternalReference(
            @Param("externalReference") String externalReference);

    /** Workshops other than this one that paid with the founder price or are holding a place. */
    @Query("""
            select count(distinct l.suscripcion.id)
            from SubscriptionProviderLink l
            where l.promoMonths is not null
              and l.suscripcion.id <> :subscriptionId
              and (exists (select 1 from SubscriptionPayment p where p.providerLink = l and p.approvedAt is not null)
                   or (l.current = true and (l.status in ('authorized', 'paused')
                       or (l.status in ('creating', 'retryable', 'pending') and l.createdAt > :reservedSince))))
            """)
    long countOtherFounders(@Param("subscriptionId") Long subscriptionId,
                            @Param("reservedSince") Instant reservedSince);

    @Query("""
            select l.externalSubscriptionId
            from SubscriptionProviderLink l
            where l.provider = 'MERCADO_PAGO'
              and l.current = true
              and l.externalSubscriptionId is not null
            order by coalesce(l.lastReconciledAt, l.createdAt) asc
            """)
    List<String> findMercadoPagoReconciliationCandidates(Pageable pageable);
}
