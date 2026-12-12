package com.leonardorozza.mvgrreparacionesbackend.service.dto.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jakarta.validation.constraints.Pattern;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Teléfono de contacto: solo dígitos, espacios y {@code + - ( )}, con al menos 6 dígitos.
 * El largo máximo (20, el de la columna) se declara aparte con {@code @Size}.
 * {@code null} es válido: la obligatoriedad la decide {@code @NotBlank}.
 */
@Documented
@Constraint(validatedBy = {})
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Pattern(regexp = TelefonoValido.REGEX,
        message = "debe tener solo números, espacios y los símbolos + - ( ), con al menos 6 dígitos")
public @interface TelefonoValido {

    String REGEX = "^(?=(?:[^0-9]*[0-9]){6})[0-9 +\\-()]+$";

    String message() default "teléfono inválido";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
