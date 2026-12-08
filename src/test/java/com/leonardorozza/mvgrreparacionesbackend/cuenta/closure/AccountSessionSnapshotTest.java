package com.leonardorozza.mvgrreparacionesbackend.cuenta.closure;

import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.UserRole;
import com.leonardorozza.mvgrreparacionesbackend.persistence.projection.AccountSessionSnapshot;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountSessionSnapshotTest {
    private static final Instant NOW = Instant.parse("2026-09-12T14:00:00Z");
    private static final String HASH = "synthetic-bcrypt-hash-never-logged";

    @Test void diagnosticsNeverExposeCredentialsOrIdentity() {
        var snapshot = open(UserRole.USER, true);
        assertThat(snapshot.toString()).isEqualTo("AccountSessionSnapshot[redacted]")
                .doesNotContain(HASH, "snapshot@example.test");
    }

    @Test void principalFromSnapshotMatchesThePrincipalBuiltFromTheManagedUser() {
        var user = managed(UserRole.ADMIN, true);
        var fromUser = new AuthenticatedUserPrincipal(user, NOW);
        var fromSnapshot = AuthenticatedUserPrincipal.fromSnapshot(AccountSessionSnapshot.fromUser(user), NOW);
        assertThat(fromSnapshot.getUsername()).isEqualTo(fromUser.getUsername());
        assertThat(fromSnapshot.getPassword()).isEqualTo(fromUser.getPassword());
        assertThat(fromSnapshot.getUserId()).isEqualTo(fromUser.getUserId());
        assertThat(fromSnapshot.getTallerId()).isEqualTo(fromUser.getTallerId());
        assertThat(fromSnapshot.getTokenVersion()).isEqualTo(fromUser.getTokenVersion());
        assertThat(fromSnapshot.isEmailVerificado()).isEqualTo(fromUser.isEmailVerificado());
        assertThat(fromSnapshot.getWorkshopAccessMode()).isEqualTo(fromUser.getWorkshopAccessMode())
                .isEqualTo(WorkshopClosureAccess.Mode.OPERATIVE);
        assertThat(fromSnapshot.getAuthorities()).isEqualTo(fromUser.getAuthorities());
        assertThatThrownBy(() -> AuthenticatedUserPrincipal.fromSnapshot(null, NOW)).isInstanceOf(NullPointerException.class);
    }

    @Test void scalarClosurePolicyKeepsRestrictedGraceAndFailsClosedOnIncompleteState() {
        var schedule = WorkshopClosurePolicy.scheduleAt(NOW.minus(WorkshopClosurePolicy.RESTORATION_WINDOW).plusSeconds(120));
        OffsetDateTime confirmed = schedule.confirmedAt().atOffset(ZoneOffset.UTC);
        OffsetDateTime reversible = schedule.reversibleUntil().atOffset(ZoneOffset.UTC);
        OffsetDateTime deletion = schedule.deletionExpectedBy().atOffset(ZoneOffset.UTC);
        var restricted = new AccountSessionSnapshot(7L, "name", "snapshot@example.test", HASH, UserRole.ADMIN, true, true, 3,
                9L, true, "RESTRINGIDO", 1, UUID.randomUUID(), confirmed, reversible, deletion);
        assertThat(WorkshopClosureAccess.modeFromSnapshot(restricted, NOW)).isEqualTo(WorkshopClosureAccess.Mode.RESTRICTED);
        assertThat(WorkshopClosureAccess.modeFromSnapshot(restricted, reversible.toInstant())).isEqualTo(WorkshopClosureAccess.Mode.DENIED);
        assertThat(WorkshopClosureAccess.modeFromSnapshot(null, NOW)).isEqualTo(WorkshopClosureAccess.Mode.DENIED);
        assertThat(WorkshopClosureAccess.modeFromSnapshot(restricted, null)).isEqualTo(WorkshopClosureAccess.Mode.DENIED);
        var employee = new AccountSessionSnapshot(7L, "name", "snapshot@example.test", HASH, UserRole.USER, true, true, 3,
                9L, true, "RESTRINGIDO", 1, UUID.randomUUID(), confirmed, reversible, deletion);
        assertThat(WorkshopClosureAccess.modeFromSnapshot(employee, NOW)).isEqualTo(WorkshopClosureAccess.Mode.DENIED);
        var withoutWorkshop = AccountSessionSnapshot.fromUser(User.builder().id(7L).role(UserRole.ADMIN).active(true).build());
        assertThat(withoutWorkshop.tallerId()).isNull();
        assertThat(WorkshopClosureAccess.modeFromSnapshot(withoutWorkshop, NOW)).isEqualTo(WorkshopClosureAccess.Mode.DENIED);
    }

    private static AccountSessionSnapshot open(UserRole role, boolean active) {
        return AccountSessionSnapshot.fromUser(managed(role, active));
    }

    private static User managed(UserRole role, boolean active) {
        var workshop = Taller.builder().id(9L).nombre("Snapshot").activo(true).build();
        return User.builder().id(7L).username("name").email("snapshot@example.test").password(HASH).role(role)
                .active(active).emailVerificado(true).tokenVersion(3).taller(workshop).build();
    }
}
