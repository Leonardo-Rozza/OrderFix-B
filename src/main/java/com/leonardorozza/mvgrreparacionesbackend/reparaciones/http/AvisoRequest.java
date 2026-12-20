package com.leonardorozza.mvgrreparacionesbackend.reparaciones.http;

import com.leonardorozza.mvgrreparacionesbackend.reparaciones.CanalAviso;
import jakarta.validation.constraints.NotNull;

public record AvisoRequest(@NotNull(message = "Indicá cómo le avisaste al cliente.") CanalAviso canal) {
}
