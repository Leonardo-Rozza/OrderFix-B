-- The unlock PIN and pattern were deleted only on delivery. A cancelled or abandoned order is closed too and can no
-- longer be edited, so its credentials stayed stored with nobody able to delete them. The application now clears them
-- on every closing; this clears the rows closed before. It cannot be undone, and nothing reads those values.
-- The closure guards (V33/V38) refuse writes on closed workshops: they are paused only for this statement, as in V57.
ALTER TABLE reparaciones DISABLE TRIGGER USER;

UPDATE reparaciones
SET patron_desbloqueo_cifrado = NULL, pin_desbloqueo_cifrado = NULL, credenciales_cifrado_version = 1
WHERE estado IN ('ENTREGADO', 'CANCELADO', 'ABANDONADO')
  AND (patron_desbloqueo_cifrado IS NOT NULL OR pin_desbloqueo_cifrado IS NOT NULL);

ALTER TABLE reparaciones ENABLE TRIGGER USER;
