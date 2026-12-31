package com.leonardorozza.mvgrreparacionesbackend.service.dto.usuario;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.UserRole;
import com.leonardorozza.mvgrreparacionesbackend.shared.EmailNormalizer;
import com.leonardorozza.mvgrreparacionesbackend.shared.PasswordBytes;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Alta de un empleado del taller. Los empleados siempre se crean como USER.
 */
@Data
public class CrearUsuarioRequestDTO {

    @NotBlank
    @Size(max = 50)
    @Texto
    private String username;

    @NotBlank
    @Email
    @Size(max = 120)
    @Texto
    private String email;

    /**
     * Legacy: ya no se pide. Sin contraseña el empleado recibe una invitación por email y elige la suya.
     * Si un cliente anterior todavía la envía, se conserva el alta antigua (contraseña del titular).
     */
    @Schema(description = "Campo legacy: omitilo; el empleado elige su contraseña al aceptar la invitación.",
            deprecated = true)
    @Size(min = 6)
    @PasswordBytes
    private String password;

    public void setEmail(String email) {
        this.email = EmailNormalizer.normalize(email);
    }

    /**
     * Compatibilidad temporal con clientes anteriores. Puede omitirse o enviarse
     * como USER; ADMIN se rechaza porque el titular del taller es único.
     */
    @Schema(
            description = "Campo legacy: puede omitirse o enviarse como USER; ADMIN se rechaza.",
            allowableValues = "USER",
            deprecated = true)
    private UserRole role;
}
