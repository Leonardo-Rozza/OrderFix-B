package com.leonardorozza.mvgrreparacionesbackend.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Retail dollar rate (seller average) published on a day. Global reference data, not workshop data. */
@Entity
@Table(name = "dolar_cotizacion")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class CotizacionDolar {

    @Id
    private LocalDate fecha;

    @Column(nullable = false, precision = 6, scale = 2)
    private BigDecimal valor;

    @Column(name = "actualizado_at", nullable = false)
    private LocalDateTime actualizadoAt;
}
