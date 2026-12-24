package com.leonardorozza.mvgrreparacionesbackend.reportes;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/** First whole day with stock history in production (V53). Before it "no movement" means "not recorded". */
@Component
record InicioHistorial(
        @Value("${app.reportes.inicio-historial:2026-12-16}") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dia) {
}
