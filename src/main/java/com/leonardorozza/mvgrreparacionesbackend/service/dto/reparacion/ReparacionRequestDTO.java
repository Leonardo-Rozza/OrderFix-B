package com.leonardorozza.mvgrreparacionesbackend.service.dto.reparacion;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.CuentaVinculada;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoReparacion;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSetter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.Data;
import lombok.ToString;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class ReparacionRequestDTO {

    @NotNull
    private Long equipoId;

    @NotBlank
    @Size(max = 255)
    private String descripcionProblema;

    private EstadoReparacion estado;

    @PositiveOrZero
    @Digits(integer = 8, fraction = 2)
    private BigDecimal precioEstimado;

    @PositiveOrZero
    @Digits(integer = 8, fraction = 2)
    private BigDecimal precioFinal;

    private LocalDate fechaIngreso;

    private LocalDate fechaEstimadaEntrega;

    private LocalDate fechaEntrega;

    // ----- Orden de trabajo ampliada (todo opcional) -----
    @Size(max = 60)
    @ToString.Exclude
    private String patronDesbloqueo;

    @Size(max = 20)
    @ToString.Exclude
    private String pinDesbloqueo;

    @Size(max = 255)
    private String accesorios;

    @Size(max = 500)
    private String condicionesIngreso;

    @Size(max = 1000)
    private String observaciones;

    // ----- Flags de riesgo del ingreso (todo opcional; default false / NINGUNA) -----
    private boolean mojado;
    private boolean trabajoEnPlaca;
    private boolean noTesteableAlIngreso;
    private boolean tieneBloqueoPantalla;
    /** NINGUNA | ICLOUD | GOOGLE | OTRA (null = NINGUNA). */
    private CuentaVinculada tieneCuentaVinculada;
    private boolean clienteConoceCredenciales;

    /** ID del usuario del taller asignado como técnico. */
    private Long tecnicoId;

    @JsonIgnore
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean tecnicoIdPresent;

    /** Only the assignment property itself can mark presence; clients cannot set the marker. */
    @JsonSetter("tecnicoId")
    public void setTecnicoId(Long tecnicoId) {
        this.tecnicoId = tecnicoId;
        this.tecnicoIdPresent = true;
    }

    public boolean hasTecnicoId() {
        return tecnicoIdPresent;
    }

    /** Fotos del equipo con su momento (la subida la hace el front a su storage). */
    @Valid
    private List<FotoDTO> fotos;

    /** Fecha/hora de conformidad de entrega (opcional; si no, se setea al pasar a ENTREGADO). */
    private LocalDateTime fechaConformidadEntrega;

    /** Días de garantía (opcional; si no, el default del backend al entregar). */
    @Min(0)
    private Integer garantiaDias;

    @Size(max = 1000)
    private String garantiaCondiciones;
}
