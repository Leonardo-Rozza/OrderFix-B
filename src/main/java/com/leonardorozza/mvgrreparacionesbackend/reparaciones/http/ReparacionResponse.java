package com.leonardorozza.mvgrreparacionesbackend.reparaciones.http;

import com.leonardorozza.mvgrreparacionesbackend.equipos.EquipoTipo;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoPago;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.CuentaVinculada;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public record ReparacionResponse(
        Long id,
        Long equipoId,
        // Denormalizado (para listados autocontenidos)
        String equipoMarca,
        String equipoModelo,
        EquipoTipo equipoTipo,
        Long clienteId,
        String clienteNombre,
        String clienteApellido,
        String clienteTelefono,
        String descripcionProblema,
        EstadoReparacion estado,
        BigDecimal precioEstimado,
        BigDecimal precioFinal,
        LocalDate fechaIngreso,
        LocalDate fechaEstimadaEntrega,
        LocalDate fechaEntrega,
        /** Código público de seguimiento (para compartir con el cliente). */
        String codigoSeguimiento,
        /** Número de orden mostrable (correlativo por taller, ej: ORD-2026-0042). */
        String numeroOrden,
        // ----- Flags de riesgo del ingreso -----
        boolean mojado,
        boolean trabajoEnPlaca,
        boolean noTesteableAlIngreso,
        boolean tieneBloqueoPantalla,
        CuentaVinculada tieneCuentaVinculada,
        boolean clienteConoceCredenciales,
        /** Derivada: cuenta activa + cliente no conoce credenciales → puede no entregarse activado. */
        boolean riesgoCuentaSinCredenciales,
        // ----- Orden de trabajo ampliada -----
        String accesorios,
        String condicionesIngreso,
        String observaciones,
        Long tecnicoId,
        String tecnicoNombre,
        List<FotoResponse> fotos,
        /** Fecha/hora en que el cliente retiró conforme (null si todavía no se entregó). */
        LocalDateTime fechaConformidadEntrega,
        // ----- Garantía -----
        Integer garantiaDias,
        LocalDate garantiaInicio,
        LocalDate garantiaFin,
        String garantiaCondiciones,
        /** Derivado: hay garantiaFin y todavía no pasó. */
        boolean garantiaVigente,
        /** Esta reparación es un retrabajo en garantía (no cobra ni consume cupo). */
        boolean esGarantia,
        /** Si es reclamo en garantía, ID de la reparación original. */
        Long reparacionOrigenId,
        /** Suma de los precios de los repuestos asociados. */
        BigDecimal totalRepuestos,
        /** Total a cobrar: mano de obra (precioFinal ?? precioEstimado ?? 0) + repuestos; en CANCELADO, solo el cargo por revisión. */
        BigDecimal total,
        // ----- Estado de pago (dimensión independiente del estado de reparación) -----
        /** Suma de los cobros activos registrados (los anulados no cuentan). */
        BigDecimal cobrado,
        /** Saldo pendiente = max(0, total - cobrado). */
        BigDecimal saldo,
        /** Importe cobrado por encima del total. Sólo puede existir en datos históricos. */
        BigDecimal excedente,
        /** Señal prioritaria: si es true, debe mostrarse antes que el estado PAGADO compatible. */
        boolean requiereRevision,
        /** Derivado de total vs cobrado: SIN_COBRAR | PARCIAL | PAGADO. */
        EstadoPago estadoPago,
        // ----- Reglas de negocio para la UI (derivadas del estado y del historial) -----
        /** false si la orden está cerrada (Entregado, Cancelado, Abandonado): no se edita ni cambian sus fotos. */
        boolean editable,
        /** true solo si la orden se puede borrar: Ingresado, sin cobros, presupuestos ni repuestos. */
        boolean eliminable,
        /** Estados a los que se puede pasar desde el actual (sin incluir el actual). */
        List<EstadoReparacion> transicionesPermitidas
) {
}
