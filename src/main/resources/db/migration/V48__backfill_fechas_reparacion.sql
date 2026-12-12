-- ============================================================
-- V48 - Completar fechas faltantes de reparaciones
-- ============================================================
-- Las altas por ingreso rápido anteriores no guardaban fecha_ingreso y las entregas anteriores no
-- guardaban fecha_entrega. Desde ahora la aplicación las completa; esto repara los datos existentes.
-- Solo se rellenan valores nulos: nunca se pisa una fecha cargada por el taller.

UPDATE reparaciones
   SET fecha_ingreso = created_at::date
 WHERE fecha_ingreso IS NULL
   AND created_at IS NOT NULL;

-- Mejor evidencia disponible de cuándo se entregó: la conformidad de entrega y, si no hay,
-- la última modificación de la orden (que en una orden entregada y cerrada es la entrega).
UPDATE reparaciones
   SET fecha_entrega = COALESCE(fecha_conformidad_entrega, updated_at, created_at)::date
 WHERE estado = 'ENTREGADO'
   AND fecha_entrega IS NULL
   AND COALESCE(fecha_conformidad_entrega, updated_at, created_at) IS NOT NULL;
