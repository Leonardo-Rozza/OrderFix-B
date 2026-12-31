package com.leonardorozza.mvgrreparacionesbackend.service.dto.usuario;

import com.leonardorozza.mvgrreparacionesbackend.service.dto.validation.Texto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.UserRole;
import io.swagger.v3.oas.annotations.media.Schema;
import com.leonardorozza.mvgrreparacionesbackend.shared.EmailNormalizer;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Actualización parcial de un empleado. El estado puede cambiarse; el rol es
 * inmutable y sólo se conserva temporalmente para detectar clientes antiguos.
 */
@Data
public class ActualizarUsuarioRequestDTO {

    /**
     * Compatibilidad temporal. Repetir el rol actual es un no-op; intentar
     * cambiarlo se rechaza.
     */
    @Schema(
            description = "Campo legacy: repetir el rol actual es un no-op; cambiarlo se rechaza.",
            deprecated = true)
    private UserRole role;

    private Boolean active;

    /** Nombre visible; editable en cualquier empleado. */
    @Size(max = 50)
    @Pattern(regexp = ".*\\S.*", message = "El nombre no puede estar vacío.")
    @Texto
    private String username;

    /** Solo mientras el empleado sigue pendiente (sin confirmar el email); reenvía la invitación. */
    @Email
    @Size(max = 120)
    @Texto
    private String email;

    public void setEmail(String email) {
        this.email = EmailNormalizer.normalize(email);
    }
}
