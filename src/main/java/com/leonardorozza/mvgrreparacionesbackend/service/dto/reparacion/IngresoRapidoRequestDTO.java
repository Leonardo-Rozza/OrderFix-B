package com.leonardorozza.mvgrreparacionesbackend.service.dto.reparacion;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.CuentaVinculada;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EquipoTipo;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoReparacion;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.TelefonoValido;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.ToString;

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
@Data
public class IngresoRapidoRequestDTO {

    // ----- Cliente (mínimo) -----
    @NotBlank
    @Size(max = 60)
    private String clienteNombre;

    /** Opcional en la carga rápida; se puede completar luego. */
    @Size(max = 60)
    private String clienteApellido;

    @NotBlank
    @Size(max = 20)
    @TelefonoValido
    private String clienteTelefono;

    // ----- Equipo (mínimo) -----
    @NotBlank
    @Size(max = 60)
    private String equipoMarca;

    @NotBlank
    @Size(max = 60)
    private String equipoModelo;

    /** Optional: no category is inferred from brand, model or customer data. */
    private EquipoTipo equipoTipo;

    // ----- Reparación (mínimo) -----
    @NotBlank
    @Size(max = 255)
    private String descripcionProblema;

    /** Opcional. */
    @PositiveOrZero
    @Digits(integer = 8, fraction = 2)
    private BigDecimal precioEstimado;

    // ----- Detalles de la orden (todo opcional) -----

    /** Solo INGRESADO, EN_DIAGNOSTICO o EN_PROCESO; null = INGRESADO. */
    private EstadoReparacion estado;

    @PositiveOrZero
    @Digits(integer = 8, fraction = 2)
    private BigDecimal precioFinal;

    /** null = hoy. */
    private LocalDate fechaIngreso;

    private LocalDate fechaEstimadaEntrega;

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

    private boolean mojado;
    private boolean trabajoEnPlaca;
    private boolean noTesteableAlIngreso;
    private boolean tieneBloqueoPantalla;
    /** NINGUNA | ICLOUD | GOOGLE | OTRA (null = NINGUNA). */
    private CuentaVinculada tieneCuentaVinculada;
    private boolean clienteConoceCredenciales;

    /** Técnico asignado: solo lo puede fijar el titular, igual que al editar. */
    private Long tecnicoId;

    @Min(0)
    private Integer garantiaDias;

    @Size(max = 1000)
    private String garantiaCondiciones;
}
