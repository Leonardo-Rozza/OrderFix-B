package com.leonardorozza.mvgrreparacionesbackend.service.impl;

import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.UserRole;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailSender;
import com.leonardorozza.mvgrreparacionesbackend.service.email.PresupuestoRespondidoEmailTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

/**
 * Best-effort email to the workshop owner when the customer answers a budget from the public page.
 * Meant to run after the answer committed; a failure here never affects the answer. Delivery is skipped
 * by the sender itself while mail is disabled.
 */
@Service
public class PresupuestoRespondidoNotifier {
    private static final Logger LOG = LoggerFactory.getLogger(PresupuestoRespondidoNotifier.class);
    private static final DateTimeFormatter CUANDO = DateTimeFormatter.ofPattern("dd/MM 'a las' HH:mm");

    private final UserRepository users;
    private final EmailSender emailSender;
    private final String publicUrl;

    public PresupuestoRespondidoNotifier(UserRepository users, EmailSender emailSender,
            @Value("${app.public-url:http://localhost:5173}") String publicUrl) {
        this.users = Objects.requireNonNull(users, "users");
        this.emailSender = Objects.requireNonNull(emailSender, "emailSender");
        this.publicUrl = Objects.requireNonNull(publicUrl, "publicUrl");
    }

    /** Everything the email needs, captured inside the answering transaction. */
    public record Aviso(Long tallerId, Long reparacionId, String codigo, String equipo, boolean aprobado,
                        LocalDateTime cuando) { }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void notificar(Aviso aviso) {
        try {
            var titular = users.findFirstByTallerIdAndRoleAndActiveTrueOrderByIdAsc(aviso.tallerId(), UserRole.ADMIN);
            if (titular.isEmpty() || titular.get().getEmail() == null) return;
            String origin = publicUrl.endsWith("/") ? publicUrl.substring(0, publicUrl.length() - 1) : publicUrl;
            var content = PresupuestoRespondidoEmailTemplate.content(aviso.codigo(), aviso.equipo(),
                    aviso.aprobado(), CUANDO.format(aviso.cuando()), origin + "/reparaciones/" + aviso.reparacionId());
            emailSender.enviar(titular.get().getEmail(), content.subject(), content.plainText(), content.html());
        } catch (RuntimeException failure) {
            LOG.warn("Aviso de respuesta de presupuesto omitido: DELIVERY_FAILED (causa: {}).", FailureCause.of(failure));
        }
    }
}
