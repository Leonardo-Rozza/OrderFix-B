package com.leonardorozza.mvgrreparacionesbackend.consent;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/** Read-only view of a row published through Flyway; the table is append-only. */
@Entity
@Table(name = "legal_document")
@Getter
public class ConsentDocument {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 20)
    private String tipo;
    @Column(nullable = false, length = 20)
    private String version;
    @Column(nullable = false, length = 200)
    private String titulo;
    @Column(nullable = false, columnDefinition = "text")
    private String contenido;
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 64, columnDefinition = "char(64)")
    private String sha256;
    @Column(name = "publicado_en", nullable = false)
    private Instant publicadoEn;

    protected ConsentDocument() { }
}
