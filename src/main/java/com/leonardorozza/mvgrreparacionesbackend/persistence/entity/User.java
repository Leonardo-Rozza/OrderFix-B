package com.leonardorozza.mvgrreparacionesbackend.persistence.entity;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.UserRole;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "users")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Nombre visible del usuario (ya no es el identificador de login)
    @Column(nullable = false, length = 50)
    private String username;

    /** BCrypt hash; {@code null} for an account that only signs in with Google (it can create one by resetting). */
    @Column
    @Setter(AccessLevel.NONE)
    private String password;

    /** Stable Google identity ("sub" claim) of the linked Google account; the email may change, this does not. */
    @Column(name = "google_sub", unique = true, length = 255)
    private String googleSub;

    // Identificador de login: único global
    @Column(nullable = false, unique = true)
    private String email;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private UserRole role;   // ADMIN / USER

    @Column(nullable = false)
    @Builder.Default
    private Boolean active = true;

    /** Confirmó su email. Sin confirmar, JwtFilter bloquea todo salvo un conjunto mínimo de rutas (perfil, refresco, baja de acceso). */
    @Column(name = "email_verificado", nullable = false)
    @Builder.Default
    private Boolean emailVerificado = false;

    /** Se incrementa al cambiar credenciales para revocar access tokens ya emitidos. */
    @Column(name = "token_version", nullable = false)
    @Builder.Default
    private long tokenVersion = 0L;

    // Tenant al que pertenece el usuario
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "taller_id", nullable = false)
    private Taller taller;

    /** Actualiza el hash y revoca atómicamente todos los access tokens anteriores. */
    public void cambiarPassword(String nuevoPasswordHash) {
        if (nuevoPasswordHash == null || nuevoPasswordHash.isBlank()) {
            throw new IllegalArgumentException("El hash de contraseña es obligatorio");
        }
        this.password = nuevoPasswordHash;
        this.tokenVersion = Math.addExact(this.tokenVersion, 1L);
    }

    public boolean tienePassword() {
        return password != null && !password.isBlank();
    }

    /**
     * Links the Google identity. Google proves control of the email, so the email counts as verified. When it
     * never was, whoever pre-registered it may know the password: it is removed and the sessions revoked.
     */
    public void vincularGoogle(String sub) {
        if (sub == null || sub.isBlank()) {
            throw new IllegalArgumentException("La identidad de Google es obligatoria");
        }
        if (!Boolean.TRUE.equals(emailVerificado)) {
            this.password = null;
            this.tokenVersion = Math.addExact(this.tokenVersion, 1L);
        }
        this.googleSub = sub;
        this.emailVerificado = true;
    }
}
