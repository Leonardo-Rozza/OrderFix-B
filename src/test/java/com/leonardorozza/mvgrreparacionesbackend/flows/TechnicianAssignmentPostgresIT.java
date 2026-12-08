package com.leonardorozza.mvgrreparacionesbackend.flows;

import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;

import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.PortBinding;
import com.github.dockerjava.api.model.Ports;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.UserSecurityStateLock;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Reuses the HTTP contract against the migrated schema and verifies target-state locking. */
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class TechnicianAssignmentPostgresIT extends TechnicianAssignmentTests {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(TestPostgres.IMAGE)
            .withDatabaseName("technician_assignment")
            .withUsername("synthetic_owner").withPassword("synthetic_password")
            .withCreateContainerCmdModifier(command -> command.getHostConfig().withPortBindings(
                    new PortBinding(Ports.Binding.bindIp("127.0.0.1"), ExposedPort.tcp(5432))));

    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private UserRepository users;
    @Autowired private UserSecurityStateLock securityStateLock;
    @Autowired private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void configurePostgres(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.PostgreSQLDialect");
    }

    @Test
    void assignmentWaitsForTargetDeactivationAndRejectsCommittedInactiveState() throws Exception {
        Fixture f = fixture();
        var before = current(f);
        assertThat(before.path("tecnicoId").isNull()).isTrue();
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var ownerPid = new AtomicInteger();
        var executor = Executors.newFixedThreadPool(2);
        try {
            var deactivation = executor.submit(() -> new TransactionTemplate(transactionManager)
                    .executeWithoutResult(transaction -> {
                        var target = users.findById(f.technician()).orElseThrow();
                        securityStateLock.refreshAndLock(target);
                        target.setActive(false);
                        users.saveAndFlush(target);
                        ownerPid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                        locked.countDown();
                        try {
                            if (!release.await(20, TimeUnit.SECONDS)) {
                                throw new AssertionError("Timed out waiting to commit synthetic deactivation");
                            }
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException(interrupted);
                        }
                    }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).as("target row locked before assignment").isTrue();
            var body = body(f);
            body.put("tecnicoId", f.technician());
            body.put("descripcionProblema", "Rejected concurrent diagnosis");
            var assignment = executor.submit(() -> authPut(url(f), f.admin(), json(body)));
            long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
            boolean waiting = false;
            while (System.nanoTime() < deadline && !assignment.isDone()) {
                waiting = Boolean.TRUE.equals(jdbc.queryForObject("""
                        SELECT EXISTS (
                            SELECT 1 FROM pg_stat_activity
                            WHERE datname = current_database()
                              AND wait_event_type = 'Lock'
                              AND query ILIKE '%users%'
                              AND ? = ANY(pg_blocking_pids(pid))
                        )
                        """, Boolean.class, ownerPid.get()));
                if (waiting) break;
                Thread.sleep(25);
            }
            assertThat(waiting).as("assignment demonstrably waits for the deactivation transaction").isTrue();
            release.countDown();
            deactivation.get(10, TimeUnit.SECONDS);
            assignment.get(10, TimeUnit.SECONDS).andExpect(status().isNotFound());
            assertThat(current(f)).isEqualTo(before);
            assertThat(users.findById(f.technician()).orElseThrow().getActive()).isFalse();
        } finally {
            release.countDown();
            executor.shutdown();
            if (!executor.awaitTermination(20, TimeUnit.SECONDS)) {
                executor.shutdownNow();
                assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).as("race workers terminated").isTrue();
            }
        }
    }
}
