package com.leonardorozza.mvgrreparacionesbackend.photos.storage;

import org.apache.commons.logging.Log;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.logging.DeferredLogFactory;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.util.StringUtils;

import java.util.Map;
import java.util.stream.Stream;

/**
 * Photos switched on with no storage at all start switched off, so an optional feature cannot keep the whole
 * application down. A partial or invalid configuration still stops the start: someone is setting it up.
 */
public final class PhotosWithoutStorageEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {
    private static final String FLAG = "photos.private.enabled";
    private final Log log;

    public PhotosWithoutStorageEnvironmentPostProcessor(DeferredLogFactory logs) {
        this.log = logs.getLog(getClass());
    }

    @Override
    public int getOrder() {
        // After ConfigData, so application.properties and the platform variables are already available.
        return Ordered.LOWEST_PRECEDENCE;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        boolean storage = Stream.of("account-id", "bucket", "access-key-id", "secret-access-key")
                .anyMatch(name -> StringUtils.hasText(environment.getProperty("photos.private.r2." + name)));
        if (storage || !"true".equals(environment.getProperty(FLAG))) return;
        environment.getPropertySources().addFirst(new MapPropertySource("photosWithoutStorage", Map.of(FLAG, "false")));
        log.warn("Fotos apagadas: PHOTOS_PRIVATE_ENABLED está en true pero faltan R2_ACCOUNT_ID, R2_BUCKET, "
                + "R2_ACCESS_KEY_ID y R2_SECRET_ACCESS_KEY.");
    }
}
