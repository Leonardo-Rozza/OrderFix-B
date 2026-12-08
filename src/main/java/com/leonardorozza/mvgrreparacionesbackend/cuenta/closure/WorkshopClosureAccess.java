package com.leonardorozza.mvgrreparacionesbackend.cuenta.closure;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.UserRole;
import com.leonardorozza.mvgrreparacionesbackend.persistence.projection.AccountSessionSnapshot;
import java.time.Instant;

/** Access derives from current durable workshop state; neither JWT claims nor subscription flags decide it. */
public final class WorkshopClosureAccess {
    public enum Mode { OPERATIVE, RESTRICTED, DENIED }
    private WorkshopClosureAccess() { }

    public static Mode mode(User user, Instant now) {
        if (user == null) return Mode.DENIED;
        return modeFromSnapshot(AccountSessionSnapshot.fromUser(user), now);
    }

    /** The one closure policy; managed users are converted to the same scalar view before deciding. */
    public static Mode modeFromSnapshot(AccountSessionSnapshot state, Instant now) {
        if (state == null || now == null || state.userId() == null || state.userId() <= 0
                || !Boolean.TRUE.equals(state.active()) || state.tokenVersion() < 0
                || state.role() == null || state.tallerId() == null) return Mode.DENIED;
        if (state.tallerId() <= 0 || !Boolean.TRUE.equals(state.tallerActivo()) || state.cierreVersion() < 0) return Mode.DENIED;
        if ("ABIERTO".equals(state.cierreEstado())) return Mode.OPERATIVE;
        if (!"RESTRINGIDO".equals(state.cierreEstado()) || state.role() != UserRole.ADMIN
                || !Boolean.TRUE.equals(state.emailVerificado()) || state.cierreVersion() == 0
                || state.cierreReferencia() == null || state.cierreConfirmadoEn() == null
                || state.cierreReversibleHasta() == null || state.cierreEliminacionPrevistaEn() == null) {
            return Mode.DENIED;
        }
        try {
            var schedule = new WorkshopClosurePolicy.Schedule(state.cierreConfirmadoEn().toInstant(),
                    state.cierreReversibleHasta().toInstant(), state.cierreEliminacionPrevistaEn().toInstant());
            return schedule.canRestoreAt(now) ? Mode.RESTRICTED : Mode.DENIED;
        } catch (IllegalArgumentException invalidState) {
            return Mode.DENIED;
        }
    }
}
