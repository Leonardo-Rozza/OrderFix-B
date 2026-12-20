package com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Presupuesto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Repuesto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;

import com.leonardorozza.mvgrreparacionesbackend.equipos.persistence.Equipo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.CuentaVinculada;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.BatchSize;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "reparaciones")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@EntityListeners(AuditingEntityListener.class)
public class Reparacion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 255)
    private String descripcionProblema;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    @Builder.Default
    private EstadoReparacion estado = EstadoReparacion.INGRESADO;

    @Column(precision = 10, scale = 2)
    private BigDecimal precioEstimado;

    @Column(precision = 10, scale = 2)
    private BigDecimal precioFinal;

    private LocalDate fechaIngreso;

    private LocalDate fechaEstimadaEntrega;

    private LocalDate fechaEntrega;

    /** Momento exacto en que la orden pasó a un estado cerrado; lo fija {@link #setEstado}. */
    @Column(name = "cerrada_en")
    private LocalDateTime cerradaEn;

    /**
     * Since when the order is in its current state (local time, like the other audit timestamps). It moves
     * only when the state really changes (X to X does not move it) or when the wait is restarted on purpose.
     */
    @Column(name = "estado_desde", nullable = false)
    private LocalDateTime estadoDesde;

    /**
     * Sella {@code cerradaEn} la primera vez que la orden queda cerrada y {@code estadoDesde} cada vez que el
     * estado cambia de verdad.
     */
    public void setEstado(EstadoReparacion estado) {
        boolean cambia = this.estado != estado;
        this.estado = estado;
        if (estado != null && (cambia || estadoDesde == null)) {
            estadoDesde = LocalDateTime.now();
        }
        if (estado != null && estado.esCerrado() && cerradaEn == null) {
            cerradaEn = LocalDateTime.now();
        }
    }

    /** A new budget on an order already waiting for the answer: the customer has not seen it, the wait starts again. */
    public void reiniciarEspera() {
        estadoDesde = LocalDateTime.now();
    }

    /** The builder bypasses {@link #setEstado}: an order created without a stamp starts its state now. */
    @PrePersist
    public void sellarEstadoDesdeAlCrear() {
        if (estadoDesde == null) {
            estadoDesde = LocalDateTime.now();
        }
    }

    /** Days after closing during which the public tracking link still shows the repair detail. */
    public static final int DIAS_VIGENCIA_LINK_TRAS_CIERRE = 30;

    /** True once the repair has been closed for longer than the public link lifetime. */
    public boolean linkPublicoVencido(LocalDateTime ahora) {
        return estado != null && estado.esCerrado() && cerradaEn != null
                && cerradaEn.isBefore(ahora.minusDays(DIAS_VIGENCIA_LINK_TRAS_CIERRE));
    }

    /** Código público para que el cliente consulte el estado sin login. */
    @Column(name = "codigo_seguimiento", unique = true, length = 20)
    private String codigoSeguimiento;

    /** Número de orden mostrable, correlativo por taller con reinicio anual (ej: ORD-2026-0042). */
    @Column(name = "numero_orden", length = 20)
    private String numeroOrden;

    // ----- Flags de riesgo del ingreso (§1/§2: disparan avisos y afectan garantía) -----
    /** Cayó al agua / humedad: fallas impredecibles, garantía limitada. */
    @Column(nullable = false)
    @Builder.Default
    private boolean mojado = false;

    /** Reparación a nivel placa: riesgo de que no vuelva a encender. */
    @Column(name = "trabajo_en_placa", nullable = false)
    @Builder.Default
    private boolean trabajoEnPlaca = false;

    /** No enciende / sin carga: el diagnóstico es provisorio y la condición no se pudo verificar. */
    @Column(name = "no_testeable_al_ingreso", nullable = false)
    @Builder.Default
    private boolean noTesteableAlIngreso = false;

    /** Tiene PIN/patrón de pantalla (el valor se guarda cifrado, nunca en texto plano). */
    @Column(name = "tiene_bloqueo_pantalla", nullable = false)
    @Builder.Default
    private boolean tieneBloqueoPantalla = false;

    /** Cuenta vinculada activa (Activation Lock / FRP). */
    @Enumerated(EnumType.STRING)
    @Column(name = "tiene_cuenta_vinculada", nullable = false, length = 10)
    @Builder.Default
    private CuentaVinculada tieneCuentaVinculada = CuentaVinculada.NINGUNA;

    /** El cliente conoce las credenciales para quitar la cuenta. */
    @Column(name = "cliente_conoce_credenciales", nullable = false)
    @Builder.Default
    private boolean clienteConoceCredenciales = false;

    // ----- Orden de trabajo ampliada (checklist de ingreso) -----
    @JsonIgnore
    @Column(name = "patron_desbloqueo_cifrado", columnDefinition = "TEXT")
    private String patronDesbloqueoCifrado;

    @JsonIgnore
    @Column(name = "pin_desbloqueo_cifrado", columnDefinition = "TEXT")
    private String pinDesbloqueoCifrado;

    /** 0 = legacy plano pendiente de migrar; 1 = AES-256-GCM v1. */
    @JsonIgnore
    @Column(name = "credenciales_cifrado_version", nullable = false)
    @Builder.Default
    private short credencialesCifradoVersion = 1;

    @Column(length = 255)
    private String accesorios;

    @Column(name = "condiciones_ingreso", length = 500)
    private String condicionesIngreso;

    @Column(length = 1000)
    private String observaciones;

    /** Técnico (usuario del taller) asignado a la reparación. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tecnico_id")
    private User tecnico;

    @ElementCollection
    @BatchSize(size = 100)
    @CollectionTable(name = "reparacion_fotos", joinColumns = @JoinColumn(name = "reparacion_id"))
    @Builder.Default
    private List<FotoReparacion> fotos = new ArrayList<>();

    /** Fecha/hora en que el cliente retiró conforme (registro anti-disputa, §8). */
    @Column(name = "fecha_conformidad_entrega")
    private LocalDateTime fechaConformidadEntrega;

    // ----- Garantía del trabajo (§7) -----
    /** Días de garantía (se fija al entregar; configurable por taller). */
    @Column(name = "garantia_dias")
    private Integer garantiaDias;

    /** Inicio de la garantía = fecha de entrega. */
    @Column(name = "garantia_inicio")
    private LocalDate garantiaInicio;

    /** Fin de la garantía = inicio + garantiaDias. */
    @Column(name = "garantia_fin")
    private LocalDate garantiaFin;

    @Column(name = "garantia_condiciones", length = 1000)
    private String garantiaCondiciones;

    /** Esta reparación es un retrabajo en garantía de otra (no cobra ni consume cupo). */
    @Column(name = "es_garantia", nullable = false)
    @Builder.Default
    private boolean esGarantia = false;

    /** Si es un reclamo en garantía, la reparación original que lo originó. */
    @Column(name = "reparacion_origen_id")
    private Long reparacionOrigenId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "equipo_id", nullable = false)
    private Equipo equipo;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "taller_id", nullable = false)
    @JsonIgnore
    private Taller taller;

    @OneToMany(mappedBy = "reparacion", cascade = CascadeType.ALL, orphanRemoval = true)
    @BatchSize(size = 100)
    @JsonIgnore
    @Builder.Default
    private List<Repuesto> repuestos = new ArrayList<>();

    // Los presupuestos son parte de la orden: se limpian al borrar la reparación.
    // (Los cobros NO: son historial/caja y se protegen en el service.)
    @OneToMany(mappedBy = "reparacion", cascade = CascadeType.ALL, orphanRemoval = true)
    @JsonIgnore
    @Builder.Default
    private List<Presupuesto> presupuestos = new ArrayList<>();

    @CreatedDate
    @Column(updatable = false)
    private LocalDateTime createdAt;

    @LastModifiedDate
    private LocalDateTime updatedAt;

    /** Suma de los repuestos (precio × cantidad). Fuente única de verdad del total. */
    @Transient
    public BigDecimal calcularTotalRepuestos() {
        if (repuestos == null) {
            return BigDecimal.ZERO;
        }
        return repuestos.stream()
                .map(r -> (r.getPrecio() == null ? BigDecimal.ZERO : r.getPrecio())
                        .multiply(BigDecimal.valueOf(Math.max(1, r.getCantidad()))))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /**
     * Bandera roja (§2): equipo con cuenta activa y el cliente no conoce las credenciales.
     * Puede no poder entregarse activado tras la reparación.
     */
    @Transient
    public boolean isRiesgoCuentaSinCredenciales() {
        return tieneCuentaVinculada != null
                && tieneCuentaVinculada != CuentaVinculada.NINGUNA
                && !clienteConoceCredenciales;
    }

    /** ¿La garantía sigue vigente en {@code hoy} (el día del negocio)? Hay fin de garantía y aún no pasó. */
    @Transient
    public boolean isGarantiaVigente(LocalDate hoy) {
        return garantiaFin != null && !hoy.isAfter(garantiaFin);
    }

    /**
     * ¿Los repuestos se cobran en este estado? No en CANCELADO: una orden cancelada debe solo el cargo
     * por revisión. Única fuente de esta regla (total, total proyectado y resumen digital).
     */
    public static boolean cobraRepuestos(EstadoReparacion estado) {
        return estado != EstadoReparacion.CANCELADO;
    }

    /**
     * Mano de obra que se cobra hoy: en CANCELADO, el cargo por revisión ({@code precioFinal}, 0 si falta);
     * en el resto, precioFinal ?? precioEstimado ?? 0.
     */
    @Transient
    public BigDecimal calcularManoDeObra() {
        if (estado == EstadoReparacion.CANCELADO) {
            return precioFinal != null ? precioFinal : BigDecimal.ZERO;
        }
        return precioFinal != null ? precioFinal
                : (precioEstimado != null ? precioEstimado : BigDecimal.ZERO);
    }

    /** Total que debería la orden en {@code estado} con esta mano de obra (repuestos solo si se cobran ahí). */
    @Transient
    public BigDecimal calcularTotalEn(EstadoReparacion estado, BigDecimal manoDeObra) {
        return cobraRepuestos(estado) ? manoDeObra.add(calcularTotalRepuestos()) : manoDeObra;
    }

    /** Total a cobrar hoy: mano de obra más los repuestos, si en este estado se cobran. */
    @Transient
    public BigDecimal calcularTotal() {
        return calcularTotalEn(estado, calcularManoDeObra());
    }
}
