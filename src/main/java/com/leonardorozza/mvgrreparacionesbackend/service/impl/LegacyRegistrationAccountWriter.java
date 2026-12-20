package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.config.BusinessCalendar;
import com.leonardorozza.mvgrreparacionesbackend.consent.ClientEvidence;
import com.leonardorozza.mvgrreparacionesbackend.consent.ConsentService;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Suscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.PlanType;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.UserRole;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.TallerRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.dto.RegisterRequestDto;
import com.leonardorozza.mvgrreparacionesbackend.shared.EmailNormalizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/** Creates the historical account graph; its proxied return precedes notification and session issuance. */
@Service
public class LegacyRegistrationAccountWriter {
    private final TallerRepository tallerRepository;
    private final SuscripcionRepository suscripcionRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final ConsentService consent;
    private final BusinessCalendar calendar;
    private final int trialDias;

    public LegacyRegistrationAccountWriter(TallerRepository tallerRepository,
            SuscripcionRepository suscripcionRepository, UserRepository userRepository,
            PasswordEncoder passwordEncoder, ConsentService consent, BusinessCalendar calendar,
            @Value("${plan.trial-dias:14}") int trialDias) {
        this.tallerRepository = tallerRepository;
        this.suscripcionRepository = suscripcionRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.consent = consent;
        this.calendar = calendar;
        this.trialDias = trialDias;
    }

    /** No entity escapes the independent account transaction; consent evidence commits or rolls back with it. */
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED,
            readOnly = false)
    public Identity create(RegisterRequestDto request, ClientEvidence evidence) {
        return persist(request, () -> passwordEncoder.encode(request.password()), null, false, evidence);
    }

    /**
     * Google sign-up: same workshop, trial and consent as {@link #create}, but the owner has no password and
     * their email is already verified (Google vouched for it), so no verification email follows.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED,
            readOnly = false)
    public Identity createVerifiedWithGoogle(RegisterRequestDto request, String googleSub, ClientEvidence evidence) {
        return persist(request, () -> null, googleSub, true, evidence);
    }

    private Identity persist(RegisterRequestDto request, java.util.function.Supplier<String> passwordHash, String googleSub,
                             boolean emailVerified, ClientEvidence evidence) {
        var documents = consent.requiredAtRegistration(request.documentosAceptados());
        String email = EmailNormalizer.normalize(request.email());
        if (userRepository.existsByEmail(email)) {
            throw new BadRequestException("EMAIL_EN_USO", "Ya existe una cuenta con ese email.");
        }

        Taller taller = tallerRepository.save(Taller.builder()
                .nombre(request.nombreTaller())
                .emailContacto(email)
                .telefono(request.telefonoTaller())
                .activo(true)
                .build());

        LocalDate hoy = calendar.hoy();
        suscripcionRepository.save(Suscripcion.builder()
                .taller(taller)
                .plan(PlanType.FREE)
                .estado(EstadoSuscripcion.TRIAL)
                .fechaInicio(hoy)
                .fechaFinTrial(hoy.plusDays(trialDias))
                .build());

        User admin = userRepository.save(User.builder()
                .username(request.nombreAdmin())
                .password(passwordHash.get())
                .googleSub(googleSub)
                .email(email)
                .role(UserRole.ADMIN)
                .active(true)
                .emailVerificado(emailVerified)
                .taller(taller)
                .build());

        consent.recordRegistration(admin.getId(), taller.getId(), documents, evidence);
        return new Identity(admin.getId(), taller.getId());
    }

    /** Committed IDs for the caller after the Spring proxy has returned successfully. */
    public record Identity(long userId, long tallerId) {
        public Identity {
            if (userId <= 0 || tallerId <= 0) throw new IllegalArgumentException("La identidad de cuenta no es válida.");
        }
        @Override public String toString() { return "Identity[redacted]"; }
    }
}
