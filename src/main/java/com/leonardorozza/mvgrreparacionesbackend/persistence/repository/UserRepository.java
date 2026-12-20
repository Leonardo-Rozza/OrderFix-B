package com.leonardorozza.mvgrreparacionesbackend.persistence.repository;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.UserRole;
import com.leonardorozza.mvgrreparacionesbackend.persistence.projection.AccountSessionSnapshot;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {
    @EntityGraph(attributePaths = "taller")
    Optional<User> findByEmail(String email);

    /** Lectura de emisión de sesión por identidad durable, con estado actual del taller. */
    @EntityGraph(attributePaths = "taller")
    Optional<User> findSessionByIdAndTallerId(Long id, Long tallerId);

    /**
     * Scalar session/account state through an explicit constructor query. Unlike the managed read it
     * never materializes the workshop's subscription, so it needs no paid-column privileges.
     */
    @Query("""
            select new com.leonardorozza.mvgrreparacionesbackend.persistence.projection.AccountSessionSnapshot(
                u.id, u.username, u.email, u.password, u.role, u.active, u.emailVerificado, u.tokenVersion,
                t.id, t.activo, t.cierreEstado, t.cierreVersion, t.cierreReferencia,
                t.cierreConfirmadoEn, t.cierreReversibleHasta, t.cierreEliminacionPrevistaEn)
            from User u join u.taller t
            where u.id = :userId and t.id = :tallerId
            """)
    Optional<AccountSessionSnapshot> findSessionSnapshotByIdAndTallerId(@Param("userId") Long userId,
                                                                      @Param("tallerId") Long tallerId);

    /** The user linked to a Google identity (the stable "sub" claim). */
    @EntityGraph(attributePaths = "taller")
    Optional<User> findByGoogleSub(String googleSub);

    boolean existsByEmail(String email);

    List<User> findAllByTallerId(Long tallerId);

    Optional<User> findByIdAndTallerId(Long id, Long tallerId);

    @EntityGraph(attributePaths = "taller")
    Optional<User> findPerfilByIdAndTallerId(Long id, Long tallerId);

    long countByTallerId(Long tallerId);

    /** The workshop owner (titular): its single active ADMIN. */
    Optional<User> findFirstByTallerIdAndRoleAndActiveTrueOrderByIdAsc(Long tallerId, UserRole role);
}
