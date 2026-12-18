package com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums;

/** Tipo de token de cuenta enviado por email. */
public enum TipoAuthToken {
    RESET_PASSWORD,
    VERIFICACION_EMAIL,
    /** Invitación de empleado: elige su contraseña y confirma el email (7 días, un solo uso). */
    INVITACION
}
