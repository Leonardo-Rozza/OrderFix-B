package com.leonardorozza.mvgrreparacionesbackend.reparaciones;

import com.leonardorozza.mvgrreparacionesbackend.clientes.ClienteService;
import com.leonardorozza.mvgrreparacionesbackend.clientes.ClienteService.ClienteIngreso;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.equipos.EquipoService;
import com.leonardorozza.mvgrreparacionesbackend.equipos.persistence.Equipo;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.TallerRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.GarantiaReclamoRequest;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.IngresoRapidoRequest;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.IngresoRapidoResponse;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.ReparacionRequest;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.ReparacionResponse;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.ReparacionRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.PlanLimitService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Set;

/** Alta de órdenes: completa, carga rápida (cliente + equipo + orden) y reclamo en garantía. */
@Service
@RequiredArgsConstructor
@Transactional
public class ReparacionCreacionService {

    private final ReparacionRepository reparacionRepository;
    private final EquipoService equipoService;
    private final ClienteService clienteService;
    private final TallerRepository tallerRepository;
    private final JdbcTemplate jdbc;
    private final TenantService tenantService;
    private final PlanLimitService planLimitService;
    private final ReparacionCampos campos;
    private final ReparacionAssembler assembler;

    /** Estados con los que puede nacer una orden; el resto se alcanza con transiciones. */
    private static final Set<EstadoReparacion> ESTADOS_INICIALES = Set.of(
            EstadoReparacion.INGRESADO, EstadoReparacion.EN_DIAGNOSTICO, EstadoReparacion.EN_PROCESO);

    private static final SecureRandom RANDOM = new SecureRandom();
    // Sin caracteres ambiguos (O/0, I/1) para dictarlo por teléfono
    private static final String ALFABETO = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    public ReparacionResponse crear(ReparacionRequest request) {
        campos.requireNoNewLegacyPhotos(request.fotos(), java.util.List.of());
        requireEstadoInicial(request.estado());
        Long tallerId = tenantService.currentTallerId();

        // Gating freemium: respeta el tope del plan / suscripción vigente
        planLimitService.registrarUsoReparacion(tallerId);

        Equipo equipo = equipoService.obtenerEntidad(request.equipoId());

        Reparacion reparacion = ReparacionMapper.toEntity(request);
        reparacion.setEquipo(equipo);
        reparacion.setTaller(tenantService.currentTallerRef());

        // Si el usuario no envía estado → equipo recién ingresado
        if (request.estado() == null) {
            reparacion.setEstado(EstadoReparacion.INGRESADO);
        }
        if (reparacion.getFechaIngreso() == null) {
            reparacion.setFechaIngreso(campos.hoy());
        }
        // Cuenta vinculada: default NINGUNA si no vino.
        reparacion.setTieneCuentaVinculada(request.tieneCuentaVinculada() != null
                ? request.tieneCuentaVinculada() : CuentaVinculada.NINGUNA);
        reparacion.setNumeroOrden(generarNumeroOrden(tallerId));
        reparacion.setTecnico(campos.resolverTecnico(request.tecnicoIdOrNull(), null, tallerId));
        if (reparacion.getFotos() == null) {
            reparacion.setFotos(new ArrayList<>());
        }
        reparacion.getFotos().addAll(campos.mapFotos(request.fotos()));
        reparacion.setCodigoSeguimiento(generarCodigoSeguimiento());

        Reparacion guardada = reparacionRepository.save(reparacion);
        campos.actualizarCredenciales(guardada, request.patronDesbloqueo(), request.pinDesbloqueo(), false);

        return assembler.responder(guardada);
    }

