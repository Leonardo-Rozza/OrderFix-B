package com.leonardorozza.mvgrreparacionesbackend.persistence.repository;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Articulo;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.inventario.CategoriaArticulosDTO;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface ArticuloRepository extends JpaRepository<Articulo, Long> {

    Optional<Articulo> findByIdAndTallerId(Long id, Long tallerId);

    /** One query for the articles behind a repair's parts (cost suggestions in the profit view). */
    @Query("SELECT a FROM Articulo a WHERE a.id IN :ids AND a.taller.id = :tallerId")
    List<Articulo> findAllByIdsAndTallerId(@Param("ids") Collection<Long> ids, @Param("tallerId") Long tallerId);

    List<Articulo> findAllByTallerIdOrderById(Long tallerId);

    /** The whole inventory for an import: a sale or an edit made meanwhile waits instead of being overwritten. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Articulo a WHERE a.taller.id = :tallerId ORDER BY a.id")
    List<Articulo> findAllByTallerIdForUpdate(@Param("tallerId") Long tallerId);

    @Query("""
            SELECT new com.leonardorozza.mvgrreparacionesbackend.service.dto.inventario.CategoriaArticulosDTO(a.categoria, COUNT(a))
            FROM Articulo a
            WHERE a.taller.id = :tallerId AND a.categoria IS NOT NULL
            GROUP BY a.categoria ORDER BY a.categoria
            """)
    List<CategoriaArticulosDTO> categorias(@Param("tallerId") Long tallerId);

    /** Categories used by the other articles: the ones being edited must not hold on to their own spelling. */
    @Query("SELECT DISTINCT a.categoria FROM Articulo a "
            + "WHERE a.taller.id = :tallerId AND a.categoria IS NOT NULL AND a.id NOT IN :ids ORDER BY a.categoria")
    List<String> categoriasDeOtros(@Param("tallerId") Long tallerId, @Param("ids") Collection<Long> ids);

    /** Writes only the category: loading and saving the articles could overwrite a stock changed meanwhile. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Articulo a SET a.categoria = :categoria, a.updatedAt = :ahora "
            + "WHERE a.taller.id = :tallerId AND a.id IN :ids")
    int asignarCategoria(@Param("tallerId") Long tallerId, @Param("ids") Collection<Long> ids,
                         @Param("categoria") String categoria, @Param("ahora") LocalDateTime ahora);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Articulo a WHERE a.id = :id AND a.taller.id = :tallerId")
    Optional<Articulo> findByIdAndTallerIdForUpdate(
            @Param("id") Long id, @Param("tallerId") Long tallerId);

    @Query("""
            SELECT a FROM Articulo a
            WHERE a.taller.id = :tallerId
              AND a.activo = :activo
              AND (:sinCategoria = false OR a.categoria IS NULL)
              AND (:patron IS NULL
                   OR LOWER(function('translate', a.nombre, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', a.sku, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!')
            """)
    Page<Articulo> search(
            @Param("tallerId") Long tallerId, @Param("activo") boolean activo,
            @Param("sinCategoria") boolean sinCategoria, @Param("patron") String patron, Pageable pageable);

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

    /**
     * Active articles that can be behind: with a cost and a sale price under the largest possible 95 % of the
     * suggestion (cost x factor + 100, before the exact check in Java). Articles that cannot qualify stay in the
     * database. {@code tasa} is zero when there is no dollar rate, which removes the dollar-priced articles.
     */
    @Query("""
            SELECT a FROM Articulo a
            WHERE a.taller.id = :tallerId AND a.activo = true
              AND (a.costo > 0 OR a.costoUsd * :tasa > 0)
              AND a.precio < COALESCE(a.costo, a.costoUsd * :tasa) * :factorTope + :holgura
              AND (:patron IS NULL
                   OR LOWER(function('translate', a.nombre, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!'
                   OR LOWER(function('translate', a.sku, 'áéíóúüñÁÉÍÓÚÜÑàèìòùÀÈÌÒÙ', 'aeiouunAEIOUUNaeiouAEIOU')) LIKE :patron ESCAPE '!')
            """)
    List<Articulo> findPosiblesPreciosAtrasados(
            @Param("tallerId") Long tallerId, @Param("tasa") BigDecimal tasa,
            @Param("factorTope") BigDecimal factorTope, @Param("holgura") BigDecimal holgura,
            @Param("patron") String patron);
}
