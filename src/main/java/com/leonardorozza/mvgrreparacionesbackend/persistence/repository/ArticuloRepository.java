package com.leonardorozza.mvgrreparacionesbackend.persistence.repository;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Articulo;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface ArticuloRepository extends JpaRepository<Articulo, Long> {

    Optional<Articulo> findByIdAndTallerId(Long id, Long tallerId);

    /** One query for the articles behind a repair's parts (cost suggestions in the profit view). */
    @Query("SELECT a FROM Articulo a WHERE a.id IN :ids AND a.taller.id = :tallerId")
    List<Articulo> findAllByIdsAndTallerId(@Param("ids") Collection<Long> ids, @Param("tallerId") Long tallerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Articulo a WHERE a.id = :id AND a.taller.id = :tallerId")
    Optional<Articulo> findByIdAndTallerIdForUpdate(
            @Param("id") Long id, @Param("tallerId") Long tallerId);

    @Query("""
            SELECT a FROM Articulo a
            WHERE a.taller.id = :tallerId
              AND a.activo = :activo
              AND (:patron IS NULL
                   OR LOWER(function('translate', a.nombre, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', a.sku, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!')
            """)
    Page<Articulo> search(
            @Param("tallerId") Long tallerId, @Param("activo") boolean activo,
            @Param("patron") String patron, Pageable pageable);

    @Query("""
            SELECT a FROM Articulo a
            WHERE a.taller.id = :tallerId AND a.activo = true AND a.stockMinimo > 0 AND a.stock <= a.stockMinimo
            ORDER BY a.stock ASC
            """)
    List<Articulo> findStockBajo(@Param("tallerId") Long tallerId);

    @Query("""
            SELECT COUNT(a) FROM Articulo a
            WHERE a.taller.id = :tallerId AND a.activo = true AND a.stockMinimo > 0 AND a.stock <= a.stockMinimo
            """)
    long countStockBajo(@Param("tallerId") Long tallerId);
}
