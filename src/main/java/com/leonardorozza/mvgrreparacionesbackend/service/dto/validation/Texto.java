package com.leonardorozza.mvgrreparacionesbackend.service.dto.validation;

import com.fasterxml.jackson.annotation.JacksonAnnotationsInside;
import com.leonardorozza.mvgrreparacionesbackend.shared.Textos;
import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.BeanProperty;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Text that a person writes in a form. Reading the JSON takes out invisible characters and long blanks, so the limits
 * count what is really stored; emojis are refused, because dropping them in silence would change what was written.
 * The maximum length is declared apart with {@code @Size}.
 */
@Documented
@JacksonAnnotationsInside
@JsonDeserialize(using = Texto.Lector.class)
@SinEmojis
@Constraint(validatedBy = {})
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface Texto {

    /** The field has several lines: line breaks are kept, with at most one empty line in a row. */
    boolean renglones() default false;

    String message() default SinEmojis.MENSAJE;

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    final class Lector extends ValueDeserializer<String> {

        private final boolean renglones;

        public Lector() {
            this(false);
        }

        private Lector(boolean renglones) {
            this.renglones = renglones;
        }

        @Override
        public ValueDeserializer<?> createContextual(DeserializationContext context, BeanProperty property) {
            Texto texto = property == null ? null : property.getAnnotation(Texto.class);
            return new Lector(texto != null && texto.renglones());
        }

        @Override
        public String deserialize(JsonParser parser, DeserializationContext context) {
            String valor = context.readValue(parser, String.class);
            return renglones ? Textos.enRenglones(valor) : Textos.enUnRenglon(valor);
        }
    }
}
