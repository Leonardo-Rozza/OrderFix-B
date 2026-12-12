package com.leonardorozza.mvgrreparacionesbackend.consent;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;

import java.time.Instant;

/** Append-only evidence: inserted once, never updated. */
@Entity
@Table(name = "legal_acceptance")
@Getter
public class ConsentAcceptance {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;
    @Column(name = "taller_id", nullable = false, updatable = false)
    private Long tallerId;
    @Column(name = "document_id", nullable = false, updatable = false)
    private Long documentId;
    @Column(name = "aceptado_en", nullable = false, updatable = false)
    private Instant aceptadoEn;
    @Column(length = 45, updatable = false)
    private String ip;
    @Column(name = "user_agent", length = 512, updatable = false)
    private String userAgent;
    @Column(nullable = false, length = 20, updatable = false)
    private String contexto;

    protected ConsentAcceptance() { }

    ConsentAcceptance(long userId, long tallerId, long documentId, Instant at, String contexto, ClientEvidence evidence) {
        this.userId = userId;
        this.tallerId = tallerId;
        this.documentId = documentId;
        this.aceptadoEn = at;
        this.contexto = contexto;
        this.ip = evidence.ip();
        this.userAgent = evidence.userAgent();
    }
}
