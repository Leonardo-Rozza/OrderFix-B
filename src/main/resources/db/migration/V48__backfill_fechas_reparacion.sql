-- ============================================================
-- V48 - Completar fechas faltantes de reparaciones
-- ============================================================
-- Las altas por ingreso rápido anteriores no guardaban fecha_ingreso y las entregas anteriores no
-- guardaban fecha_entrega. Desde ahora la aplicación las completa; esto repara los datos existentes.
-- Solo se rellenan valores nulos: nunca se pisa una fecha cargada por el taller.
--
-- Zona horaria: created_at lo escribe la auditoría con LocalDateTime.now() (hora de pared de la JVM) y
-- fecha_conformidad_entrega con LocalDateTime.now(Clock UTC) (hora de pared UTC). El "hoy" de la
-- aplicación es LocalDate.now(Clock UTC). La JVM de producción corre en UTC, así que ambas columnas
-- son hora UTC y el ::date devuelve el mismo día que usaría la aplicación; no hay conversión de zona.

UPDATE reparaciones
   SET fecha_ingreso = created_at::date
 WHERE fecha_ingreso IS NULL
   AND created_at IS NOT NULL;

-- Solo la conformidad de entrega prueba cuándo se entregó. updated_at o created_at pueden ser
-- posteriores a la entrega real, así que sin conformidad la fecha queda vacía en vez de inventarla.
UPDATE reparaciones
   SET fecha_entrega = fecha_conformidad_entrega::date
 WHERE estado = 'ENTREGADO'
   AND fecha_entrega IS NULL
   AND fecha_conformidad_entrega IS NOT NULL;
