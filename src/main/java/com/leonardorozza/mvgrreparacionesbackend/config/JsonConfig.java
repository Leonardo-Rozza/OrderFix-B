package com.leonardorozza.mvgrreparacionesbackend.config;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.DeserializationFeature;

/** Lectura del JSON de la API: una cantidad 2,5 se rechaza; Jackson, por defecto, la guardaba como 2. */
@Configuration
public class JsonConfig {

    @Bean
    JsonMapperBuilderCustomizer enterosSinDecimales() {
        return builder -> builder.disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT);
    }
}
