-- Monthly consumer-price variation in percent (central bank series 27), one row per month, dated on its first
-- day. Global reference data shared by every workshop: it has no taller_id and is not part of any workshop
-- export or erasure. Seeded with the official months so the screen works even if the source is unreachable;
-- a daily job upserts what the source publishes (values can be revised).
CREATE TABLE inflacion_mensual (
    mes            DATE         PRIMARY KEY,
    valor          NUMERIC(6, 2) NOT NULL,
    actualizado_at TIMESTAMP    NOT NULL,
    CONSTRAINT inflacion_mensual_primer_dia CHECK (EXTRACT(DAY FROM mes) = 1),
    CONSTRAINT inflacion_mensual_rango CHECK (valor BETWEEN -50 AND 100)
);

INSERT INTO inflacion_mensual (mes, valor, actualizado_at) SELECT mes, valor, CURRENT_TIMESTAMP FROM (VALUES
    (DATE '2024-06-01', 4.6),
    (DATE '2024-07-01', 4.0),
    (DATE '2024-08-01', 4.2),
    (DATE '2024-09-01', 3.5),
    (DATE '2024-10-01', 2.7),
    (DATE '2024-11-01', 2.4),
    (DATE '2024-12-01', 2.7),
    (DATE '2025-01-01', 2.2),
    (DATE '2025-02-01', 2.4),
    (DATE '2025-03-01', 3.7),
    (DATE '2025-04-01', 2.8),
    (DATE '2025-05-01', 1.5),
    (DATE '2025-06-01', 1.6),
    (DATE '2025-07-01', 1.9),
    (DATE '2025-08-01', 1.9),
    (DATE '2025-09-01', 2.1),
    (DATE '2025-10-01', 2.3),
    (DATE '2025-11-01', 2.5),
    (DATE '2025-12-01', 2.8),
    (DATE '2026-01-01', 2.9),
    (DATE '2026-02-01', 2.9),
    (DATE '2026-03-01', 3.4),
    (DATE '2026-04-01', 2.6),
    (DATE '2026-05-01', 2.1),
    (DATE '2026-06-01', 1.9),
    (DATE '2026-07-01', 2.1),
    (DATE '2026-08-01', 1.7),
    (DATE '2026-09-01', 1.9),
    (DATE '2026-10-01', 2.2),
    (DATE '2026-11-01', 1.5)
) AS semilla (mes, valor);
