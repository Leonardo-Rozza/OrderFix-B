package com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence;

import com.leonardorozza.mvgrreparacionesbackend.reparaciones.CanalAviso;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * One time the workshop told the customer about an order, in the state the order had then. Append-only except
 * for the undo of a WHATSAPP or MANUAL notice. Its own table: touching {@code reparaciones} would move updated_at.
 * The database keeps the {@code (reparacion_id, taller_id)} pair consistent and removes the notices with the order.
 */
@Entity
@Table(name = "reparacion_avisos")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReparacionAviso {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "taller_id", nullable = false)
    private Long tallerId;

    @Column(name = "reparacion_id", nullable = false)
    private Long reparacionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private EstadoReparacion estado;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CanalAviso canal;

    @Column(name = "usuario_id")
    private Long usuarioId;

    /** Name snapshot: still shown if the user is removed later. Null for the system (EMAIL). */
    @Column(name = "usuario_nombre", length = 50)
    private String usuarioNombre;

    /** Local time, comparable with {@code Reparacion.estadoDesde}. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
