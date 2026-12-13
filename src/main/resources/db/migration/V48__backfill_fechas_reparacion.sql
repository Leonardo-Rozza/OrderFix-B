-- ============================================================
-- V48 - Completar fechas faltantes de reparaciones
-- ============================================================
-- Las altas por ingreso rápido anteriores no guardaban fecha_ingreso y las entregas anteriores no
-- guardaban fecha_entrega. Desde ahora la aplicación las completa; esto repara los datos existentes.
-- Solo se rellenan valores nulos: nunca se pisa una fecha cargada por el taller.
--
-- Zona horaria: created_at (auditoría, LocalDateTime.now() con la JVM en UTC) y
-- fecha_conformidad_entrega (LocalDateTime.now(Clock UTC)) son hora de pared UTC. La aplicación dibuja
-- el día calendario en la zona del taller (app.business-zone, por defecto America/Argentina/Buenos_Aires),
-- así que el instante se interpreta como UTC y se convierte a esa zona antes de quedarse con la fecha.
-- Un ingreso a las 23:30 en Argentina (02:30 UTC del día siguiente) queda en el día argentino.
-- La zona está fija en esta migración a propósito: es la que rige para los datos históricos.

UPDATE reparaciones
   SET fecha_ingreso = (created_at AT TIME ZONE 'UTC' AT TIME ZONE 'America/Argentina/Buenos_Aires')::date
 WHERE fecha_ingreso IS NULL
   AND created_at IS NOT NULL;

-- Solo la conformidad de entrega prueba cuándo se entregó. updated_at o created_at pueden ser
-- posteriores a la entrega real, así que sin conformidad la fecha queda vacía en vez de inventarla.
UPDATE reparaciones
   SET fecha_entrega = (fecha_conformidad_entrega AT TIME ZONE 'UTC' AT TIME ZONE 'America/Argentina/Buenos_Aires')::date
 WHERE estado = 'ENTREGADO'
   AND fecha_entrega IS NULL
   AND fecha_conformidad_entrega IS NOT NULL;
