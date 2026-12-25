package com.leonardorozza.mvgrreparacionesbackend.cuenta.export;

import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import com.leonardorozza.mvgrreparacionesbackend.cuenta.reauth.ExportReauthenticationService;
import com.leonardorozza.mvgrreparacionesbackend.photos.PrivatePhotoService;
import com.leonardorozza.mvgrreparacionesbackend.shared.OnDemandWorker;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import java.time.Duration;
import java.util.*;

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
    /** Runs on demand: a committed request, a pending retry or the next expiry. */
    static final class Worker implements AutoCloseable {
        private static final Duration STARTUP_DELAY=Duration.ofSeconds(60);
        private static final Duration PLANNING_RETRY=Duration.ofSeconds(60);
        private final ExportJobService service;
        private final ExportWorkPermit permit;
        private final OnDemandWorker scheduler;
        Worker(ExportJobService service,ExportWorkPermit permit) {
            this.service=service; this.permit=permit;
            scheduler=new OnDemandWorker("ordenfix-export-worker",STARTUP_DELAY,PLANNING_RETRY,this::runPass,service::nextPassIn);
        }
        void signal() { scheduler.planWithin(Duration.ZERO); }
        boolean hasPlannedPass() { return scheduler.hasPlannedPass(); }
        void runPass() {
            try (var lease=permit.tryAcquire()) {
                if(lease==null) return;
                try { service.runNext(); } catch(RuntimeException failure) { warnUnexpectedFailure(failure); }
            }
        }
        @Override public void close() { scheduler.close(); }
    }
    public static final class Enabled implements Condition {
        @Override public boolean matches(ConditionContext context,AnnotatedTypeMetadata metadata) {
            String value=context.getEnvironment().getProperty("exports.jobs.enabled");
            if(value!=null && !value.equals("true") && !value.equals("false")) throw new IllegalArgumentException("El indicador de exportaciones requiere true o false exactos.");
            return "true".equals(value);
        }
    }
    private static void warnUnexpectedFailure(RuntimeException failure) {
        var context = MDC.getCopyOfContextMap();
        MDC.clear();
        try {
            LOG.warn("EXPORT_JOB_WORKER_UNEXPECTED_FAILURE: {}", FailureCause.of(failure));
        } catch (RuntimeException loggingFailure) {
            // A failed signal must not stop later passes; never attempt recursive logging.
        } finally {
            MDC.clear();
            if (context != null) MDC.setContextMap(context);
        }
    }

}
