package com.leonardorozza.mvgrreparacionesbackend.solicitudes;

import com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException;
import com.leonardorozza.mvgrreparacionesbackend.observability.SupportCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.UUID;

/** Records the request with its two pending emails. It executes nothing: anybody can write somebody else's email. */
@Service
public class ConsumerRequestService {
    private static final Logger LOG = LoggerFactory.getLogger(ConsumerRequestService.class);
    private static final int DAILY_LIMIT_PER_EMAIL = 5;

    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;
    private final String operatorEmail;

    public ConsumerRequestService(JdbcTemplate jdbc, ApplicationEventPublisher events,
            @Value("${ordenfix.solicitudes.operator-email:contacto@orden-fix.com.ar}") String operatorEmail) {
        this.jdbc = jdbc;
        this.events = events;
        this.operatorEmail = operatorEmail;
    }

    /** There are emails waiting to be sent. */
    public record Registered() { }

    @Transactional
    public ConsumerRequestController.Receipt register(ConsumerRequestType type, String email, String reason) {
        Integer recent = jdbc.queryForObject("SELECT count(*) FROM public.solicitudes_consumidor"
                + " WHERE email=? AND created_at>now()-INTERVAL '24 hours'", Integer.class, email);
        if (recent != null && recent >= DAILY_LIMIT_PER_EMAIL) {
            throw new ConflictException("Ya recibimos varios pedidos con este email. Te respondemos por ahí; si necesitás"
                    + " agregar algo, escribinos a " + operatorEmail + ".");
        }
        UUID id = UUID.randomUUID();
        String code = type.prefix() + '-' + SupportCode.next();
        Timestamp received = jdbc.queryForObject("INSERT INTO public.solicitudes_consumidor(id,codigo,tipo,email,motivo)"
                + " VALUES(?,?,?,?,?) RETURNING created_at", Timestamp.class, id, code, type.name(), email, clean(reason));
        jdbc.update("INSERT INTO public.solicitud_consumidor_emails(solicitud_id,destino) VALUES(?,'SOLICITANTE'),(?,'OPERADOR')",
                id, id);
        events.publishEvent(new Registered());
        LOG.info("Pedido público registrado: {} ({}).", code, type);
        return new ConsumerRequestController.Receipt(code, received.toInstant());
    }

    /** Keeps the line breaks; other control characters are not text, and PostgreSQL refuses some of them. */
    private static String clean(String reason) {
        if (reason == null) return null;
        String text = reason.replaceAll("[\\p{Cc}&&[^\\n]]", "").strip();
        return text.isEmpty() ? null : text;
    }
}
