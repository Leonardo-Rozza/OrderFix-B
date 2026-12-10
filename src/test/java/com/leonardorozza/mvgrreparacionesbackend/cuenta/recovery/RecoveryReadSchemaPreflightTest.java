package com.leonardorozza.mvgrreparacionesbackend.cuenta.recovery;

import com.leonardorozza.mvgrreparacionesbackend.cuenta.recovery.RecoveryReadSchemaPreflight.Applied;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Pure Flyway-history rules; the catalog is no longer fingerprinted, so these are the schema guard. */
class RecoveryReadSchemaPreflightTest {
    private static final java.util.SortedSet<Integer> EXPECTED = new TreeSet<>(List.of(1, 2, 3, 10));

    private static List<Applied> applied(String... versions) {
        return java.util.Arrays.stream(versions).map(version -> new Applied(version, true)).toList();
    }

    @Test void exactHistoryIsAccepted() {
        assertThatCode(() -> RecoveryReadSchemaPreflight.verifyHistory(EXPECTED, applied("1", "2", "3", "10")))
                .doesNotThrowAnyException();
    }

    @Test void aMissingLatestMigrationIsRejected() {
        assertThatThrownBy(() -> RecoveryReadSchemaPreflight.verifyHistory(EXPECTED, applied("1", "2", "3")))
                .isInstanceOf(RecoveryReadSchemaPreflight.Rejected.class).hasNoCause();
    }

    @Test void aPendingMigrationBelowTheLatestIsRejected() {
        assertThatThrownBy(() -> RecoveryReadSchemaPreflight.verifyHistory(EXPECTED, applied("1", "3", "10")))
                .isInstanceOf(RecoveryReadSchemaPreflight.Rejected.class);
    }

    @Test void aSchemaNewerThanTheApplicationIsRejected() {
        assertThatThrownBy(() -> RecoveryReadSchemaPreflight.verifyHistory(EXPECTED, applied("1", "2", "3", "10", "11")))
                .isInstanceOf(RecoveryReadSchemaPreflight.Rejected.class);
    }

    @Test void aFailedRowIsRejectedEvenWhenTheVersionIsPresent() {
        var history = List.of(new Applied("1", true), new Applied("2", true), new Applied("3", true),
                new Applied("10", true), new Applied("11", false));
        assertThatThrownBy(() -> RecoveryReadSchemaPreflight.verifyHistory(EXPECTED, history))
                .isInstanceOf(RecoveryReadSchemaPreflight.Rejected.class);
        var failedLatest = List.of(new Applied("1", true), new Applied("2", true), new Applied("3", true),
                new Applied("10", false));
        assertThatThrownBy(() -> RecoveryReadSchemaPreflight.verifyHistory(EXPECTED, failedLatest))
                .isInstanceOf(RecoveryReadSchemaPreflight.Rejected.class);
    }

    @Test void nonNumericOrEmptyHistoryIsRejected() {
        assertThatThrownBy(() -> RecoveryReadSchemaPreflight.verifyHistory(EXPECTED, applied("1", "2", "3", "10", "x")))
                .isInstanceOf(RecoveryReadSchemaPreflight.Rejected.class);
        assertThatThrownBy(() -> RecoveryReadSchemaPreflight.verifyHistory(EXPECTED, List.of()))
                .isInstanceOf(RecoveryReadSchemaPreflight.Rejected.class);
    }

    @Test void applicationMigrationsAreDiscoveredFromTheClasspath() {
        var versions = RecoveryReadSchemaPreflight.applicationVersions();
        assertThat(List.copyOf(versions)).startsWith(1, 2, 3).contains(44);
        long files = java.util.Arrays.stream(scan()).count();
        assertThat(versions).hasSize((int) files);
    }

    private static org.springframework.core.io.Resource[] scan() {
        try { return new PathMatchingResourcePatternResolver().getResources("classpath*:db/migration/V*__*.sql"); }
        catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
    }
}
