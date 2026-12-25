package com.leonardorozza.mvgrreparacionesbackend.arqueos.persistence;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/**
 * A count of the cash in the drawer. INICIO only says how much there is; CIERRE also compares it with what was registered
 * since the previous one. Its numbers are never recalculated: the only thing that can happen to it later is being voided.
 */
@Entity
@Table(name = "arqueos", uniqueConstraints =
        @UniqueConstraint(name = "uq_arqueos_operacion", columnNames = {"taller_id", "operacion_id"}))
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class Arqueo {

    public enum Tipo { INICIO, CIERRE }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "taller_id", nullable = false)
    private Taller taller;

    /** Identity of the form that was sent: a double tap or a retry never closes twice. */
    @Column(name = "operacion_id", nullable = false, updatable = false)
    private UUID operacionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Tipo tipo;

    /** Moment of the previous count, not included; null in an INICIO. */
    private LocalDateTime desde;

    /** Moment of this count, included: every movement up to here belongs to it. */
    @Column(nullable = false)
    private LocalDateTime hasta;

    /** What the previous count left in the drawer. This and the next four are null in an INICIO. */
    @Column(precision = 14, scale = 2)
    private BigDecimal inicial;

    @Column(precision = 14, scale = 2)
    private BigDecimal cobros;

    @Column(precision = 14, scale = 2)
    private BigDecimal salidas;

    /** Cash that moved because something from an earlier period was voided: negative when it went out. */
    @Column(precision = 14, scale = 2)
    private BigDecimal anulaciones;

    @Column(precision = 14, scale = 2)
    private BigDecimal esperado;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal contado;

    /** What stays in the drawer, which is how the next period starts. */
    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal dejado;

    @Column(length = 200)
    private String nota;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "registrado_por_id")
    private User registradoPor;

    /** Name snapshot: still shown if the user is removed later. */
    @Column(name = "registrado_por_nombre", nullable = false, length = 50)
    private String registradoPorNombre;

    @Column(name = "anulado_at")
    private LocalDateTime anuladoAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "anulado_por_id")
    private User anuladoPor;

    @Column(name = "anulado_por_nombre", length = 50)
    private String anuladoPorNombre;

    @Column(name = "motivo_anulacion", length = 255)
    private String motivoAnulacion;

    public boolean estaAnulado() {
        return anuladoAt != null;
    }

    /** Positive when there is more cash than expected; null in an INICIO, which has nothing to compare with. */
    public BigDecimal diferencia() {
        return esperado == null ? null : contado.subtract(esperado);
    }

    public void anular(LocalDateTime cuando, User usuario, String motivo) {
        anuladoAt = Objects.requireNonNull(cuando).truncatedTo(ChronoUnit.MICROS);
        anuladoPor = Objects.requireNonNull(usuario);
        anuladoPorNombre = usuario.getUsername();
        motivoAnulacion = Objects.requireNonNull(motivo);
    }
}
