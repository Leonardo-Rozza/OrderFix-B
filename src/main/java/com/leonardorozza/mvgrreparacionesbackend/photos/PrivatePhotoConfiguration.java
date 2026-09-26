package com.leonardorozza.mvgrreparacionesbackend.photos;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import com.leonardorozza.mvgrreparacionesbackend.legal.manifest.persistence.LegalPrivatePhotoOperations;
import com.leonardorozza.mvgrreparacionesbackend.photos.storage.PrivatePhotoStorage;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="photos.private.enabled",havingValue="true")
public class PrivatePhotoConfiguration {
    private static final Logger LOG = LoggerFactory.getLogger(PrivatePhotoConfiguration.class);
    @Bean(destroyMethod="close")
    PrivatePhotoService privatePhotoService(Environment environment, PrivatePhotoStorage storage) {
        return LegalPrivatePhotoOperations.open(environment,storage);
    }
    @Bean Cleanup privatePhotoCleanup(PrivatePhotoService service) { return new Cleanup(service); }
    static final class Cleanup {
        private final PrivatePhotoService service;
        Cleanup(PrivatePhotoService service) { this.service=service; }
        @Scheduled(fixedDelay=60_000,initialDelay=60_000)
        void run() {
            // Each pass is bounded and preserves pending identities for the next attempt.
            try { service.cleanup(); } catch(RuntimeException failure) { warnUnexpectedFailure(); }
        }
    }
    private static void warnUnexpectedFailure() {
        var context = MDC.getCopyOfContextMap();
        MDC.clear();
        try {
            LOG.warn("PRIVATE_PHOTO_CLEANUP_UNEXPECTED_FAILURE");
        } catch (RuntimeException loggingFailure) {
            // A failed signal must not stop later passes; never attempt recursive logging.
        } finally {
            MDC.clear();
            if (context != null) MDC.setContextMap(context);
        }
    }

}
