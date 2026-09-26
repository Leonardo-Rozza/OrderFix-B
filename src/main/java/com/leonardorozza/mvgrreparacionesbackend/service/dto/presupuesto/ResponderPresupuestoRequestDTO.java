package com.leonardorozza.mvgrreparacionesbackend.service.dto.presupuesto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record ResponderPresupuestoRequestDTO(@NotNull @Positive Long presupuestoId) { }
