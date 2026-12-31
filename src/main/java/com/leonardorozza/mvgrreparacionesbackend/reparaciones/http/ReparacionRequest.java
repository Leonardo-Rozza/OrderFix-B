package com.leonardorozza.mvgrreparacionesbackend.reparaciones.http;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.SinEmojis;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.CuentaVinculada;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Alta y edición de una orden. {@code tecnicoId} distingue tres casos que el servicio necesita:
 * ausente en el JSON ({@code null}: no tocar el técnico), {@code "tecnicoId": null}
 * ({@link TecnicoAsignado#NINGUNO}: quitarlo) y un ID (asignarlo).
 */
public record ReparacionRequest(
        @NotNull Long equipoId,
        @NotBlank @Size(max = 255) @Texto(renglones = true) String descripcionProblema,
        EstadoReparacion estado,
        @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal precioEstimado,
        @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal precioFinal,
        LocalDate fechaIngreso,
        LocalDate fechaEstimadaEntrega,
        LocalDate fechaEntrega,
        // ----- Orden de trabajo ampliada (todo opcional) -----
        @Size(max = 60) @SinEmojis String patronDesbloqueo,
        @Size(max = 20) @SinEmojis String pinDesbloqueo,
        @Size(max = 255) @Texto String accesorios,
        @Size(max = 500) @Texto(renglones = true) String condicionesIngreso,
        @Size(max = 1000) @Texto(renglones = true) String observaciones,
        // ----- Flags de riesgo del ingreso (todo opcional; default false / NINGUNA) -----
        Boolean mojado,
        Boolean trabajoEnPlaca,
        Boolean noTesteableAlIngreso,
        Boolean tieneBloqueoPantalla,
        /** NINGUNA | ICLOUD | GOOGLE | OTRA (null = NINGUNA). */
        CuentaVinculada tieneCuentaVinculada,
        Boolean clienteConoceCredenciales,
        /** ID del usuario del taller asignado como técnico (ver la nota de la clase). */
        TecnicoAsignado tecnicoId,
        /** Fotos del equipo con su momento (la subida la hace el front a su storage). */
        @Valid List<FotoRequest> fotos,
        /** Fecha/hora de conformidad de entrega (opcional; si no, se setea al pasar a ENTREGADO). */
        LocalDateTime fechaConformidadEntrega,
        /** Días de garantía (opcional; si no, el default del backend al entregar). */
        @Min(0) @Max(value = 3650, message = "La garantía máxima es de 3650 días.") Integer garantiaDias,
        @Size(max = 1000) @Texto(renglones = true) String garantiaCondiciones
) {

    /**
     * Los flags ausentes o nulos valen false (Jackson no inyecta el default de un primitivo ausente
     * en un record).
     */
    public ReparacionRequest {
        mojado = Boolean.TRUE.equals(mojado);
        trabajoEnPlaca = Boolean.TRUE.equals(trabajoEnPlaca);
        noTesteableAlIngreso = Boolean.TRUE.equals(noTesteableAlIngreso);
        tieneBloqueoPantalla = Boolean.TRUE.equals(tieneBloqueoPantalla);
        clienteConoceCredenciales = Boolean.TRUE.equals(clienteConoceCredenciales);
    }

    public boolean hasTecnicoId() {
        return tecnicoId != null;
    }

    /** ID del técnico pedido; {@code null} si se pidió quitarlo o no vino. */
    public Long tecnicoIdOrNull() {
        return tecnicoId == null ? null : tecnicoId.id();
    }

    /** Sin credenciales: un record las mostraría en logs. */
    @Override
    public String toString() {
        return "ReparacionRequest[equipoId=" + equipoId + ", estado=" + estado + "]";
    }
}
