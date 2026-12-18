-- ============================================================
-- V57 - Seguimiento público: momento de cierre y autor de la respuesta al presupuesto
-- ============================================================
--
-- reparaciones.cerrada_en: cuándo la orden pasó a ENTREGADO, CANCELADO o ABANDONADO. El link público
-- deja de mostrar el detalle 30 días después. fecha_entrega no sirve: es editable, solo existe al
-- entregar y es una fecha sin hora.
--
-- presupuestos.respondido_por: CLIENTE (desde el link público) o TALLER (un usuario del taller).
-- Las respuestas anteriores a esta migración quedan en NULL: no hay forma de saber quién respondió.

ALTER TABLE reparaciones ADD COLUMN cerrada_en TIMESTAMP;
ALTER TABLE presupuestos ADD COLUMN respondido_por VARCHAR(10);

ALTER TABLE presupuestos
    ADD CONSTRAINT ck_presupuestos_respondido_por
    CHECK (respondido_por IS NULL OR respondido_por IN ('CLIENTE', 'TALLER'));

-- Backfill de las órdenes ya cerradas con la mejor evidencia disponible; la fecha de última
-- modificación solo puede alargar la vida del link, nunca acortarla. Los guards de cierre de taller
-- (V33/V38) rechazan escrituras sobre talleres cerrados: se pausan solo durante esta normalización.
ALTER TABLE reparaciones DISABLE TRIGGER USER;

UPDATE reparaciones
SET cerrada_en = COALESCE(CAST(fecha_entrega AS TIMESTAMP), updated_at, created_at, CURRENT_TIMESTAMP)
WHERE estado IN ('ENTREGADO', 'CANCELADO', 'ABANDONADO') AND cerrada_en IS NULL;

ALTER TABLE reparaciones ENABLE TRIGGER USER;
