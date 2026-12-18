package com.leonardorozza.mvgrreparacionesbackend.persistence.entity;

import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoPresupuesto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.RespondidoPor;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoPresupuesto;
import jakarta.persistence.*;
import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Presupuesto de una reparación. El taller lo crea; el cliente lo aprueba o rechaza
 * (incluso desde el link público de seguimiento).
 */
@Entity
@Table(name = "presupuestos")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@EntityListeners(AuditingEntityListener.class)
public class Presupuesto {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reparacion_id", nullable = false)
    private Reparacion reparacion;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "taller_id", nullable = false)
    private Taller taller;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private EstadoPresupuesto estado = EstadoPresupuesto.PENDIENTE;

    /** Original del trabajo o adicional (trabajo extra que aparece al abrir). */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    @Builder.Default
    private TipoPresupuesto tipo = TipoPresupuesto.ORIGINAL;

    /** Días de validez del presupuesto (en AR los precios cambian seguido). */
    @Column(name = "validez_dias", nullable = false)
    @Builder.Default
    private int validezDias = 7;

    /** Fecha/hora hasta la que el presupuesto es válido; pasada, se considera VENCIDO. */
    @Column(name = "valido_hasta")
    private LocalDateTime validoHasta;

    @ElementCollection
    @CollectionTable(name = "presupuesto_items", joinColumns = @JoinColumn(name = "presupuesto_id"))
    @Builder.Default
    private List<ItemPresupuesto> items = new ArrayList<>();

    @Column(nullable = false, precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal total = BigDecimal.ZERO;

    @Column(length = 1000)
    private String observaciones;

    private LocalDateTime fechaRespuesta;

    /** Quién respondió; null en respuestas anteriores a que se registrara el autor. */
    @Enumerated(EnumType.STRING)
    @Column(name = "respondido_por", length = 10)
    private RespondidoPor respondidoPor;

    @CreatedDate
    @Column(updatable = false)
    private LocalDateTime createdAt;

    @LastModifiedDate
    private LocalDateTime updatedAt;

    /** Está vencido si sigue PENDIENTE y ya pasó su validez. */
    @Transient
    public boolean isVencido() {
        return estado == EstadoPresupuesto.PENDIENTE
                && validoHasta != null
                && LocalDateTime.now().isAfter(validoHasta);
    }

    /** Estado para mostrar: VENCIDO si corresponde, si no el estado real. */
    @Transient
    public EstadoPresupuesto getEstadoEfectivo() {
        return isVencido() ? EstadoPresupuesto.VENCIDO : estado;
    }
}
