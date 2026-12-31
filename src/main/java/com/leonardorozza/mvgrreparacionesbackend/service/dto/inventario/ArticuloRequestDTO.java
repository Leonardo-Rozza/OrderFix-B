package com.leonardorozza.mvgrreparacionesbackend.service.dto.inventario;

import jakarta.validation.constraints.Max;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.leonardorozza.mvgrreparacionesbackend.shared.Textos;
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

    /** Units an article can have, also the limit of the Excel import. */
    public static final int STOCK_MAXIMO = 1_000_000;

    @NotBlank
    @Size(max = 120)
    @Texto
    private String nombre;

    @Size(max = 255)
    @Texto(renglones = true)
    private String descripcion;

    @Size(max = 60)
    @Texto
    private String sku;

    /** Absent on an edit = keep the stored one (a page loaded before this field existed); null or blank clears it. */
    @Size(max = 40)
    @Texto
    private String categoria;

    @JsonIgnore
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean categoriaPresent;

    @JsonSetter("categoria")
    public void setCategoria(String categoria) {
        this.categoria = Textos.limpiarEspacios(categoria);
        this.categoriaPresent = true;
    }

    public boolean hasCategoria() {
        return categoriaPresent;
    }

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
    @Max(STOCK_MAXIMO)
    private Integer stock;

    @PositiveOrZero
    @Max(STOCK_MAXIMO)
    private Integer stockMinimo;
}
