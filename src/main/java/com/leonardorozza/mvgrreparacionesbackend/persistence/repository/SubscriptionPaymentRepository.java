package com.leonardorozza.mvgrreparacionesbackend.persistence.repository;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.SubscriptionPayment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface SubscriptionPaymentRepository extends JpaRepository<SubscriptionPayment, Long> {

    Optional<SubscriptionPayment> findByProviderAndExternalAuthorizedPaymentId(
            String provider, String externalAuthorizedPaymentId);

    @Query("""
            select p from SubscriptionPayment p
            where p.suscripcion.id = :subscriptionId and p.id <> :paymentId
              and p.approvedAt between :from and :to
            order by p.approvedAt desc
            """)
    List<SubscriptionPayment> findOtherChargesApprovedBetween(
            @Param("subscriptionId") Long subscriptionId, @Param("paymentId") Long paymentId,
            @Param("from") Instant from, @Param("to") Instant to);

    /** Months this workshop paid at a promotional price, across every subscription it had. */
    @Query("""
            select count(p) from SubscriptionPayment p
            where p.suscripcion.id = :subscriptionId and p.approvedAt is not null
              and p.providerLink.promoMonths is not null and p.amount = p.providerLink.amount
            """)
    long countPromotionalMonthsPaid(@Param("subscriptionId") Long subscriptionId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select p from SubscriptionPayment p
            where p.provider = :provider
              and p.externalAuthorizedPaymentId = :externalAuthorizedPaymentId
            """)
    Optional<SubscriptionPayment> findByProviderAndExternalAuthorizedPaymentIdForUpdate(
            @Param("provider") String provider,
            @Param("externalAuthorizedPaymentId") String externalAuthorizedPaymentId);
}
