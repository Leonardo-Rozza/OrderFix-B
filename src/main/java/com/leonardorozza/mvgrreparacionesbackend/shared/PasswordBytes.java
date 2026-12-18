package com.leonardorozza.mvgrreparacionesbackend.shared;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A password BCrypt can hash: at most 72 bytes in UTF-8. Longer input makes the encoder throw, so it is
 * rejected at the edge with the stable code {@code PASSWORD_DEMASIADO_LARGA}.
 */
@Documented
@Constraint(validatedBy = PasswordBytesValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface PasswordBytes {

    int MAX_BYTES = 72;

    String message() default "La contraseña es demasiado larga. Usá hasta 72 caracteres sin acentos ni emojis.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
