package com.leonardorozza.mvgrreparacionesbackend.equipos.persistence;

import com.leonardorozza.mvgrreparacionesbackend.equipos.persistence.Equipo;
import com.leonardorozza.mvgrreparacionesbackend.equipos.EquipoTipo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface EquipoRepository extends JpaRepository<Equipo, Long> {

    List<Equipo> findAllByTallerId(Long tallerId);

    @EntityGraph(attributePaths = "cliente")
    Optional<Equipo> findByIdAndTallerId(Long id, Long tallerId);

    boolean existsByIdAndTallerId(Long id, Long tallerId);

    boolean existsByClienteIdAndTallerId(Long clienteId, Long tallerId);

    @EntityGraph(attributePaths = "cliente")
    List<Equipo> findByClienteIdAndTallerId(Long clienteId, Long tallerId);

    @Query(value = """
            SELECT e FROM Equipo e
            JOIN FETCH e.cliente c
            WHERE e.taller.id = :tallerId
              AND (:tipo IS NULL OR e.tipo = :tipo)
              AND (:patron IS NULL
                   OR LOWER(function('translate', e.marca, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', e.modelo, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', e.imei, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', c.nombre, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', c.apellido, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!')
            """,
            countQuery = """
            SELECT COUNT(e) FROM Equipo e JOIN e.cliente c
            WHERE e.taller.id = :tallerId
              AND (:tipo IS NULL OR e.tipo = :tipo)
              AND (:patron IS NULL
                   OR LOWER(function('translate', e.marca, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', e.modelo, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', e.imei, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', c.nombre, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', c.apellido, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!')
            """)
    Page<Equipo> search(@Param("tallerId") Long tallerId, @Param("patron") String patron,
                       @Param("tipo") EquipoTipo tipo, Pageable pageable);

    @Query("SELECT e.cliente.id, COUNT(e) FROM Equipo e WHERE e.cliente.id IN :clienteIds GROUP BY e.cliente.id")
    List<Object[]> countByClienteIds(@Param("clienteIds") List<Long> clienteIds);
}
