package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Articulo;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.MovimientoStock;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoMovimientoStock;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.MovimientoStockRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The single place that writes the stock history. Call it right after changing {@code Articulo.stock}, inside
 * the same transaction, so the row commits or rolls back with the change.
 */
@Component
@RequiredArgsConstructor
public class MovimientoStockRecorder {

    private static final int MOTIVO_MAX = 255;

    private final MovimientoStockRepository movimientoRepository;
    private final UserRepository userRepository;

    /**
     * Records one change. {@code articulo} must already hold the resulting stock. A zero delta is not a change
     * and records nothing.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(
            Articulo articulo, TipoMovimientoStock tipo, int delta, String motivo, Reparacion reparacion) {
        if (delta == 0) {
            return;
        }
        User usuario = usuarioActual();
        movimientoRepository.save(MovimientoStock.builder()
                .taller(articulo.getTaller())
                .articulo(articulo)
                .tipo(tipo)
                .delta(delta)
                .stockResultante(articulo.getStock())
                .motivo(normalizar(motivo))
                .reparacion(reparacion)
                .usuario(usuario)
                .usuarioNombre(usuario != null ? usuario.getUsername() : null)
                .build());
    }

    private String normalizar(String motivo) {
        if (motivo == null || motivo.isBlank()) {
            return null;
        }
        String limpio = motivo.strip();
        return limpio.length() > MOTIVO_MAX ? limpio.substring(0, MOTIVO_MAX) : limpio;
    }

    /** The authenticated user, or null when the change has no human behind it. findById hits the session cache. */
    private User usuarioActual() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUserPrincipal principal) {
            return userRepository.findById(principal.getUserId()).orElse(null);
        }
        return null;
    }
}
