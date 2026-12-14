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

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface ReparacionRepository extends JpaRepository<Reparacion, Long> {

    @EntityGraph(attributePaths = {"equipo", "equipo.cliente"})
    List<Reparacion> findAllByTallerId(Long tallerId);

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
