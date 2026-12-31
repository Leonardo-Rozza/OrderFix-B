package com.leonardorozza.mvgrreparacionesbackend.service.dto.repuesto;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.inventario.ArticuloRequestDTO;
import jakarta.validation.constraints.Max;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSetter;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class RepuestoRequestDTO {


    @NotBlank
    @Size(max = 120)
    @Texto
    private String nombre;

    @Size(max = 255)
    @Texto(renglones = true)
    private String descripcion;

    @NotNull
    @PositiveOrZero
    @Digits(integer = 8, fraction = 2)
    private BigDecimal precio;

    private Long reparacionId; // puede ser null si se carga sin asignar todavía

    /** Si se enlaza a un artículo del inventario, se descuenta su stock. */
    private Long articuloId;

    /** Cantidad usada (default 1). */
    @Positive
    @Max(ArticuloRequestDTO.STOCK_MAXIMO)
    private Integer cantidad;

    /** Unit cost, honoured for ADMIN only. Absent = take the article's / keep; explicit null clears it. */
    @PositiveOrZero
    @Digits(integer = 8, fraction = 2)
    private BigDecimal costo;

    @JsonIgnore
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean costoPresent;

    @JsonIgnore
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean articuloIdPresent;

    @JsonIgnore
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean cantidadPresent;

    // Only the actual properties can mark presence; JSON cannot write the markers.
    @JsonSetter("articuloId")
    public void setArticuloId(Long articuloId) {
        this.articuloId = articuloId;
        this.articuloIdPresent = true;
    }

    @JsonSetter("cantidad")
    public void setCantidad(Integer cantidad) {
        this.cantidad = cantidad;
        this.cantidadPresent = true;
    }

    @JsonSetter("costo")
    public void setCosto(BigDecimal costo) {
        this.costo = costo;
        this.costoPresent = true;
    }

    public boolean hasCosto() {
        return costoPresent;
    }

    public boolean hasArticuloId() {
        return articuloIdPresent;
    }

    public boolean hasCantidad() {
        return cantidadPresent;
    }
}
