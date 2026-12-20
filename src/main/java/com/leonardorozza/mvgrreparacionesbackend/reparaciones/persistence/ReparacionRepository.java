package com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence;

import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface ReparacionRepository extends JpaRepository<Reparacion, Long> {

    /**
     * Customers to notify: an order waiting for the answer to a budget with no notice since it entered its state,
     * or a ready order with no notice newer than the cutoff (none at all, or the last one is old enough to remind).
     * One definition shared by the list and its count, which the dashboard reuses: the numbers cannot drift apart.
     */
    String AVISOS_PENDIENTES = """
            FROM Reparacion r JOIN r.equipo e JOIN e.cliente c
            WHERE r.taller.id = :tallerId
              AND ((r.estado IN :esperando AND NOT EXISTS (
                        SELECT 1 FROM ReparacionAviso a
                        WHERE a.reparacionId = r.id AND a.estado = r.estado AND a.createdAt >= r.estadoDesde))
                OR (r.estado IN :listos AND NOT EXISTS (
                        SELECT 1 FROM ReparacionAviso a
                        WHERE a.reparacionId = r.id AND a.estado = r.estado AND a.createdAt >= r.estadoDesde
                          AND a.createdAt > :corte)))
            """;

    /**
     * The list, one query: each row is [id, numeroOrden, nombre, apellido, telefono, marca, modelo, estado,
     * estadoDesde, last notice since then (null when none)]. Oldest wait first, id breaks ties; unsorted pageable.
     */
    @Query(value = """
            SELECT r.id, r.numeroOrden, c.nombre, c.apellido, c.telefono, e.marca, e.modelo, r.estado, r.estadoDesde,
                   (SELECT MAX(u.createdAt) FROM ReparacionAviso u
                     WHERE u.reparacionId = r.id AND u.estado = r.estado AND u.createdAt >= r.estadoDesde)
            """ + AVISOS_PENDIENTES + " ORDER BY r.estadoDesde ASC, r.id ASC",
            countQuery = "SELECT COUNT(r) " + AVISOS_PENDIENTES)
    Page<Object[]> avisosPendientes(@Param("tallerId") Long tallerId,
                                    @Param("esperando") Collection<EstadoReparacion> esperando,
                                    @Param("listos") Collection<EstadoReparacion> listos,
                                    @Param("corte") LocalDateTime corte,
                                    Pageable pageable);

    @Query("SELECT COUNT(r) " + AVISOS_PENDIENTES)
    long contarAvisosPendientes(@Param("tallerId") Long tallerId,
                                @Param("esperando") Collection<EstadoReparacion> esperando,
                                @Param("listos") Collection<EstadoReparacion> listos,
                                @Param("corte") LocalDateTime corte);

    @EntityGraph(attributePaths = {"equipo", "equipo.cliente"})
    List<Reparacion> findAllByTallerId(Long tallerId);

    /** Export: everything of the workshop, stable order, one query (repuestos and technician fetched with it). */
    @EntityGraph(attributePaths = {"equipo", "equipo.cliente", "tecnico", "repuestos"})
    List<Reparacion> findAllByTallerIdOrderByFechaIngresoAscIdAsc(Long tallerId);

    /** Export: orders whose fecha de ingreso is in [desde, hasta), same order and fetches as the full query. */
    @EntityGraph(attributePaths = {"equipo", "equipo.cliente", "tecnico", "repuestos"})
    @Query("""
            SELECT r FROM Reparacion r
            WHERE r.taller.id = :tallerId AND r.fechaIngreso >= :desde AND r.fechaIngreso < :hasta
            ORDER BY r.fechaIngreso ASC, r.id ASC
            """)
    List<Reparacion> findExportablesEntre(@Param("tallerId") Long tallerId,
                                          @Param("desde") LocalDate desde,
                                          @Param("hasta") LocalDate hasta);

    /** Monthly profit: orders delivered in [desde, hasta) with their parts and equipment in one query. */
    @EntityGraph(attributePaths = {"equipo", "repuestos"})
    @Query("""
            SELECT r FROM Reparacion r
            WHERE r.taller.id = :tallerId
              AND r.estado = com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion.ENTREGADO
              AND r.fechaEntrega >= :desde AND r.fechaEntrega < :hasta
            ORDER BY r.fechaEntrega ASC, r.id ASC
            """)
    List<Reparacion> findEntregadasEntre(@Param("tallerId") Long tallerId,
                                         @Param("desde") LocalDate desde,
                                         @Param("hasta") LocalDate hasta);

    @EntityGraph(attributePaths = {"equipo", "equipo.cliente", "tecnico"})
    Optional<Reparacion> findByIdAndTallerId(Long id, Long tallerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Reparacion r WHERE r.id = :id AND r.taller.id = :tallerId")
    Optional<Reparacion> findByIdAndTallerIdForUpdate(
            @Param("id") Long id, @Param("tallerId") Long tallerId);

    /** Public codes only resolve while their workshop is active. */
    @EntityGraph(attributePaths = {"equipo"})
    Optional<Reparacion> findByCodigoSeguimientoAndTallerActivoTrue(String codigoSeguimiento);

    boolean existsByCodigoSeguimiento(String codigoSeguimiento);

    boolean existsByIdAndTallerId(Long id, Long tallerId);

    boolean existsByEquipoIdAndTallerId(Long equipoId, Long tallerId);

    @EntityGraph(attributePaths = {"equipo", "equipo.cliente", "tecnico"})
    List<Reparacion> findByEstadoAndTallerId(EstadoReparacion estado, Long tallerId, Pageable limite);

    @EntityGraph(attributePaths = {"equipo", "equipo.cliente", "tecnico"})
    List<Reparacion> findByEquipoIdAndTallerId(Long equipoId, Long tallerId, Pageable limite);

    long countByTallerIdAndCreatedAtAfter(Long tallerId, LocalDateTime desde);

    long countByTallerId(Long tallerId);

    long countByTallerIdAndEstado(Long tallerId, EstadoReparacion estado);

    /** Orders per state in one GROUP BY (states with no orders are absent). */
    @Query("SELECT r.estado, COUNT(r) FROM Reparacion r WHERE r.taller.id = :tallerId GROUP BY r.estado")
    List<Object[]> contarPorEstado(@Param("tallerId") Long tallerId);

    /** Still in the workshop (given states) and promised before {@code hoy}. */
    @Query("""
            SELECT COUNT(r) FROM Reparacion r
            WHERE r.taller.id = :tallerId AND r.estado IN :estados
              AND r.fechaEstimadaEntrega IS NOT NULL AND r.fechaEstimadaEntrega < :hoy
            """)
    long contarAtrasadas(@Param("tallerId") Long tallerId,
                         @Param("estados") Collection<EstadoReparacion> estados,
                         @Param("hoy") LocalDate hoy);

    /** Orders in the given states since before the cutoff (estado_desde: when they entered the state). */
    long countByTallerIdAndEstadoInAndEstadoDesdeBefore(
            Long tallerId, Collection<EstadoReparacion> estados, LocalDateTime corte);

    /** Orders awaiting the customer: a still-valid PENDIENTE budget on an order waiting for the answer. */
    @Query("""
            SELECT COUNT(DISTINCT r.id) FROM Presupuesto p JOIN p.reparacion r
            WHERE p.taller.id = :tallerId AND p.estado = com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoPresupuesto.PENDIENTE
              AND (p.validoHasta IS NULL OR p.validoHasta > :ahora)
              AND r.estado IN :estados
            """)
    long contarEsperandoRespuesta(@Param("tallerId") Long tallerId,
                                  @Param("estados") Collection<EstadoReparacion> estados,
                                  @Param("ahora") LocalDateTime ahora);

    /** Ingreso/entrega dates of the orders delivered since {@code desde}. */
    @Query("""
            SELECT r.fechaIngreso, r.fechaEntrega FROM Reparacion r
            WHERE r.taller.id = :tallerId AND r.estado = com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion.ENTREGADO
              AND r.fechaEntrega >= :desde AND r.fechaIngreso IS NOT NULL
            """)
    List<Object[]> fechasDeEntregadasDesde(@Param("tallerId") Long tallerId, @Param("desde") LocalDate desde);

    /**
     * Total of each order delivered in [desde, hasta): labour (precioFinal, else estimate) plus the parts, the
     * same sum {@code Reparacion.calcularTotal()} gives outside CANCELADO.
     */
    @Query("""
            SELECT COALESCE(r.precioFinal, r.precioEstimado, 0)
                   + COALESCE((SELECT SUM(rep.precio * (CASE WHEN rep.cantidad < 1 THEN 1 ELSE rep.cantidad END))
                               FROM Repuesto rep WHERE rep.reparacion = r), 0)
            FROM Reparacion r
            WHERE r.taller.id = :tallerId
              AND r.estado = com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion.ENTREGADO
              AND r.fechaEntrega >= :desde AND r.fechaEntrega < :hasta
            """)
    List<BigDecimal> totalesDeEntregadas(@Param("tallerId") Long tallerId,
                                         @Param("desde") LocalDate desde,
                                         @Param("hasta") LocalDate hasta);

    /** [total, cobrado] of the orders in the given states that still owe money (active cobros only). */
    @Query("""
            SELECT COALESCE(r.precioFinal, r.precioEstimado, 0)
                   + COALESCE((SELECT SUM(rep.precio * (CASE WHEN rep.cantidad < 1 THEN 1 ELSE rep.cantidad END))
                               FROM Repuesto rep WHERE rep.reparacion = r), 0),
                   COALESCE((SELECT SUM(c.monto) FROM Cobro c WHERE c.reparacion = r AND c.anuladoAt IS NULL), 0)
            FROM Reparacion r
            WHERE r.taller.id = :tallerId AND r.estado IN :estados
              AND COALESCE(r.precioFinal, r.precioEstimado, 0)
                   + COALESCE((SELECT SUM(rep.precio * (CASE WHEN rep.cantidad < 1 THEN 1 ELSE rep.cantidad END))
                               FROM Repuesto rep WHERE rep.reparacion = r), 0)
                  > COALESCE((SELECT SUM(c.monto) FROM Cobro c WHERE c.reparacion = r AND c.anuladoAt IS NULL), 0)
            """)
    List<Object[]> totalesConSaldo(@Param("tallerId") Long tallerId,
                                   @Param("estados") Collection<EstadoReparacion> estados);

    /** Open orders per technician (null key = unassigned). */
    @Query("""
            SELECT r.tecnico.id, COUNT(r) FROM Reparacion r
            WHERE r.taller.id = :tallerId AND r.estado NOT IN :cerrados
            GROUP BY r.tecnico.id
            """)
    List<Object[]> activasPorTecnico(@Param("tallerId") Long tallerId,
                                     @Param("cerrados") Collection<EstadoReparacion> cerrados);

    /**
     * Orders finished per technician since {@code desde}: delivered ones by delivery date, ready ones by
     * their last change (updated_at, left as is on purpose: estado_desde would count them from entering the state).
     */
    @Query("""
            SELECT r.tecnico.id, COUNT(r) FROM Reparacion r
            WHERE r.taller.id = :tallerId
              AND ((r.estado = com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion.ENTREGADO
                    AND r.fechaEntrega >= :desdeFecha)
                   OR (r.estado IN :listos AND r.updatedAt >= :desdeHora))
            GROUP BY r.tecnico.id
            """)
    List<Object[]> terminadasPorTecnico(@Param("tallerId") Long tallerId,
                                        @Param("listos") Collection<EstadoReparacion> listos,
                                        @Param("desdeFecha") LocalDate desdeFecha,
                                        @Param("desdeHora") LocalDateTime desdeHora);

    @Query(value = """
            SELECT r FROM Reparacion r
            JOIN FETCH r.equipo e
            JOIN FETCH e.cliente c
            LEFT JOIN FETCH r.tecnico
            WHERE r.taller.id = :tallerId
              AND (:estado IS NULL OR r.estado = :estado)
              AND (:patron IS NULL
                   OR LOWER(r.numeroOrden) LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', r.descripcionProblema, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', c.nombre, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', c.apellido, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!'
                   OR c.telefono LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', e.marca, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', e.modelo, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!')
            """,
            countQuery = """
            SELECT COUNT(r) FROM Reparacion r
            JOIN r.equipo e JOIN e.cliente c
            WHERE r.taller.id = :tallerId
              AND (:estado IS NULL OR r.estado = :estado)
              AND (:patron IS NULL
                   OR LOWER(r.numeroOrden) LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', r.descripcionProblema, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', c.nombre, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', c.apellido, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!'
                   OR c.telefono LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', e.marca, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', e.modelo, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!')
            """)
    Page<Reparacion> search(@Param("tallerId") Long tallerId,
                            @Param("patron") String patron,
                            @Param("estado") EstadoReparacion estado,
                            Pageable pageable);

    @EntityGraph(attributePaths = {"equipo", "equipo.cliente", "tecnico"})
    List<Reparacion> findTop5ByTallerIdOrderByIdDesc(Long tallerId);

    @Query("SELECT r.equipo.id, COUNT(r) FROM Reparacion r WHERE r.equipo.id IN :equipoIds GROUP BY r.equipo.id")
    List<Object[]> countByEquipoIds(@Param("equipoIds") List<Long> equipoIds);

    @Query("""
            SELECT r.equipo.cliente.id, COUNT(r), MAX(r.createdAt)
            FROM Reparacion r WHERE r.equipo.cliente.id IN :clienteIds
            GROUP BY r.equipo.cliente.id
            """)
    List<Object[]> agregadoPorCliente(@Param("clienteIds") List<Long> clienteIds);
}
