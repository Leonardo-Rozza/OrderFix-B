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

-- Cancelled orders that already had a precio_final used to owe precio_final + repuestos. Now that repuestos no
-- longer count, move what was actually paid for them into the charge, never past the old total:
--   precio_final = GREATEST(precio_final, LEAST(active cobros, precio_final + repuestos))
-- Paid parts stay paid (no phantom excedente), unpaid parts are forgiven like on any cancellation, and a real
-- overpayment keeps exactly its old size.
UPDATE reparaciones r
SET precio_final = GREATEST(r.precio_final, LEAST(
        COALESCE((SELECT SUM(c.monto) FROM cobros c
                  WHERE c.reparacion_id = r.id AND c.anulado_at IS NULL), 0),
        r.precio_final + (SELECT SUM(rp.precio * GREATEST(1, rp.cantidad)) FROM repuestos rp
                          WHERE rp.reparacion_id = r.id)))
WHERE r.estado = 'CANCELADO'
  AND r.precio_final IS NOT NULL
  AND EXISTS (SELECT 1 FROM repuestos rp WHERE rp.reparacion_id = r.id);
