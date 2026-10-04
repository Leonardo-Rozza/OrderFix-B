package com.leonardorozza.mvgrreparacionesbackend.service.dto.reparacion;

/** Stored delivery truth and current server-authorized retry eligibility, without customer or bearer data. */
public record RepairReadyEmailStatusDTO(String estado, boolean reintentable) {}
