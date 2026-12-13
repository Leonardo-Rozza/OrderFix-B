package com.leonardorozza.mvgrreparacionesbackend.reparaciones.http;

import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Técnico pedido en el JSON. Existe para que el servicio distinga un {@code tecnicoId} ausente
 * (el componente del request queda {@code null}: no tocar el técnico) de {@code "tecnicoId": null}
 * ({@link #NINGUNO}: quitarlo); un ID numérico asigna ese técnico.
 */
@JsonDeserialize(using = TecnicoAsignado.Deserializer.class)
public record TecnicoAsignado(Long id) {

    public static final TecnicoAsignado NINGUNO = new TecnicoAsignado(null);

    static final class Deserializer extends ValueDeserializer<TecnicoAsignado> {
        @Override
        public TecnicoAsignado deserialize(JsonParser parser, DeserializationContext context) {
            return new TecnicoAsignado(context.readValue(parser, Long.class));
        }

        @Override
        public TecnicoAsignado getNullValue(DeserializationContext context) {
            return NINGUNO;
        }

        /** Propiedad ausente: sin valor, para que no se confunda con un null explícito. */
        @Override
        public Object getAbsentValue(DeserializationContext context) {
            return null;
        }
    }
}
