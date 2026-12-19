package com.leonardorozza.mvgrreparacionesbackend.persistence.entity;

import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

@Entity
@Table(name = "repuestos")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Repuesto {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String nombre;

    @Column(length = 255)
    private String descripcion;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal precio;

    /** Cantidad usada (descuenta del stock si está enlazado a un artículo). */
    @Column(nullable = false)
    @Builder.Default
    private int cantidad = 1;

    /** Unit cost the workshop paid; a snapshot taken when linked to an article. null = unknown, never zero. */
    @Column(precision = 10, scale = 2)
    private BigDecimal costo;

    /** Artículo del inventario del que se descontó stock (opcional). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "articulo_id")
    private Articulo articulo;

    /** true once the stock of this part went back to its article (order cancelled); never returned twice. */
    @Column(name = "stock_devuelto", nullable = false)
    @Builder.Default
    private boolean stockDevuelto = false;

    @ManyToOne
    @JoinColumn(name = "reparacion_id")
    private Reparacion reparacion;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "taller_id", nullable = false)
    @JsonIgnore
    private Taller taller;
}

