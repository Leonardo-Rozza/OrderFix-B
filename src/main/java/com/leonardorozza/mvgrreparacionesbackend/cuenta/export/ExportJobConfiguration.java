package com.leonardorozza.mvgrreparacionesbackend.cuenta.export;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import com.leonardorozza.mvgrreparacionesbackend.cuenta.reauth.ExportReauthenticationService;
import com.leonardorozza.mvgrreparacionesbackend.photos.PrivatePhotoService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

/** Opt-in: no key generation, external side effects, or jobs enabled by a default environment. */
@Configuration(proxyBeanMethods=false)
@Conditional(ExportJobConfiguration.Enabled.class)
public class ExportJobConfiguration {
    private static final Logger LOG = LoggerFactory.getLogger(ExportJobConfiguration.class);
    @Bean ExportArtifactCodec exportArtifactCodec(Environment env) {
        try {
            int active=Integer.parseInt(env.getRequiredProperty("exports.jobs.active-key-version"));
            String[] versions=env.getRequiredProperty("exports.jobs.key-versions").split(",",-1);
            if(versions.length==0 || versions.length>8) throw new IllegalArgumentException();
            Map<Integer,String> keys=new HashMap<>();
            for(String value:versions) {
                if(!value.matches("[1-9][0-9]{0,8}")) throw new IllegalArgumentException();
                int version=Integer.parseInt(value);
                if(keys.put(version,env.getRequiredProperty("exports.jobs.keys.v"+version))!=null) throw new IllegalArgumentException();
            }
            return new ExportArtifactCodec(keys,active);
        } catch(RuntimeException failure) { throw new IllegalArgumentException("La configuración de exportaciones es inválida."); }
    }
    @Bean ExportJobService exportJobService(JdbcTemplate jdbc,PlatformTransactionManager manager,ExportReauthenticationService reauth,
            WorkshopExportSnapshotService snapshots,ExportArtifactCodec codec,ObjectProvider<PrivatePhotoService> photos) {
        return new ExportJobService(jdbc,manager,reauth,snapshots,codec,new ExportPhotoReader(photos::getIfAvailable));
    }
    @Bean(destroyMethod="close") Worker exportJobWorker(ExportJobService service,ExportWorkPermit permit) {
        Worker worker=new Worker(service,permit);
        service.onWorkRequested(worker::signal);
        return worker;
    }
    /**
     * Runs on demand: a committed request, a pending retry or the next expiry. It never polls while idle, because any
     * outbound traffic keeps the hosting service awake. The startup pass recovers what a restart interrupted.
     */
    static final class Worker implements AutoCloseable {
        private static final Duration STARTUP_DELAY=Duration.ofSeconds(60);
        private static final Duration PLANNING_RETRY=Duration.ofSeconds(60);
        private final ScheduledExecutorService executor=Executors.newSingleThreadScheduledExecutor(runnable->{
            Thread thread=new Thread(runnable,"ordenfix-export-worker"); thread.setDaemon(true); return thread;
        });
        private final ExportJobService service;
        private final ExportWorkPermit permit;
        private ScheduledFuture<?> planned;
        Worker(ExportJobService service,ExportWorkPermit permit) {
            this.service=service; this.permit=permit;
            plan(STARTUP_DELAY);
        }
        void signal() { plan(Duration.ZERO); }
        synchronized boolean hasPlannedPass() { return planned!=null; }
        /** Keeps a single planned pass: the earliest one asked for. */
        private synchronized void plan(Duration delay) {
            if(executor.isShutdown()) return;
            if(planned!=null) {
                if(planned.getDelay(TimeUnit.MILLISECONDS)<=delay.toMillis()) return;
                planned.cancel(false);
            }
            planned=executor.schedule(this::runAndPlan,delay.toMillis(),TimeUnit.MILLISECONDS);
        }
        private void runAndPlan() {
            // Cleared before the pass, so a request that arrives meanwhile plans its own.
            synchronized(this) { planned=null; }
            runPass();
            try { service.nextPassIn().ifPresent(this::plan); }
            catch(RuntimeException failure) { plan(PLANNING_RETRY); }
        }
        void runPass() {
            try (var lease=permit.tryAcquire()) {
                if(lease==null) return;
                try { service.runNext(); } catch(RuntimeException failure) { warnUnexpectedFailure(); }
            }
        }
        @Override public synchronized void close() { executor.shutdownNow(); }
    }
    public static final class Enabled implements Condition {
        @Override public boolean matches(ConditionContext context,AnnotatedTypeMetadata metadata) {
            String value=context.getEnvironment().getProperty("exports.jobs.enabled");
            if(value!=null && !value.equals("true") && !value.equals("false")) throw new IllegalArgumentException("El indicador de exportaciones requiere true o false exactos.");
            return "true".equals(value);
        }
    }
    private static void warnUnexpectedFailure() {
        var context = MDC.getCopyOfContextMap();
        MDC.clear();
        try {
            LOG.warn("EXPORT_JOB_WORKER_UNEXPECTED_FAILURE");
        } catch (RuntimeException loggingFailure) {
            // A failed signal must not stop later passes; never attempt recursive logging.
        } finally {
            MDC.clear();
            if (context != null) MDC.setContextMap(context);
        }
    }

}
