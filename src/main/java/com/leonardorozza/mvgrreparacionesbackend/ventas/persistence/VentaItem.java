package com.leonardorozza.mvgrreparacionesbackend.ventas.persistence;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Articulo;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

/** One line of a sale, with the name, price and cost of that moment. Never changes. */
@Entity
@Table(name = "venta_items")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class VentaItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "venta_id", nullable = false)
    private Venta venta;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "taller_id", nullable = false)
    private Taller taller;

    @Column(nullable = false)
    private int posicion;

    /** null for a loose item: it was never in the inventory and moves no stock. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "articulo_id")
    private Articulo articulo;

    @Column(nullable = false, length = 120)
    private String nombre;

    @Column(nullable = false)
    private int cantidad;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal precio;

    /** Unit cost in pesos; null = unknown, never zero. */
    @Column(precision = 10, scale = 2)
    private BigDecimal costo;

    public BigDecimal subtotal() {
        return precio.multiply(BigDecimal.valueOf(cantidad));
    }
}
