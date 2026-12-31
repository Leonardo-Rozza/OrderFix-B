package com.leonardorozza.mvgrreparacionesbackend.config;

import java.util.List;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.cfg.MapperBuilder;
import tools.jackson.databind.type.LogicalType;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.DeserializationFeature;

/**
 * Lectura del JSON de la API: cada dato llega con su tipo. Jackson, por defecto, guarda una cantidad 2,5 como 2, toma
 * {@code "12"} como número, {@code ""} como dato vacío y {@code 12} como texto; acá todo eso se rechaza.
 */
@Configuration
public class JsonConfig {

    @Bean
    JsonMapperBuilderCustomizer cadaDatoConSuTipo() {
        return builder -> {
            builder.disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT);
            for (LogicalType numero : List.of(LogicalType.Integer, LogicalType.Float)) {
                rechazar(builder, numero, CoercionInputShape.String, CoercionInputShape.EmptyString, CoercionInputShape.Boolean);
            }
            rechazar(builder, LogicalType.Boolean, CoercionInputShape.String, CoercionInputShape.EmptyString,
                    CoercionInputShape.Integer, CoercionInputShape.Float);
            rechazar(builder, LogicalType.Textual, CoercionInputShape.Integer, CoercionInputShape.Float, CoercionInputShape.Boolean);
            rechazar(builder, LogicalType.Enum, CoercionInputShape.Integer);
        };
    }

    private static void rechazar(MapperBuilder<?, ?> builder, LogicalType tipo, CoercionInputShape... formas) {
        builder.withCoercionConfig(tipo, config -> {
            for (CoercionInputShape forma : formas) config.setCoercion(forma, CoercionAction.Fail);
        });
    }
}
