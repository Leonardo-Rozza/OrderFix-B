package com.leonardorozza.mvgrreparacionesbackend.photos;

import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import com.leonardorozza.mvgrreparacionesbackend.photos.storage.PrivatePhotoStorage;
import com.leonardorozza.mvgrreparacionesbackend.shared.OnDemandWorker;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import javax.sql.DataSource;
import java.time.Duration;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="photos.private.enabled",havingValue="true")
public class PrivatePhotoConfiguration {
    private static final Logger LOG = LoggerFactory.getLogger(PrivatePhotoConfiguration.class);
    @Bean(destroyMethod="close")
    PrivatePhotoService privatePhotoService(DataSource dataSource, PrivatePhotoStorage storage,
            @Value("${photos.private.retention:P1825D}") String retention) {
        var manager = new DataSourceTransactionManager(dataSource);
        manager.setRollbackOnCommitFailure(false);
        return new PrivatePhotoServiceImpl(new JdbcTemplate(dataSource), manager, storage, Duration.parse(retention).getSeconds());
    }
    @Bean(destroyMethod="close") Cleanup privatePhotoCleanup(PrivatePhotoService service) {
        Cleanup cleanup = new Cleanup(service);
        service.onCleanupNeeded(cleanup::planWithin);
        return cleanup;
    }
    /** Runs on demand: a new intention, a failed deletion or the next expiry. It never polls while idle. */
    static final class Cleanup implements AutoCloseable {
        private static final Duration STARTUP_DELAY = Duration.ofSeconds(60);
        private static final Duration PLANNING_RETRY = Duration.ofSeconds(60);
        private final PrivatePhotoService service;
        private final OnDemandWorker scheduler;
        Cleanup(PrivatePhotoService service) {
            this.service=service;
            scheduler = new OnDemandWorker("ordenfix-photo-cleanup", STARTUP_DELAY, PLANNING_RETRY, this::run, service::nextCleanupIn);
        }
        void planWithin(Duration delay) { scheduler.planWithin(delay); }
        boolean hasPlannedPass() { return scheduler.hasPlannedPass(); }
        void run() {
            // Each pass is bounded and preserves pending identities for the next attempt.
            try { service.cleanup(); } catch(RuntimeException failure) { warnUnexpectedFailure(failure); }
        }
        @Override public void close() { scheduler.close(); }
    }
    private static void warnUnexpectedFailure(RuntimeException failure) {
        var context = MDC.getCopyOfContextMap();
        MDC.clear();
        try {
            LOG.warn("PRIVATE_PHOTO_CLEANUP_UNEXPECTED_FAILURE: {}", FailureCause.of(failure));
        } catch (RuntimeException loggingFailure) {
            // A failed signal must not stop later passes; never attempt recursive logging.
        } finally {
            MDC.clear();
            if (context != null) MDC.setContextMap(context);
        }
    }

}
