-- Cancelled orders used to keep their estimate as the amount owed (total = precio_final ?? precio_estimado ?? 0
-- + repuestos), so a cancelled order with a deposit showed a phantom pending balance that could never be cleared
-- (closed orders cannot be edited). From now on cancelling requires a revision charge stored in precio_final.
-- Backfill the existing cancelled orders without one to "what was already charged", so the pending amount is 0:
-- precio_final = active cobros - repuestos total (price * max(1, cantidad), as Reparacion.calcularTotalRepuestos),
-- never below 0. Voided cobros (anulado_at IS NOT NULL) do not count.
UPDATE reparaciones r
SET precio_final = GREATEST(
        COALESCE((SELECT SUM(c.monto) FROM cobros c
                  WHERE c.reparacion_id = r.id AND c.anulado_at IS NULL), 0)
      - COALESCE((SELECT SUM(rp.precio * GREATEST(1, rp.cantidad)) FROM repuestos rp
                  WHERE rp.reparacion_id = r.id), 0),
        0)
WHERE r.estado = 'CANCELADO'
  AND r.precio_final IS NULL;
