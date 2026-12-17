package com.leonardorozza.mvgrreparacionesbackend.config;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.UserRole;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.TallerRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

@Component
@Slf4j
@RequiredArgsConstructor
public class DataLoader implements CommandLineRunner {

    private final UserRepository userRepository;
    private final TallerRepository tallerRepository;
    private final SuscripcionRepository suscripcionRepository;
    private final PasswordEncoder passwordEncoder;
    private final BusinessCalendar calendar;

    /** Mismo período de prueba que recibe un taller al registrarse por su cuenta. */
    @Value("${plan.trial-dias:14}")
    private int trialDias;

    @Value("${admin.user}")
    private String username;

    @Value("${admin.password}")
    private String password;

    @Value("${admin.email:admin@mvgr.com}")
    private String email;

    @Override
    @Transactional
    public void run(String @NonNull ... args) {

        if (userRepository.count() > 0) {
            return;
        }

        // Taller "dueño" inicial (cuenta del propio negocio)
        Taller taller = tallerRepository.save(
                Taller.builder()
                        .nombre("MVGR Reparaciones")
                        .emailContacto(email)
                        .activo(true)
                        .build()
        );

        // Suscripción igual a la del autoregistro (FREE en período de prueba). Un PRO/ACTIVA sin
        // período pagado verificado la política de acceso lo trata como vencido y no deja crear
        // reparaciones; el acceso PRO solo lo otorga un cobro confirmado.
        LocalDate hoy = calendar.hoy();
        suscripcionRepository.save(
                Suscripcion.builder()
                        .taller(taller)
                        .plan(PlanType.FREE)
                        .estado(EstadoSuscripcion.TRIAL)
                        .fechaInicio(hoy)
                        .fechaFinTrial(hoy.plusDays(trialDias))
                        .build()
        );

        // Usuario admin del taller (login por email)
        userRepository.save(
                User.builder()
                        .username(username)
                        .password(passwordEncoder.encode(password))
                        .email(email)
                        .role(UserRole.ADMIN)
                        .active(true)
                        .emailVerificado(true)
                        .taller(taller)
                        .build()
        );

        log.info("=== Taller + admin inicial creados correctamente (login: {}) ===", email);
    }
}
