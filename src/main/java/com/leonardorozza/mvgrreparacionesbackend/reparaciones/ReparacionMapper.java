package com.leonardorozza.mvgrreparacionesbackend.reparaciones;

import com.leonardorozza.mvgrreparacionesbackend.equipos.persistence.Equipo;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoPago;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.ReparacionReglas.ReglasOrden;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.FotoResponse;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.AvisoResponse;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.ReparacionDetalleResponse;
import com.leonardorozza.mvgrreparacionesbackend.service.finanzas.GananciaOrden;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.ReparacionRequest;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.ReparacionResponse;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;
import com.leonardorozza.mvgrreparacionesbackend.service.finanzas.EstadoCuentaOrden;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class ReparacionMapper {

    private ReparacionMapper() {
    }

    /**
     * Copia los campos del request. El equipo, el técnico, las fotos, la cuenta vinculada y las
     * credenciales cifradas los resuelve el servicio (validan taller, aplican defaults o cifran).
     */
    public static Reparacion toEntity(ReparacionRequest request) {
        return Reparacion.builder()
                .descripcionProblema(request.descripcionProblema())
                .estado(request.estado())
                .precioEstimado(request.precioEstimado())
                .precioFinal(request.precioFinal())
                .fechaIngreso(request.fechaIngreso())
                .fechaEstimadaEntrega(request.fechaEstimadaEntrega())
                .fechaEntrega(request.fechaEntrega())
                .accesorios(request.accesorios())
                .condicionesIngreso(request.condicionesIngreso())
                .observaciones(request.observaciones())
                .mojado(request.mojado())
                .trabajoEnPlaca(request.trabajoEnPlaca())
                .noTesteableAlIngreso(request.noTesteableAlIngreso())
                .tieneBloqueoPantalla(request.tieneBloqueoPantalla())
                .clienteConoceCredenciales(request.clienteConoceCredenciales())
                .fechaConformidadEntrega(request.fechaConformidadEntrega())
                .garantiaDias(request.garantiaDias())
                .garantiaCondiciones(request.garantiaCondiciones())
                .build();
    }

    /**
     * Arma la respuesta con los datos de la orden, el estado de pago derivado de lo {@code cobrado}
     * y las reglas de UI. Requiere equipo y cliente cargados (fetch join o transacción abierta).
     */
    public static ReparacionResponse toResponse(Reparacion r, BigDecimal cobrado, ReglasOrden reglas, LocalDate hoy) {
        Equipo equipo = r.getEquipo();
        var cliente = equipo.getCliente();
        var tecnico = r.getTecnico();
        BigDecimal total = r.calcularTotal();
        EstadoCuentaOrden cuenta = EstadoCuentaOrden.de(total, cobrado);
        return new ReparacionResponse(
                r.getId(),
                equipo.getId(),
                equipo.getMarca(),
                equipo.getModelo(),
                equipo.getTipo(),
                cliente.getId(),
                cliente.getNombre(),
                cliente.getApellido(),
                cliente.getTelefono(),
                r.getDescripcionProblema(),
                r.getEstado(),
                r.getPrecioEstimado(),
                r.getPrecioFinal(),
                r.getFechaIngreso(),
                r.getFechaEstimadaEntrega(),
                r.getFechaEntrega(),
                r.getCodigoSeguimiento(),
                r.getNumeroOrden(),
                r.isMojado(),
                r.isTrabajoEnPlaca(),
                r.isNoTesteableAlIngreso(),
                r.isTieneBloqueoPantalla(),
                r.getTieneCuentaVinculada(),
                r.isClienteConoceCredenciales(),
                r.isRiesgoCuentaSinCredenciales(),
                r.getAccesorios(),
                r.getCondicionesIngreso(),
                r.getObservaciones(),
                tecnico == null ? null : tecnico.getId(),
                tecnico == null ? null : tecnico.getUsername(),
                fotos(r),
                r.getFechaConformidadEntrega(),
                r.getGarantiaDias(),
                r.getGarantiaInicio(),
                r.getGarantiaFin(),
                r.getGarantiaCondiciones(),
                r.isGarantiaVigente(hoy),
                r.isEsGarantia(),
                r.getReparacionOrigenId(),
                r.calcularTotalRepuestos(),
                total,
                cuenta.cobrado(),
                cuenta.saldo(),
                cuenta.excedente(),
                cuenta.requiereRevision(),
                EstadoPago.de(cuenta.total(), cuenta.cobrado()),
                reglas.editable(),
                reglas.eliminable(),
                reglas.transicionesPermitidas());
    }

    /** Las credenciales descifradas las pasa quien tiene permiso para descifrarlas. */
    public static ReparacionDetalleResponse toDetalle(
            ReparacionResponse orden, String patronDesbloqueo, String pinDesbloqueo, GananciaOrden ganancia,
            AvisoResponse ultimoAviso) {
        return new ReparacionDetalleResponse(orden, patronDesbloqueo, pinDesbloqueo, ganancia, ultimoAviso);
    }

    private static List<FotoResponse> fotos(Reparacion r) {
        if (r.getFotos() == null) {
            return null;
        }
        return r.getFotos().stream().map(f -> new FotoResponse(f.getUrl(), f.getMomento())).toList();
    }
}
