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

    List<Cliente> findAllByTallerIdOrderByApellidoAscNombreAscIdAsc(Long tallerId);

    Optional<Cliente> findByIdAndTallerId(Long id, Long tallerId);

    boolean existsByIdAndTallerId(Long id, Long tallerId);

    /**
     * Customers of the taller whose phone has exactly these digits, whatever the formatting
     * (spaces, dashes, parentheses, plus), lowest id first. Backed by the expression index of V54.
     */
    @Query("""
            SELECT c FROM Cliente c
            WHERE c.taller.id = :tallerId
              AND function('regexp_replace', c.telefono, '[^0-9]', '', 'g') = :digitos
            ORDER BY c.id
            """)
    List<Cliente> findByTelefonoDigitos(@Param("tallerId") Long tallerId, @Param("digitos") String digitos);

    /** Ids of the taller's customers using this email, compared ignoring case. */
    @Query("""
            SELECT c.id FROM Cliente c
            WHERE c.taller.id = :tallerId AND LOWER(c.email) = LOWER(:email)
            """)
    List<Long> findIdsByEmailIgnoreCase(@Param("tallerId") Long tallerId, @Param("email") String email);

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
