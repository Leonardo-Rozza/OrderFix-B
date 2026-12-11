-- Minimal legal consent: published documents and append-only acceptance evidence.
-- Nothing is seeded: while no document is published the application behaves as before.

CREATE TABLE legal_document (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tipo         VARCHAR(20)  NOT NULL,
    version      VARCHAR(20)  NOT NULL,
    titulo       VARCHAR(200) NOT NULL,
    contenido    TEXT         NOT NULL,
    sha256       CHAR(64)     NOT NULL,
    publicado_en TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ck_legal_document_tipo CHECK (tipo IN ('TERMINOS', 'PRIVACIDAD')),
    CONSTRAINT ck_legal_document_texto CHECK (btrim(version) <> '' AND btrim(titulo) <> '' AND btrim(contenido) <> ''),
    CONSTRAINT ck_legal_document_sha256
        CHECK (sha256 = encode(sha256(convert_to(contenido, 'UTF8')), 'hex')),
    -- Unfilled draft markers such as [CUIT] or [NOMBRE O RAZÓN SOCIAL]; markdown links keep lowercase text.
    CONSTRAINT ck_legal_document_sin_marcadores
        CHECK (contenido !~ '\[[A-ZÁÉÍÓÚÑÜ][A-ZÁÉÍÓÚÑÜ0-9 ./,_-]*\]'),
    CONSTRAINT uk_legal_document_tipo_version UNIQUE (tipo, version)
);

CREATE INDEX ix_legal_document_vigente ON legal_document (tipo, publicado_en DESC, id DESC);

CREATE TABLE legal_acceptance (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id      BIGINT       NOT NULL,
    taller_id    BIGINT       NOT NULL REFERENCES talleres (id) ON DELETE RESTRICT,
    document_id  BIGINT       NOT NULL REFERENCES legal_document (id) ON DELETE RESTRICT,
    aceptado_en  TIMESTAMPTZ  NOT NULL,
    ip           VARCHAR(45),
    user_agent   VARCHAR(512),
    contexto     VARCHAR(20)  NOT NULL,
    -- The user must belong to the stated workshop (users already carries UNIQUE (id, taller_id)).
    CONSTRAINT fk_legal_acceptance_user_taller FOREIGN KEY (user_id, taller_id) REFERENCES users (id, taller_id) ON DELETE RESTRICT,
    CONSTRAINT ck_legal_acceptance_contexto CHECK (contexto IN ('REGISTRO', 'REACEPTACION')),
    CONSTRAINT uk_legal_acceptance_user_document UNIQUE (user_id, document_id)
);

CREATE INDEX ix_legal_acceptance_taller ON legal_acceptance (taller_id);
CREATE INDEX ix_legal_acceptance_document ON legal_acceptance (document_id);

CREATE FUNCTION consent_append_only() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'La tabla % es de solo agregado.', TG_TABLE_NAME USING ERRCODE = '23001';
END;
$$;

CREATE TRIGGER trg_legal_document_append_only BEFORE UPDATE OR DELETE ON legal_document
    FOR EACH ROW EXECUTE FUNCTION consent_append_only();
CREATE TRIGGER trg_legal_acceptance_append_only BEFORE UPDATE OR DELETE ON legal_acceptance
    FOR EACH ROW EXECUTE FUNCTION consent_append_only();
