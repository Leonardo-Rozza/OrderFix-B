package com.leonardorozza.mvgrreparacionesbackend.service.dto.inventario;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSetter;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

@Data
public class ArticuloRequestDTO {

    @NotBlank
    @Size(max = 120)
    private String nombre;

    @Size(max = 255)
    private String descripcion;

    @Size(max = 60)
    private String sku;

    @NotNull
    @PositiveOrZero
    @Digits(integer = 8, fraction = 2)
    private BigDecimal precio;

    /** Unit cost, honoured for ADMIN only; a cost sent by an employee is ignored. */
    @PositiveOrZero
    @Digits(integer = 8, fraction = 2)
    private BigDecimal costo;

    /**
     * Unit cost in dollars, honoured for ADMIN only. Absent = keep the stored cost currency; an explicit null
     * switches the article to pesos. A cost in pesos next to one in dollars is a 400.
     */
    @PositiveOrZero
    @Digits(integer = 4, fraction = 2)
    private BigDecimal costoUsd;

    @JsonIgnore
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean costoUsdPresent;

    // Only the actual property can mark presence; JSON cannot write the marker.
    @JsonSetter("costoUsd")
    public void setCostoUsd(BigDecimal costoUsd) {
        this.costoUsd = costoUsd;
        this.costoUsdPresent = true;
    }

    public boolean hasCostoUsd() {
        return costoUsdPresent;
    }

    /** Stock inicial (solo al crear; luego se ajusta con /ajuste). */
    @PositiveOrZero
    private Integer stock;

    @PositiveOrZero
    private Integer stockMinimo;
}
