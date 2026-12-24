package com.leonardorozza.mvgrreparacionesbackend.salidas.persistence;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.MetodoPago;
import jakarta.persistence.*;
import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/** An expense, a purchase or a withdrawal. The only thing that can happen to it later is being voided. */
@Entity
@Table(name = "salidas", uniqueConstraints =
        @UniqueConstraint(name = "uq_salidas_operacion", columnNames = {"taller_id", "operacion_id"}))
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@EntityListeners(AuditingEntityListener.class)
public class Salida {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "taller_id", nullable = false)
    private Taller taller;

    /** Identity of the form that was sent: a double tap or a retry never registers twice. */
    @Column(name = "operacion_id", nullable = false, updatable = false)
    private UUID operacionId;

    /** Business day it belongs to; it can be earlier than the day it was registered. */
    @Column(nullable = false)
    private LocalDate fecha;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal monto;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MetodoPago metodo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CategoriaSalida categoria;

    @Column(length = 200)
    private String detalle;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "registrada_por_id")
    private User registradaPor;

    /** Name snapshot: still shown if the user is removed later. */
    @Column(name = "registrada_por_nombre", nullable = false, length = 50)
    private String registradaPorNombre;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "anulada_at")
    private LocalDateTime anuladaAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "anulada_por_id")
    private User anuladaPor;

    @Column(name = "anulada_por_nombre", length = 50)
    private String anuladaPorNombre;

    @Column(name = "motivo_anulacion", length = 255)
    private String motivoAnulacion;

    public boolean estaAnulada() {
        return anuladaAt != null;
    }

    public void anular(LocalDateTime cuando, User usuario, String motivo) {
        anuladaAt = Objects.requireNonNull(cuando).truncatedTo(ChronoUnit.MICROS);
        anuladaPor = Objects.requireNonNull(usuario);
        anuladaPorNombre = usuario.getUsername();
        motivoAnulacion = Objects.requireNonNull(motivo);
    }
}
