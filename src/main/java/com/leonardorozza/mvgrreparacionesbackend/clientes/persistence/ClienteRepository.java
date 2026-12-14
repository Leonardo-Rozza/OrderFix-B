package com.leonardorozza.mvgrreparacionesbackend.clientes.persistence;

import com.leonardorozza.mvgrreparacionesbackend.clientes.persistence.Cliente;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ClienteRepository extends JpaRepository<Cliente, Long> {

    List<Cliente> findAllByTallerId(Long tallerId);

    Optional<Cliente> findByIdAndTallerId(Long id, Long tallerId);

    boolean existsByIdAndTallerId(Long id, Long tallerId);

    boolean existsByTelefonoAndTallerId(String telefono, Long tallerId);

    Optional<Cliente> findByTelefonoAndTallerId(String telefono, Long tallerId);

    @Query("""
            SELECT c FROM Cliente c
            WHERE c.taller.id = :tallerId
              AND (:patron IS NULL
                   OR LOWER(function('translate', c.nombre, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', c.apellido, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!'
                   OR c.telefono LIKE :patron ESCAPE '!')
            """)
    Page<Cliente> search(@Param("tallerId") Long tallerId, @Param("patron") String patron, Pageable pageable);
}
