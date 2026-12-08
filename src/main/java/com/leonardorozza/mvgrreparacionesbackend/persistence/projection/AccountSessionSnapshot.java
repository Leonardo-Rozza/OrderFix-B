package com.leonardorozza.mvgrreparacionesbackend.persistence.projection;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.UserRole;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable scalar view of the durable account and workshop state that session admission needs.
 * It is read by an explicit constructor query, so no managed {@link User} or {@link Taller} graph
 * (and therefore no subscription or financial column) is loaded. Credentials never reach logs:
 * {@link #toString()} is redacted.
 */
public record AccountSessionSnapshot(
        Long userId, String username, String email, String password, UserRole role, Boolean active,
        Boolean emailVerificado, long tokenVersion,
        Long tallerId, Boolean tallerActivo, String cierreEstado, long cierreVersion, UUID cierreReferencia,
        OffsetDateTime cierreConfirmadoEn, OffsetDateTime cierreReversibleHasta,
        OffsetDateTime cierreEliminacionPrevistaEn) {

    /** Copies the scalar state of an already managed user; used to share one closure policy. */
    public static AccountSessionSnapshot fromUser(User user) {
        Objects.requireNonNull(user, "user");
        Taller workshop = user.getTaller();
        return new AccountSessionSnapshot(user.getId(), user.getUsername(), user.getEmail(), user.getPassword(),
                user.getRole(), user.getActive(), user.getEmailVerificado(), user.getTokenVersion(),
                workshop == null ? null : workshop.getId(), workshop == null ? null : workshop.getActivo(),
                workshop == null ? null : workshop.getCierreEstado(),
                workshop == null ? 0L : workshop.getCierreVersion(),
                workshop == null ? null : workshop.getCierreReferencia(),
                workshop == null ? null : workshop.getCierreConfirmadoEn(),
                workshop == null ? null : workshop.getCierreReversibleHasta(),
                workshop == null ? null : workshop.getCierreEliminacionPrevistaEn());
    }

    @Override
    public String toString() {
        return "AccountSessionSnapshot[redacted]";
    }
}
