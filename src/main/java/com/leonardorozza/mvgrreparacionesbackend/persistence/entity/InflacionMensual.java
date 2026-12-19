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

/** Monthly inflation in percent, keyed by the first day of the month. Global reference data, not workshop data. */
@Entity
@Table(name = "inflacion_mensual")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class InflacionMensual {

    @Id
    private LocalDate mes;

    @Column(nullable = false, precision = 6, scale = 2)
    private BigDecimal valor;

    @Column(name = "actualizado_at", nullable = false)
    private LocalDateTime actualizadoAt;
}
