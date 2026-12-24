package com.leonardorozza.mvgrreparacionesbackend.ventas.persistence;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import jakarta.persistence.*;
import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** A counter sale. Its money is a {@code Cobro}; the only thing that can happen to it later is being voided. */
@Entity
@Table(name = "ventas", uniqueConstraints = {
        @UniqueConstraint(name = "uq_ventas_numero", columnNames = {"taller_id", "numero"}),
        @UniqueConstraint(name = "uq_ventas_operacion", columnNames = {"taller_id", "operacion_id"})})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@EntityListeners(AuditingEntityListener.class)
public class Venta {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "taller_id", nullable = false)
    private Taller taller;

    /** Consecutive per workshop, starting at 1. */
    @Column(nullable = false)
    private int numero;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal total;

    /** Identity of the ticket: a double tap or a retry never sells twice. */
    @Column(name = "operacion_id", nullable = false, updatable = false)
    private UUID operacionId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vendedor_id")
    private User vendedor;

    /** Name snapshot: still shown if the user is removed later. */
    @Column(name = "vendedor_nombre", nullable = false, length = 50)
    private String vendedorNombre;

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

    /** Whether voiding put the products back in the inventory. */
    @Column(name = "stock_devuelto", nullable = false)
    private boolean stockDevuelto;

    @OneToMany(mappedBy = "venta", cascade = CascadeType.PERSIST)
    @OrderBy("posicion")
    @Builder.Default
    private List<VentaItem> items = new ArrayList<>();

    public boolean estaAnulada() {
        return anuladaAt != null;
    }

    public void anular(LocalDateTime fecha, User usuario, String motivo, boolean devolverStock) {
        anuladaAt = Objects.requireNonNull(fecha).truncatedTo(ChronoUnit.MICROS);
        anuladaPor = Objects.requireNonNull(usuario);
        anuladaPorNombre = usuario.getUsername();
        motivoAnulacion = Objects.requireNonNull(motivo);
        stockDevuelto = devolverStock;
    }
}