    public IngresoRapidoResponse crearIngresoRapido(IngresoRapidoRequest request) {
        requireEstadoInicial(request.estado());
        Long tallerId = tenantService.currentTallerId();

        // Mismo criterio que al editar: asignar técnico es cosa del titular. Se resuelve antes
        // de consumir cupo del plan y de crear nada, para fallar sin haber tocado datos.
        User tecnico = campos.resolverTecnico(request.tecnicoId(), null, tallerId);

        // Gating freemium: respeta el tope del plan / suscripción vigente
        planLimitService.registrarUsoReparacion(tallerId);

        // 1) Cliente: si ya existe uno con ese teléfono en el taller, lo reutilizamos
        //    (evita duplicados); si no, lo creamos con los datos mínimos.
        ClienteIngreso ingreso = clienteService.obtenerOCrearPorTelefono(
                request.clienteNombre(), request.clienteApellido(), request.clienteTelefono());

        // 2) Equipo nuevo bajo ese cliente
        Equipo equipo = equipoService.crearParaCliente(
                request.equipoMarca(), request.equipoModelo(), request.equipoTipo(), ingreso.cliente());

        // 3) Reparación
        Reparacion reparacion = new Reparacion();
        reparacion.setDescripcionProblema(request.descripcionProblema());
        reparacion.setPrecioEstimado(request.precioEstimado());
        reparacion.setPrecioFinal(request.precioFinal());
        reparacion.setEstado(request.estado() != null ? request.estado() : EstadoReparacion.INGRESADO);
        reparacion.setFechaIngreso(request.fechaIngreso() != null ? request.fechaIngreso() : campos.hoy());
        reparacion.setFechaEstimadaEntrega(request.fechaEstimadaEntrega());
        reparacion.setAccesorios(request.accesorios());
        reparacion.setCondicionesIngreso(request.condicionesIngreso());
        reparacion.setObservaciones(request.observaciones());
        reparacion.setMojado(request.mojado());
        reparacion.setTrabajoEnPlaca(request.trabajoEnPlaca());
        reparacion.setNoTesteableAlIngreso(request.noTesteableAlIngreso());
        reparacion.setTieneBloqueoPantalla(request.tieneBloqueoPantalla());
        reparacion.setTieneCuentaVinculada(request.tieneCuentaVinculada() != null
                ? request.tieneCuentaVinculada() : CuentaVinculada.NINGUNA);
        reparacion.setClienteConoceCredenciales(request.clienteConoceCredenciales());
        reparacion.setGarantiaDias(request.garantiaDias());
        reparacion.setGarantiaCondiciones(request.garantiaCondiciones());
        reparacion.setTecnico(tecnico);
        reparacion.setCodigoSeguimiento(generarCodigoSeguimiento());
        reparacion.setNumeroOrden(generarNumeroOrden(tallerId));
        reparacion.setEquipo(equipo);
        reparacion.setTaller(tenantService.currentTallerRef());
        Reparacion guardada = reparacionRepository.save(reparacion);
        // Las credenciales se cifran con el ID de la orden: solo se pueden cifrar ya guardada.
        campos.actualizarCredenciales(guardada, request.patronDesbloqueo(), request.pinDesbloqueo(), false);

        return new IngresoRapidoResponse(
                ingreso.cliente().getId(),
                equipo.getId(),
                ingreso.nuevo(),
                assembler.responder(guardada)
        );
    }

    public ReparacionResponse crearReclamoGarantia(Long origenId, GarantiaReclamoRequest request) {
        Long tallerId = tenantService.currentTallerId();
        Reparacion original = reparacionRepository.findByIdAndTallerId(origenId, tallerId)
                .orElseThrow(() -> ReparacionErrores.reparacionNoEncontrada(origenId));

        // Reclamo en garantía: NO consume cupo del plan ni arranca con precio.
        Reparacion reclamo = new Reparacion();
        reclamo.setDescripcionProblema(request.descripcionProblema());
        reclamo.setEstado(EstadoReparacion.INGRESADO);
        reclamo.setFechaIngreso(campos.hoy());
        reclamo.setEquipo(original.getEquipo());
        reclamo.setTaller(tenantService.currentTallerRef());
        reclamo.setEsGarantia(true);
        reclamo.setReparacionOrigenId(original.getId());
        reclamo.setCodigoSeguimiento(generarCodigoSeguimiento());
        reclamo.setNumeroOrden(generarNumeroOrden(tallerId));

        return assembler.responder(reparacionRepository.save(reclamo));
    }

    private static void requireEstadoInicial(EstadoReparacion estado) {
        if (estado != null && !ESTADOS_INICIALES.contains(estado)) {
            throw new BadRequestException(
                    "ESTADO_INICIAL_INVALIDO",
                    "Una reparación nueva solo puede empezar en Ingresado, En diagnóstico o En proceso.");
        }
    }

    private String generarCodigoSeguimiento() {
        String codigo;
        do {
            StringBuilder sb = new StringBuilder(8);
            for (int i = 0; i < 8; i++) {
                sb.append(ALFABETO.charAt(RANDOM.nextInt(ALFABETO.length())));
            }
            codigo = sb.toString();
        } while (reparacionRepository.existsByCodigoSeguimiento(codigo));
        return codigo;
    }

    /**
     * Número de orden correlativo por taller con reinicio anual (ORD-2026-0042).
     * Toma el taller con lock de escritura para que dos ingresos simultáneos no
     * repitan el número; el correlativo reinicia al cambiar de año.
     */
    private String generarNumeroOrden(Long tallerId) {
        Taller taller = tallerRepository.findByIdForUpdate(tallerId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "TALLER_NO_ENCONTRADO", "Taller no encontrado con ID: " + tallerId));

        // The lock does not refresh an already managed Taller. Read only the counter
        // from the same transaction, preserving pending subscription changes.
        OrderCounter counter = jdbc.queryForObject("""
                SELECT anio_secuencia_orden, secuencia_orden FROM talleres WHERE id = ?
                """, (row, index) -> new OrderCounter(row.getObject("anio_secuencia_orden", Integer.class),
                row.getInt("secuencia_orden")), tallerId);
        int anio = campos.hoy().getYear();
        int secuencia = (counter.year() != null && counter.year() == anio) ? counter.sequence() + 1 : 1;

        taller.setAnioSecuenciaOrden(anio);
        taller.setSecuenciaOrden(secuencia);
        tallerRepository.save(taller);

        return String.format("ORD-%d-%04d", anio, secuencia);
    }

    private record OrderCounter(Integer year, int sequence) { }
}
