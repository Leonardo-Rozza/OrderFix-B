package com.leonardorozza.mvgrreparacionesbackend.reparaciones.http;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.SinEmojis;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.CuentaVinculada;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import com.leonardorozza.mvgrreparacionesbackend.equipos.EquipoTipo;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.TelefonoValido;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Carga rápida de una reparación en el mostrador: crea (o reutiliza) el cliente,
 * crea el equipo y la reparación de una sola vez con los datos imprescindibles.
 *
 * <p>Todo lo que sigue a los datos mínimos es opcional y se aplica en la misma transacción,
 * con las mismas reglas que el alta y la edición de una reparación: así una orden completa
 * se crea en un solo request y nunca queda a medias.
 */
public record IngresoRapidoRequest(
        // ----- Cliente (mínimo) -----
        @NotBlank @Size(max = 60) @Texto String clienteNombre,
        /** Opcional en la carga rápida; se puede completar luego. */
        @Size(max = 60) @Texto String clienteApellido,
        @NotBlank @Size(max = 20) @TelefonoValido @Texto String clienteTelefono,
        // ----- Equipo (mínimo) -----
        @NotBlank @Size(max = 60) @Texto String equipoMarca,
        @NotBlank @Size(max = 60) @Texto String equipoModelo,
        /** Optional: no category is inferred from brand, model or customer data. */
        EquipoTipo equipoTipo,
        // ----- Reparación (mínimo) -----
        @NotBlank @Size(max = 255) @Texto(renglones = true) String descripcionProblema,
        /** Opcional. */
        @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal precioEstimado,
        // ----- Detalles de la orden (todo opcional) -----
        /** Solo INGRESADO, EN_DIAGNOSTICO o EN_PROCESO; null = INGRESADO. */
        EstadoReparacion estado,
        @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal precioFinal,
        /** null = hoy. */
        LocalDate fechaIngreso,
        LocalDate fechaEstimadaEntrega,
        @Size(max = 60) @SinEmojis String patronDesbloqueo,
        @Size(max = 20) @SinEmojis String pinDesbloqueo,
        @Size(max = 255) @Texto String accesorios,
        @Size(max = 500) @Texto(renglones = true) String condicionesIngreso,
        @Size(max = 1000) @Texto(renglones = true) String observaciones,
        Boolean mojado,
        Boolean trabajoEnPlaca,
        Boolean noTesteableAlIngreso,
        Boolean tieneBloqueoPantalla,
        /** NINGUNA | ICLOUD | GOOGLE | OTRA (null = NINGUNA). */
        CuentaVinculada tieneCuentaVinculada,
        Boolean clienteConoceCredenciales,
        /** Técnico asignado: solo lo puede fijar el titular, igual que al editar. */
        Long tecnicoId,
        @Min(0) @Max(value = 3650, message = "La garantía máxima es de 3650 días.") Integer garantiaDias,
        @Size(max = 1000) @Texto(renglones = true) String garantiaCondiciones
) {

    /**
     * Los flags ausentes o nulos valen false (Jackson no inyecta el default de un primitivo ausente
     * en un record).
     */
    public IngresoRapidoRequest {
        mojado = Boolean.TRUE.equals(mojado);
        trabajoEnPlaca = Boolean.TRUE.equals(trabajoEnPlaca);
        noTesteableAlIngreso = Boolean.TRUE.equals(noTesteableAlIngreso);
        tieneBloqueoPantalla = Boolean.TRUE.equals(tieneBloqueoPantalla);
        clienteConoceCredenciales = Boolean.TRUE.equals(clienteConoceCredenciales);
    }

    /** Sin credenciales: un record las mostraría en logs. */
    @Override
    public String toString() {
        return "IngresoRapidoRequest[clienteTelefono=" + clienteTelefono + ", equipoMarca=" + equipoMarca
                + ", equipoModelo=" + equipoModelo + "]";
    }
}
