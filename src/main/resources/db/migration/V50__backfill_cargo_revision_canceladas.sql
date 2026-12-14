-- Cancelled orders used to keep their estimate as the amount owed (total = precio_final ?? precio_estimado ?? 0
-- + repuestos), so a cancelled order with a deposit showed a phantom pending balance that could never be cleared
-- (closed orders cannot be edited). From now on a cancelled order owes only its revision charge, stored in
-- precio_final (repuestos are not added). Backfill the existing cancelled orders without one to "what was
-- already charged": precio_final = SUM of active cobros (0 when there are none), so the pending amount is 0.
-- Voided cobros (anulado_at IS NOT NULL) do not count.
UPDATE reparaciones r
SET precio_final = COALESCE((SELECT SUM(c.monto) FROM cobros c
                             WHERE c.reparacion_id = r.id AND c.anulado_at IS NULL), 0)
WHERE r.estado = 'CANCELADO'
  AND r.precio_final IS NULL;
