package com.leonardorozza.mvgrreparacionesbackend.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.auditing.DateTimeProvider;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/**
 * Habilita @CreatedDate / @LastModifiedDate en las entidades auditadas.
 * <p>
 * Las fechas se truncan a microsegundos, la precisión que guarda PostgreSQL: así la respuesta que se
 * arma con la entidad recién persistida coincide con la que se lee después desde la base (los relojes
 * de la JVM en Linux devuelven nanosegundos).
 */
@Configuration
@EnableJpaAuditing(dateTimeProviderRef = "auditingDateTimeProvider")
public class JpaAuditingConfig {

    @Bean
    public DateTimeProvider auditingDateTimeProvider() {
        return () -> Optional.of(LocalDateTime.now().truncatedTo(ChronoUnit.MICROS));
    }
}
