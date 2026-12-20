package com.leonardorozza.mvgrreparacionesbackend.persistence.entity;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.DynamicInsert;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Instant;

/**
 * Suscripción de un taller. Una por taller. Refleja el plan vigente y su estado de cobro.
 * <p>
 * {@code @DynamicInsert}: un alta omite las columnas nulas, en particular las protegidas del período
 * pagado ({@code pro_paid_through}, {@code pro_paid_provider_link_id}), que solo el flujo de cobro escribe.
 * Los UPDATE siguen incluyendo todas las columnas para poder fijar y limpiar el período pagado.
 */
@DynamicInsert
@Entity
@Table(name = "suscripciones")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@EntityListeners(AuditingEntityListener.class)
public class Suscripcion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "taller_id", nullable = false, unique = true)
    private Taller taller;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    @Builder.Default
    private PlanType plan = PlanType.FREE;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    @Builder.Default
    private EstadoSuscripcion estado = EstadoSuscripcion.TRIAL;

    private LocalDate fechaInicio;

    private LocalDate fechaFinTrial;

    private LocalDate proximoCobro;

    // Contador de consumo del mes (no baja al borrar; se reinicia al cambiar de mes)
    @Column(name = "consumo_mes", length = 7)
    private String consumoMes; // "YYYY-MM"

    @Column(name = "reparaciones_mes", nullable = false)
    @Builder.Default
    private int reparacionesMes = 0;

    // Identificadores de MercadoPago (cobro recurrente / preapproval)
    @Column(length = 255)
    private String mpPreapprovalId;

    @Column(length = 255)
    private String mpPayerId;

    @Column(length = 50)
    private String mpStatus;

    @Column(length = 255)
    private String mpExternalReference;

    @Column(length = 1000)
    private String mpCheckoutInitPoint;

    private Instant mpNextPaymentAt;

    /** Verified paid deadline for the explicitly captured provider link; never a debit-date estimate. */
    @Column(name = "pro_paid_through")
    private Instant proPaidThrough;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pro_paid_provider_link_id")
    private SubscriptionProviderLink proPaidProviderLink;

    /** Last day (Argentine date, inclusive) of a PRO courtesy granted by SQL; null when none. */
    @Column(name = "cortesia_pro_hasta")
    private LocalDate cortesiaProHasta;

    /** Internal reason for the courtesy; never exposed by the API. */
    @Column(name = "cortesia_pro_motivo", length = 200)
    private String cortesiaProMotivo;

    /** Marca de orden remoto para que un webhook atrasado no revierta el entitlement. */
    private Instant mpLastPaymentAt;

    @Column(length = 255)
    private String mpLastAuthorizedPaymentId;

    @CreatedDate
    @Column(updatable = false)
    private LocalDateTime createdAt;

    @LastModifiedDate
    private LocalDateTime updatedAt;
}
