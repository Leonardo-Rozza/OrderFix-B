package com.leonardorozza.mvgrreparacionesbackend.service.dto.validation;

import com.leonardorozza.mvgrreparacionesbackend.shared.Textos;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Text without emojis or control characters, which is stored exactly as it was written: the PIN and the pattern that
 * unlock a device. Any other text uses {@link Texto}, which also cleans it.
 */
@Documented
@Constraint(validatedBy = SinEmojis.Validador.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.ANNOTATION_TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface SinEmojis {

    String MENSAJE = "Acá va solo texto, sin emojis.";

    String message() default MENSAJE;

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validador implements ConstraintValidator<SinEmojis, String> {
        @Override
        public boolean isValid(String valor, ConstraintValidatorContext context) {
            return valor == null || !Textos.tieneEmojis(valor)
                    && valor.chars().noneMatch(letra -> Character.isISOControl(letra) && letra != '\n');
        }
    }
}
